import type { Database } from '@sqlite.org/sqlite-wasm';
import { imageFiles, imageHash, pictureExtension } from '$lib/logic/notes/noteImages';
import type { BlobItem } from '$lib/data/blobs/BlobTransfer';
import type { NoteId, ProjectId, SpaceId, TaskId } from '$lib/data/ids';
import { NOTE_SELECT, TASK_SELECT, deleteNote, deleteTask, insertNote, insertTask, noteFromRow, taskFromRow, updateNote, updateTask } from '$lib/data/local/codecs';
import type { SqlValue, Statement } from '$lib/data/local/protocol';
import { QUIET_OFF, QUIET_ON } from '$lib/data/local/syncMarks';
import { noteTypeOf, type Note } from '$lib/data/notes/Note';
import { sameProjectName, type Project } from '$lib/data/projects/Project';
import { PALETTE_COUNT, freeSpaceName, personKey, type Space } from '$lib/data/spaces/Space';
import { MAX_TAGS, ME, capTags, type Task } from '$lib/data/tasks/Task';
import { conflictPart, samePart } from '$lib/data/tasks/TaskConflict';
import { trashedJson, type Relink, type Trashed } from '$lib/data/trash/Trash';
import { mergeCore } from '$lib/logic/core/mergeCore';
import type { MergeCore } from '$lib/logic/core/TaskCore';
import { isoDateTime, localDateTimeOf } from '$lib/logic/time';
import {
	linksText,
	noteHeaderOf,
	noteVersion,
	parseRaw,
	readLinks,
	readNoteData,
	readTaskData,
	taskOfVersion,
	taskVersion,
	whoOf,
	writeNoteData,
	writeTaskData,
	type Links
} from '../DataCodecs';
import { mergePlan, remoteIdsFor, type SpaceStep } from '../SpaceMerge';
import { LEFT, SpaceWho, mergeMembers, readMembers } from '../SpaceWho';
import {
	CANONICAL_UUID,
	EPOCH_ISO,
	micros,
	type Deletion,
	type Json,
	type LocalSpaces,
	type NoteBlob,
	type PendingNote,
	type PendingProject,
	type PendingTask,
	type Refused,
	type RemoteNote,
	type RemoteProject,
	type RemoteSpace,
	type RemoteSpaces,
	type RemoteTask,
	type SpaceLook,
	type SyncDelta,
	type SyncOutcome
} from '../SyncExchange';
import { ACCOUNT, CREATORS, CURSOR, EPOCH, INITIALIZED, KINDS, LOOKS, PICTURES, PROJECT_ICONS, SPACE_CONFLICTS, SPACE_LOOKS, SYNC_META, TASK_CONFLICTS } from './syncKeys';
import { readSpaceConflicts } from './spaceConflicts';
import { readConflicts, type StoredConflict } from './taskConflicts';

/*
 * What this browser keeps of the sync with Pallino Cloud, in Room's tables, and the account's answers applied with the
 * app's rules: the app's RoomContentSyncStore, RoomSpaceSyncStore and TaskSyncRows in one. It runs where the database
 * is (the worker), synchronously: each call is one transaction, so nothing the user writes can come between what a call
 * reads and what it writes. What the account sends is written quietly (syncMarks.ts): it is nobody's change here.
 */

/** A note's title and text in one, the title on the first line: as the core's noteWords, and the marks (syncMarks.ts). */
const wordsOf = (n: { title: string; body: string }) => `${n.title.replaceAll('\n', ' ')}\n${n.body}`;

const WRITE_RE = /^\s*(?:INSERT(?:\s+OR\s+\w+)?\s+INTO|REPLACE\s+INTO|UPDATE(?:\s+OR\s+\w+)?|DELETE\s+FROM)\s+[`"]?(\w+)/i;
export { imageFiles } from '$lib/logic/notes/noteImages';

interface SpaceSyncRow {
	space_id: string;
	remote_id: string | null;
	updated_at: string;
	deleted_at: string | null;
	pending: number;
	role: string;
	membership_id: string | null;
	owner: string | null;
	members: string;
}
interface ProjectSyncRow {
	project_id: string;
	remote_id: string | null;
	updated_at: string;
	deleted_at: string | null;
	base_revision: number;
	pending: number;
	error: string | null;
}
interface NoteSyncRow {
	note_id: string;
	base_revision: number;
	text_base_revision: number;
	updated_at: string;
	text_updated_at: string;
	deleted_at: string | null;
	pending: number;
	text_pending: number;
	raw: string | null;
	error: string | null;
	/** While the text waits to go, the words (title and text) it was changed from; null when not known. */
	text_base: string | null;
	/** Where the account had it at base_revision ([linksText]); null when [raw] may not be that revision's. */
	base_links: string | null;
	/** 1 when somebody else made it, or nobody knows who (data/local/held.ts). */
	by_another: number;
}
interface TaskSyncRow {
	task_id: string;
	base_revision: number;
	updated_at: string;
	deleted_at: string | null;
	pending: number;
	/** Its `data` on the account at base_revision, what `who` was taken as here, and where it was ([linksText]). */
	raw: string | null;
	who: string | null;
	error: string | null;
	base_links: string | null;
	by_another: number;
}

/** What the sync shows of itself in Profile: whether something waits to go, and what the account refused. */
export interface SyncState {
	account: string | null;
	cursor: number;
	initialized: boolean;
	/** Something here hasn't reached the account yet, by kind. */
	pending: { spaces: boolean; projects: boolean; notes: boolean; tasks: boolean };
	refused: Refused[];
}

/** A space as the screens about sharing see it: the role here, who owns it, who is in it. */
export interface SharedSpace {
	spaceId: string;
	remoteId: string;
	role: 'owner' | 'member';
	membershipId: string | null;
	owner: string | null;
	members: { id: string; name: string; role: string }[];
	/** Another account's, that this one can still give a colour and shape of its own (setLook). */
	ownLook: boolean;
}

/** A look chosen here, as [LOOKS] keeps it. */
interface KeptLook {
	palette: number;
	at: string;
	pending: boolean;
}

const uuid = () => crypto.randomUUID();

export class SqliteSyncStore {
	private readonly touched = new Set<string>();
	private lastTrashId = 0;

	constructor(
		private readonly db: Database,
		private readonly newId: () => string = uuid,
		private readonly now: () => string = () => new Date().toISOString(),
		/** How two changes of a record are joined: the shared core's rules; null while they aren't loaded. */
		private readonly rules: () => MergeCore | null = mergeCore
	) {}

	// ---- running

	/**
	 * [fn] in one transaction; [quiet]: its writes leave no marks for the sync (what the account sent). Returns its
	 * value and the tables it wrote, for the observers.
	 */
	transaction<T>(fn: () => T, quiet = false): { value: T; tables: string[] } {
		this.touched.clear();
		let value!: T;
		this.db.transaction(() => {
			if (quiet) this.db.exec(QUIET_ON);
			value = fn();
			if (quiet) this.db.exec(QUIET_OFF);
		});
		return { value, tables: [...this.touched] };
	}

	private all<T>(sql: string, bind?: SqlValue[]): T[] {
		return this.db.exec({ sql, bind: bind as never, rowMode: 'object', returnValue: 'resultRows' }) as T[];
	}

	private arrays(sql: string, bind?: SqlValue[]): SqlValue[][] {
		return this.db.exec({ sql, bind: bind as never, rowMode: 'array', returnValue: 'resultRows' }) as SqlValue[][];
	}

	private value(sql: string, bind?: SqlValue[]): SqlValue | undefined {
		return this.arrays(sql, bind)[0]?.[0];
	}

	private run(sql: string, bind?: SqlValue[]) {
		const table = WRITE_RE.exec(sql)?.[1]?.toLowerCase();
		if (table && table !== 'temp') this.touched.add(table);
		this.db.exec({ sql, bind: bind as never });
	}

	private runAll(statements: Statement[]) {
		for (const s of statements) this.run(s.sql, s.bind);
	}

	private in(ids: string[]): string {
		return ids.map(() => '?').join(', ');
	}

	/** Rows of [sql] (with "IN (#)") for [ids], 500 at a time, as arrays in the order of the columns. */
	private chunkedArrays(sql: string, ids: string[]): SqlValue[][] {
		const out: SqlValue[][] = [];
		for (let i = 0; i < ids.length; i += 500) {
			const part = ids.slice(i, i + 500);
			out.push(...this.arrays(sql.replace('#', this.in(part)), part));
		}
		return out;
	}

	/** Rows of [sql] (with "IN (#)") for [ids], 500 at a time. */
	private chunked<T>(sql: string, ids: string[]): T[] {
		const out: T[] = [];
		for (let i = 0; i < ids.length; i += 500) {
			const part = ids.slice(i, i + 500);
			out.push(...this.all<T>(sql.replace('#', this.in(part)), part));
		}
		return out;
	}

	// ---- meta

	meta(key: string): string | null {
		const v = this.value('SELECT value FROM meta WHERE key = ?', [key]);
		return v == null ? null : String(v);
	}

	private setMeta(key: string, value: string | null) {
		if (value == null) this.run('DELETE FROM meta WHERE key = ?', [key]);
		else this.run('INSERT INTO meta (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value', [key, value]);
	}

	account(): string | null {
		return this.meta(ACCOUNT);
	}

	cursor(): number {
		return Number(this.meta(CURSOR) ?? 0) || 0;
	}

	initialized(): boolean {
		return this.meta(INITIALIZED) === '1';
	}

	epoch(): string | null {
		return this.meta(EPOCH);
	}

	/** Whether something here waits to go: spaces and projects always, notes and tasks for a server that keeps them. */
	pending(notes: boolean, tasks: boolean): boolean {
		const p = this.state().pending;
		return p.spaces || p.projects || (notes && p.notes) || (tasks && p.tasks);
	}

	state(): SyncState {
		const exists = (sql: string) => Number(this.value(`SELECT EXISTS(${sql})`)) === 1;
		const refused: Refused[] = [
			...this.all<{ id: string; name: string; error: string }>(
				'SELECT p.id, p.name, s.error FROM project_sync s JOIN projects p ON p.id = s.project_id WHERE s.error IS NOT NULL'
			).map((r) => ({ kind: 'project' as const, id: r.id, name: r.name, reason: r.error })),
			...this.all<{ id: string; name: string; error: string }>(
				'SELECT n.id, n.title AS name, s.error FROM note_sync s JOIN notes n ON n.id = s.note_id WHERE s.error IS NOT NULL'
			).map((r) => ({ kind: 'note' as const, id: r.id, name: r.name, reason: r.error })),
			...this.all<{ id: string; name: string; error: string }>(
				'SELECT t.id, t.title AS name, s.error FROM task_sync s JOIN tasks t ON t.id = s.task_id WHERE s.error IS NOT NULL'
			).map((r) => ({ kind: 'task' as const, id: r.id, name: r.name, reason: r.error }))
		];
		return {
			account: this.account(),
			cursor: this.cursor(),
			initialized: this.initialized(),
			pending: {
				spaces: exists('SELECT 1 FROM space_sync WHERE pending') || exists('SELECT 1 FROM spaces WHERE id NOT IN (SELECT space_id FROM space_sync)'),
				projects: exists('SELECT 1 FROM project_sync WHERE pending') || exists('SELECT 1 FROM projects WHERE id NOT IN (SELECT project_id FROM project_sync)'),
				notes: exists('SELECT 1 FROM note_sync WHERE pending OR text_pending') || exists('SELECT 1 FROM notes WHERE id NOT IN (SELECT note_id FROM note_sync)'),
				tasks: exists('SELECT 1 FROM task_sync WHERE pending') || exists('SELECT 1 FROM tasks WHERE id NOT IN (SELECT task_id FROM task_sync)')
			},
			refused
		};
	}

	/** How the account shares each space here, as it last said. */
	sharing(): SharedSpace[] {
		const looks = this.meta(SPACE_LOOKS) === '1';
		return this.all<SpaceSyncRow>('SELECT * FROM space_sync WHERE remote_id IS NOT NULL AND deleted_at IS NULL').map((r) => ({
			spaceId: r.space_id,
			remoteId: r.remote_id!,
			role: r.role === 'member' ? 'member' : 'owner',
			membershipId: r.membership_id,
			owner: r.owner,
			members: readMembers(r.members).filter((m) => m.role !== LEFT),
			ownLook: looks && r.role === 'member'
		}));
	}

	// ---- the account's history

	/**
	 * The account's history isn't the one this browser was in step with (its server was restored): no cursor, no
	 * history, and everything here goes again from base 0, after the account's has come. Data and ids stay.
	 */
	reset() {
		for (const k of [CURSOR, INITIALIZED, EPOCH, PICTURES]) this.setMeta(k, null);
		this.run('UPDATE project_sync SET base_revision = 0, pending = 1 WHERE remote_id IS NOT NULL');
		this.run('UPDATE space_sync SET pending = 1 WHERE remote_id IS NOT NULL');
		this.keepLooks(new Map([...this.looks()].map(([id, l]) => [id, { ...l, pending: true }])));
		this.run('UPDATE note_sync SET base_revision = 0, text_base_revision = 0, text_base = NULL, pending = 1, text_pending = deleted_at IS NULL');
		this.run('UPDATE task_sync SET base_revision = 0, pending = 1');
		this.run('DELETE FROM blob_sync');
	}

	/**
	 * The contents kept in step from now on. One not kept before was skipped by the pages already applied: the cursor
	 * goes back to the start, so that the next sync brings it whole. [projectIcons]: whether the server keeps a
	 * project's icon; it changes which edits here are sent (an icon alone), not the cursor, and the projects already
	 * there don't go again for it: each takes its icon the next time it changes. [spaceLooks]: whether a member may give
	 * a space a look of their own there; one chosen that never went goes now.
	 */
	startKinds(kinds: string[], projectIcons = false, spaceLooks = false) {
		if (spaceLooks !== (this.meta(SPACE_LOOKS) === '1')) {
			this.setMeta(SPACE_LOOKS, spaceLooks ? '1' : null);
			this.sendLooks();
		}
		if (projectIcons !== (this.meta(PROJECT_ICONS) === '1')) this.setMeta(PROJECT_ICONS, projectIcons ? '1' : null);
		const known = new Set((this.meta(KINDS) ?? 'project').split(',').filter((k) => k !== ''));
		const wanted = new Set(kinds);
		const same = known.size === wanted.size && [...wanted].every((k) => known.has(k));
		if (same) return;
		if (![...wanted].every((k) => known.has(k))) {
			this.setMeta(CURSOR, null);
			this.setMeta(INITIALIZED, null);
		}
		this.setMeta(KINDS, [...wanted].sort().join(','));
	}

	/** Pictures: this browser always declared them, so there is nothing to send again (the app's declarePictures). */
	declarePictures() {
		if (this.meta(PICTURES) !== '1') this.setMeta(PICTURES, '1');
	}

	/**
	 * Whether who made what is here has still to be asked, to a server that says it ([said]: sync.creators). Once: when
	 * everything is still to come, or nothing here is in a space of somebody else's, it comes with it from now on.
	 */
	creatorsUnknown(said: boolean): boolean {
		const known = this.meta(CREATORS);
		// a server that doesn't say, or no longer does: asked again when it does
		if (!said) {
			if (known != null) this.setMeta(CREATORS, null);
			return false;
		}
		if (known === '1') return false;
		if (this.meta(CURSOR) != null && this.value("SELECT 1 FROM space_sync WHERE role = 'member' AND deleted_at IS NULL LIMIT 1") != null) return true;
		this.setMeta(CREATORS, '1');
		return false;
	}

	/** Who made what is here, from [pages] with all that [account] has; nothing else is taken from them. */
	takeCreators(account: string, pages: Pick<SyncDelta, 'notes' | 'tasks'>[]) {
		if (this.account() !== account) return;
		this.setMeta(CREATORS, '1');
		const by = this.makers();
		for (const page of pages) {
			for (const n of page.notes) this.run('UPDATE note_sync SET by_another = ? WHERE note_id = ?', [by(n, null), n.id]);
			for (const t of page.tasks) this.run('UPDATE task_sync SET by_another = ? WHERE task_id = ?', [by(t, null), t.id]);
		}
	}

	/** by_another of what an answer brings, given its row here; an account that doesn't say leaves what is known as it is. */
	private makers(): (r: RemoteNote | RemoteTask, row: { by_another: number } | null | undefined) => number {
		const said = this.meta(CREATORS) === '1';
		const who = new Map(
			said
				? this.spaceRows()
						.filter((r) => r.deleted_at == null)
						.map((r) => [r.remote_id, new SpaceWho(r.membership_id, readMembers(r.members))])
				: []
		);
		return (r, row) => Number(who.get(r.spaceId)?.byAnother(r.createdBy) ?? row?.by_another ?? 0);
	}

	/** This browser is now in step with [account]: when it was another's, what it knew of that one goes. */
	forAccount(account: string) {
		if (this.account() === account) return;
		for (const t of ['project_sync', 'note_sync', 'task_sync', 'blob_sync']) this.run(`DELETE FROM ${t}`);
		for (const k of SYNC_META) if (k !== ACCOUNT) this.setMeta(k, null);
		this.run('DELETE FROM space_sync WHERE deleted_at IS NOT NULL');
		this.run("UPDATE space_sync SET remote_id = NULL, pending = 1, role = 'owner', membership_id = NULL, owner = NULL, members = '[]'");
		this.setMeta(ACCOUNT, account);
	}

	/** Signed out: nothing of the account is kept; the data stays, and goes again as new to the next account. */
	forget() {
		for (const t of ['space_sync', 'project_sync', 'note_sync', 'task_sync', 'blob_sync']) this.run(`DELETE FROM ${t}`);
		for (const k of SYNC_META) this.setMeta(k, null);
	}

	// ---- spaces

	private spacesHere(): Space[] {
		const spaces = this.all<{ id: string; name: string; palette: number; prompt: string }>('SELECT id, name, palette, prompt FROM spaces ORDER BY position');
		const people = this.all<{ space_id: string; name: string; role: string }>('SELECT space_id, name, role FROM people ORDER BY space_id, position');
		return spaces.map((s) => ({
			id: s.id as SpaceId,
			name: s.name,
			palette: Number(s.palette),
			prompt: s.prompt ?? '',
			people: people.filter((p) => p.space_id === s.id).map((p) => ({ name: p.name, role: p.role ?? '' }))
		}));
	}

	private spaceRows(): SpaceSyncRow[] {
		return this.all<SpaceSyncRow>('SELECT * FROM space_sync');
	}

	readSpaces(): LocalSpaces {
		const rows = new Map(this.spaceRows().map((r) => [r.space_id, r]));
		const spaces = this.spacesHere();
		const looks = this.meta(SPACE_LOOKS) === '1' ? this.looks() : new Map<string, KeptLook>();
		const busy = new Set(
			this.arrays('SELECT space_id FROM tasks UNION SELECT space_id FROM notes UNION SELECT space_id FROM projects').map((r) => String(r[0]))
		);
		const live = new Set(spaces.map((s) => s.id as string));
		return {
			account: this.account(),
			spaces: spaces.map((s) => {
				const row = rows.get(s.id);
				const look = row?.role === 'member' ? looks.get(s.id) : undefined;
				return {
					id: s.id,
					name: s.name,
					palette: s.palette,
					prompt: s.prompt,
					remoteId: row?.remote_id ?? null,
					// a space from before the sync: when it last changed isn't known, so the account's change wins
					updatedAt: row?.updated_at ?? EPOCH_ISO,
					empty: !busy.has(s.id) && s.people.length === 0 && s.prompt.trim() === '',
					pending: row ? row.pending === 1 : true,
					...(look?.pending ? { look: { palette: look.palette, updatedAt: look.at } } : {})
				};
			}),
			deleted: [...rows.values()]
				.filter((r) => r.deleted_at != null && r.remote_id != null && !live.has(r.space_id))
				.map((r) => ({ id: r.space_id, remoteId: r.remote_id!, deletedAt: r.deleted_at!, pending: r.pending === 1 }))
		};
	}

	/** Ids on the account for the spaces here that have none, given what the account has ([account]). */
	assignSpaces(account: RemoteSpace[]) {
		const local = this.readSpaces();
		const ids = remoteIdsFor(local, account, this.newId);
		const rows = new Map(this.spaceRows().map((r) => [r.space_id, r]));
		const there = new Set(account.map((a) => a.id));
		const byId = new Map(local.spaces.map((s) => [s.id, s]));
		for (const [id, remote] of ids) {
			const row = rows.get(id);
			if (row?.remote_id != null) continue;
			// an empty space that joins the account's takes it as it is there
			const joins = there.has(remote) && byId.get(id)?.empty === true;
			const at = joins ? EPOCH_ISO : (row?.updated_at ?? EPOCH_ISO);
			this.run(
				`INSERT INTO space_sync (space_id, remote_id, updated_at, deleted_at, pending) VALUES (?, ?, ?, NULL, 1)
				 ON CONFLICT(space_id) DO UPDATE SET remote_id = excluded.remote_id, updated_at = excluded.updated_at`,
				[id, remote, at]
			);
		}
	}

	/** [sent] answered by [remote]: the spaces here as the account has them (see SpaceMerge). */
	private applySpaces(sent: LocalSpaces, remote: RemoteSpaces, remove = true) {
		const now = this.readSpaces();
		const live = new Set(this.spacesHere().map((s) => s.id as string));
		const deletedIds = new Set(now.deleted.map((d) => d.id));
		const steps = mergePlan(now, sent, remote, (id) => !live.has(id) && !deletedIds.has(id), this.newId).filter((s) => remove || s.kind !== 'remove');
		const kept = new Set<string>();
		const takes = steps.filter((s): s is Extract<SpaceStep, { kind: 'take' }> => s.kind === 'take');
		const take = (s: Extract<SpaceStep, { kind: 'take' }>) => this.takeSpace(s.id, s.name, s.remote.palette, s.remote.prompt);
		takes.forEach(take);
		for (const s of steps) {
			if (s.kind !== 'remove') continue;
			if (s.lostAccess) this.lose(s.id);
			else if (!this.deleteSpace(s.id, true)) kept.add(s.id);
		}
		// a name another space only left in this answer looked taken: it's free by now
		const names = new Map(this.spacesHere().map((s) => [s.id as string, s.name]));
		takes.filter((t) => names.get(t.id) !== t.name).forEach(take);
		const rows = new Map(this.spaceRows().map((r) => [r.space_id, r]));
		const forgotten: string[] = [];
		const written: { id: string; remote: string | null; at: string; deleted: string | null; pending: boolean }[] = [];
		for (const s of steps) {
			const row = rows.get(s.id);
			switch (s.kind) {
				case 'forget':
					// a new id at once: its own is what the account just refused
					if (row?.deleted_at != null) forgotten.push(s.id);
					else if (row) written.push({ id: s.id, remote: this.newId(), at: row.updated_at, deleted: null, pending: true });
					break;
				case 'take': {
					// a name only this browser uses; a space another account shares is the owner's to rename
					const renamed = s.name !== s.remote.name && s.remote.owned;
					// after the account's change even with this clock behind, or the account would keep the old name
					const at = renamed ? new Date(Math.max(Date.now(), Math.floor(micros(s.remote.updatedAt) / 1000) + 1)).toISOString() : s.remote.updatedAt;
					written.push({ id: s.id, remote: s.remote.id, at, deleted: null, pending: renamed });
					break;
				}
				case 'settle':
					if (row) written.push({ id: s.id, remote: row.remote_id, at: s.updatedAt, deleted: null, pending: false });
					break;
				case 'remove':
					if (kept.has(s.id)) {
						if (row) written.push({ id: s.id, remote: row.remote_id, at: this.now(), deleted: null, pending: true });
					} else written.push({ id: s.id, remote: s.remoteId, at: row?.updated_at ?? EPOCH_ISO, deleted: s.deletedAt, pending: false });
					break;
				case 'acknowledge':
					if (row) written.push({ id: s.id, remote: row.remote_id, at: row.updated_at, deleted: row.deleted_at, pending: false });
					break;
			}
		}
		if (forgotten.length > 0) this.run(`DELETE FROM space_sync WHERE space_id IN (${this.in(forgotten)})`, forgotten);
		// ids on the account are unique here: the ones let go first
		const upsert = (w: (typeof written)[number]) => {
			if (w.remote != null) this.run('UPDATE space_sync SET remote_id = NULL WHERE remote_id = ? AND space_id <> ?', [w.remote, w.id]);
			this.run(
				`INSERT INTO space_sync (space_id, remote_id, updated_at, deleted_at, pending) VALUES (?, ?, ?, ?, ?)
				 ON CONFLICT(space_id) DO UPDATE SET remote_id = excluded.remote_id, updated_at = excluded.updated_at, deleted_at = excluded.deleted_at, pending = excluded.pending`,
				[w.id, w.remote, w.at, w.deleted, w.pending ? 1 : 0]
			);
		};
		written.filter((w) => w.remote == null).forEach(upsert);
		written.filter((w) => w.remote != null).forEach(upsert);
		this.rememberSharing(remote);
		this.applyLooks(sent, remote);
		// the others in a shared space are people of it, to give its tasks to
		const people = new Map<string, string[]>();
		for (const row of this.spaceRows()) {
			if (row.deleted_at != null || row.remote_id == null) continue;
			people.set(
				row.space_id,
				readMembers(row.members)
					.filter((m) => m.role !== LEFT && m.id !== row.membership_id)
					.map((m) => m.name)
			);
		}
		this.knowPeople(people);
		this.rememberConflicts(takes);
	}

	private looks(): Map<string, KeptLook> {
		const kept = parseRaw(this.meta(LOOKS)) ?? {};
		return new Map(
			Object.entries(kept).flatMap(([id, l]) => {
				const v = l as Partial<KeptLook> | null;
				return typeof v?.palette === 'number' && typeof v.at === 'string' ? [[id, { palette: v.palette, at: v.at, pending: !!v.pending }]] : [];
			})
		);
	}

	private keepLooks(looks: Map<string, KeptLook>) {
		const value = looks.size > 0 ? JSON.stringify(Object.fromEntries(looks)) : null;
		if (value !== this.meta(LOOKS)) this.setMeta(LOOKS, value);
	}

	/** The spaces whose look still has to go are to send, where the account's server takes looks. */
	private sendLooks() {
		if (this.meta(SPACE_LOOKS) !== '1') return;
		for (const [id, l] of this.looks()) if (l.pending) this.run("UPDATE space_sync SET pending = 1 WHERE space_id = ? AND role = 'member' AND deleted_at IS NULL", [id]);
	}

	/**
	 * The looks this account gave to the spaces others share with it, after an answer: the account's stands, but for one
	 * chosen here while the answer travelled, that is newer: it stays seen, and goes next. Out of a space, its look goes
	 * too, as it does on the account.
	 */
	private applyLooks(sent: LocalSpaces, remote: RemoteSpaces) {
		const looks = this.looks();
		if (looks.size === 0 && remote.spaces.every((r) => r.look == null)) return;
		const went = new Map<string, SpaceLook>(sent.spaces.flatMap((s) => (s.look ? [[s.id, s.look]] : [])));
		const theirs = new Map(remote.spaces.map((r) => [r.id, r]));
		const next = new Map<string, KeptLook>();
		for (const row of this.spaceRows()) {
			if (row.deleted_at != null || row.role !== 'member') continue;
			const here = looks.get(row.space_id);
			const r = row.remote_id == null ? undefined : theirs.get(row.remote_id);
			// not in this answer, or from a server without looks: what is known stays
			if (!r || r.look === undefined) {
				if (here) next.set(row.space_id, here);
				continue;
			}
			const answered = went.get(row.space_id)?.updatedAt === here?.at;
			if (here?.pending && !answered && !(r.look && micros(r.look.updatedAt) >= micros(here.at))) next.set(row.space_id, here);
			else if (r.look) next.set(row.space_id, { palette: r.look.palette, at: r.look.updatedAt, pending: false });
		}
		this.keepLooks(next);
		for (const [id, l] of next) if (l.pending) this.run('UPDATE spaces SET palette = ? WHERE id = ? AND palette <> ?', [l.palette, id, l.palette]);
		this.sendLooks();
	}

	/** Role, membership, owner and members of each space, as the account said; written only where it changed. */
	private rememberSharing(remote: RemoteSpaces) {
		const byRemote = new Map(remote.spaces.map((s) => [s.id, s]));
		for (const row of this.spaceRows()) {
			if (row.remote_id == null || row.deleted_at != null) continue;
			const r = byRemote.get(row.remote_id);
			if (!r) continue;
			const members = r.sharing ? JSON.stringify(mergeMembers(readMembers(row.members), r.sharing.members)) : row.members;
			const role = r.owned ? 'owner' : 'member';
			const membership = r.sharing?.membershipId ?? row.membership_id;
			const owner = r.sharing?.owner ?? row.owner;
			if (role === row.role && membership === row.membership_id && owner === row.owner && members === row.members) continue;
			this.run('UPDATE space_sync SET role = ?, membership_id = ?, owner = ?, members = ? WHERE space_id = ?', [role, membership, owner, members, row.space_id]);
		}
	}

	private rememberConflicts(takes: Extract<SpaceStep, { kind: 'take' }>[]) {
		const twins = takes.filter((t) => t.twinOf != null);
		if (twins.length === 0) return;
		const live = new Map(
			this.spaceRows()
				.filter((r) => r.remote_id != null && r.deleted_at == null)
				.map((r) => [r.remote_id!, r.space_id])
		);
		const names = new Map(this.spacesHere().map((s) => [s.id as string, s.name]));
		const found = twins.flatMap((t) => {
			const keptId = live.get(t.twinOf!) ?? '';
			const kept = names.get(keptId);
			const renamed = names.get(t.id);
			return kept && renamed ? [{ kept, renamed, keptId, renamedId: t.id as string }] : [];
		});
		const known = readSpaceConflicts(this.meta(SPACE_CONFLICTS));
		this.setMeta(SPACE_CONFLICTS, JSON.stringify([...known.filter((k) => !found.some((f) => f.renamed === k.renamed)), ...found]));
	}

	/** Whoever uses the app said what becomes of the space that had to be called [renamed]: nothing to ask. */
	spaceSettled(renamed: string) {
		const left = readSpaceConflicts(this.meta(SPACE_CONFLICTS)).filter((c) => c.renamed !== renamed);
		this.setMeta(SPACE_CONFLICTS, left.length > 0 ? JSON.stringify(left) : null);
	}

	// ---- the app's rules, for what the account sends (DataEditor)

	private takeSpace(id: string, name: string, palette: number, prompt: string) {
		const spaces = this.spacesHere();
		const free = freeSpaceName(name.trim() || 'Space', spaces.filter((s) => s.id !== id).map((s) => s.name));
		const colour = Math.min(Math.max(0, Math.round(palette)), PALETTE_COUNT - 1);
		if (spaces.some((s) => s.id === id)) this.run('UPDATE spaces SET name = ?, palette = ?, prompt = ? WHERE id = ?', [free, colour, prompt, id]);
		else
			this.run('INSERT INTO spaces (id, position, name, palette, prompt) VALUES (?, (SELECT COALESCE(MAX(position), -1) + 1 FROM spaces), ?, ?, ?)', [
				id,
				free,
				colour,
				prompt
			]);
	}

	private tasksWhere(where: string, bind: SqlValue[] = []): Task[] {
		return this.arrays(`${TASK_SELECT} WHERE ${where} ORDER BY t.position`, bind).map(taskFromRow);
	}

	private notesWhere(where: string, bind: SqlValue[] = []): Note[] {
		return this.arrays(`${NOTE_SELECT} WHERE ${where} ORDER BY n.position`, bind).map(noteFromRow);
	}

	private projectsHere(): Project[] {
		return this.all<{ id: string; space_id: string; name: string; icon: string }>('SELECT id, space_id, name, icon FROM projects ORDER BY position').map((p) => ({
			id: p.id as ProjectId,
			space: p.space_id as SpaceId,
			name: p.name,
			icon: p.icon ?? ''
		}));
	}

	/** An entry of the trash, as LocalStore.trashEntry makes them. */
	private toTrash(entry: Omit<Trashed, 'id' | 'at' | 'spaceNames'>): number {
		const spaces = this.spacesHere();
		const ids = new Set<string>([...entry.tasks.map((t) => t.space), ...entry.notes.map((n) => n.space), ...entry.projects.map((p) => p.space)]);
		if (entry.space) ids.add(entry.space.id);
		const spaceNames = Object.fromEntries(spaces.filter((s) => ids.has(s.id)).map((s) => [s.id, s.name])) as Record<SpaceId, string>;
		if (entry.space) spaceNames[entry.space.id] = entry.space.name;
		const top = Number(this.value('SELECT COALESCE(MAX(id), 0) FROM trash') ?? 0);
		const id = Math.max(Date.now(), top + 1, this.lastTrashId + 1);
		this.lastTrashId = id;
		const full: Trashed = { ...entry, id, at: localDateTimeOf(new Date()), spaceNames };
		this.run('INSERT OR REPLACE INTO trash (id, at, label, data) VALUES (?, ?, ?, ?)', [id, isoDateTime(full.at), full.label, JSON.stringify(trashedJson(full))]);
		return id;
	}

	/**
	 * Removes space [id] with what is in it, into the trash unless [toTrash] is false; never the last space. The links
	 * other tasks had to what goes are emptied (and come back with it).
	 */
	private deleteSpace(id: string, toTrash: boolean): boolean {
		const spaces = this.spacesHere();
		const space = spaces.find((s) => s.id === id);
		if (!space || spaces.length <= 1) return false;
		const tasks = this.tasksWhere('t.space_id = ?', [id]);
		const notes = this.notesWhere('n.space_id = ?', [id]);
		const projects = this.projectsHere().filter((p) => p.space === id);
		const goneTasks = new Set(tasks.map((t) => t.id as string));
		const goneNotes = new Set(notes.map((n) => n.id as string));
		const others = this.tasksWhere('t.space_id <> ? AND (t.parent_id IS NOT NULL OR t.note_id IS NOT NULL)', [id]);
		const relinks: Relink[] = [];
		for (const t of others) {
			if (t.parentId && goneTasks.has(t.parentId)) relinks.push({ field: 'Parent', before: t.parentId, after: null, taskId: t.id, noteId: null });
			if (t.noteId && goneNotes.has(t.noteId)) relinks.push({ field: 'Note', before: t.noteId, after: null, taskId: t.id, noteId: null });
		}
		if (toTrash) {
			const content = [
				tasks.length > 0 ? `${tasks.length} ${tasks.length === 1 ? 'task' : 'tasks'}` : null,
				notes.length > 0 ? `${notes.length} ${notes.length === 1 ? 'note' : 'notes'}` : null
			].filter(Boolean);
			this.toTrash({
				label: `Space “${space.name}”` + (content.length > 0 ? ` with ${content.join(' and ')}` : ''),
				tasks,
				taskIndex: 0,
				notes,
				noteIndex: 0,
				projects,
				projectIndex: 0,
				space,
				relinks
			});
		}
		this.run('DELETE FROM spaces WHERE id = ?', [id]);
		this.run('DELETE FROM people WHERE space_id = ?', [id]);
		this.run('DELETE FROM projects WHERE space_id = ?', [id]);
		for (const t of tasks) this.runAll(deleteTask(t.id));
		for (const n of notes) this.runAll(deleteNote(n.id));
		for (const r of relinks) this.run(`UPDATE tasks SET ${r.field === 'Parent' ? 'parent_id' : 'note_id'} = NULL WHERE id = ?`, [r.taskId]);
		return true;
	}

	/**
	 * This account is out of shared space [id] (removed by its owner, or it left): the space and what of it is on the
	 * account go without the trash, and nothing about them is sent. What is only here goes to the trash with the space,
	 * as no one else has it. When it is the last space, an empty Personal is made first.
	 */
	private lose(id: string) {
		const spaces = this.spacesHere();
		if (!spaces.some((s) => s.id === id)) return;
		const projects = this.projectsHere()
			.filter((p) => p.space === id)
			.map((p) => p.id as string);
		const notes = this.arrays('SELECT id FROM notes WHERE space_id = ?', [id]).map((r) => String(r[0]));
		const tasks = this.arrays('SELECT id FROM tasks WHERE space_id = ?', [id]).map((r) => String(r[0]));
		const notesOn = new Set(
			this.chunked<{ note_id: string }>('SELECT note_id FROM note_sync WHERE note_id IN (#) AND base_revision > 0 AND deleted_at IS NULL', notes).map((r) => r.note_id)
		);
		const tasksOn = new Set(
			this.chunked<{ task_id: string }>('SELECT task_id FROM task_sync WHERE task_id IN (#) AND base_revision > 0 AND deleted_at IS NULL', tasks).map((r) => r.task_id)
		);
		const onlyHere = tasks.some((t) => !tasksOn.has(t)) || notes.some((n) => !notesOn.has(n));
		if (spaces.length <= 1) this.takeSpace(this.newId(), 'Personal', 0, '');
		this.deleteSpace(id, onlyHere);
		for (const [table, key, ids] of [
			['project_sync', 'project_id', projects],
			['note_sync', 'note_id', notes],
			['task_sync', 'task_id', tasks]
		] as const) {
			for (let i = 0; i < ids.length; i += 500) {
				const part = ids.slice(i, i + 500);
				this.run(`DELETE FROM ${table} WHERE ${key} IN (${this.in(part)})`, part);
			}
		}
	}

	/** [names] as people of their spaces, those that aren't yet. */
	private knowPeople(names: Map<string, string[]>) {
		const spaces = this.spacesHere();
		for (const [space, those] of names) {
			const s = spaces.find((x) => x.id === space);
			if (!s) continue;
			const keys = new Set(s.people.map((p) => personKey(p.name)));
			let position = s.people.length;
			for (const raw of those) {
				const name = raw.trim().replace(/\s+/g, ' ');
				if (name === '' || name.toLowerCase() === ME || keys.has(personKey(name))) continue;
				keys.add(personKey(name));
				this.run('INSERT INTO people (space_id, position, name, role) VALUES (?, ?, ?, ?)', [space, position++, name, '']);
			}
		}
	}

	/**
	 * Project [id] in [space] called [name]; the projects of [joins] become it, with their tasks and notes. [icon] null
	 * (a server or a project from before icons) leaves the one chosen here, even on a rename; "" takes it off.
	 */
	private takeProject(id: string, space: string, name: string, joins: string[], icon: string | null = null) {
		const replaced = joins.filter((j) => j !== id);
		for (const p of [id, ...replaced]) {
			this.run('UPDATE tasks SET project_id = ?, space_id = ? WHERE project_id = ?', [id, space, p]);
			this.run('UPDATE notes SET project_id = ?, space_id = ? WHERE project_id = ?', [id, space, p]);
		}
		if (replaced.length > 0) this.run(`DELETE FROM projects WHERE id IN (${this.in(replaced)})`, replaced);
		this.run(
			`INSERT INTO projects (id, space_id, position, name, icon) VALUES (?, ?, (SELECT COALESCE(MAX(position), -1) + 1 FROM projects), ?, COALESCE(?, ''))
			 ON CONFLICT(id) DO UPDATE SET space_id = excluded.space_id, name = excluded.name, icon = COALESCE(?, projects.icon)`,
			[id, space, name, icon, icon]
		);
	}

	/** Deletes project [id] into the trash; its tasks and notes stay, without a project. */
	private deleteProject(id: string) {
		const projects = this.projectsHere();
		const p = projects.find((x) => x.id === id);
		if (!p) return;
		const relinks: Relink[] = [
			...this.arrays('SELECT id FROM tasks WHERE project_id = ?', [id]).map((r) => ({
				field: 'Project' as const,
				before: id,
				after: null,
				taskId: String(r[0]) as TaskId,
				noteId: null
			})),
			...this.arrays('SELECT id FROM notes WHERE project_id = ?', [id]).map((r) => ({
				field: 'Project' as const,
				before: id,
				after: null,
				taskId: null,
				noteId: String(r[0]) as NoteId
			}))
		];
		this.toTrash({ label: `Project “${p.name}”`, tasks: [], taskIndex: 0, notes: [], noteIndex: 0, projects: [p], projectIndex: projects.indexOf(p), space: null, relinks });
		this.run('DELETE FROM projects WHERE id = ?', [id]);
		this.run('UPDATE tasks SET project_id = NULL WHERE project_id = ?', [id]);
		this.run('UPDATE notes SET project_id = NULL WHERE project_id = ?', [id]);
	}

	/** A project belongs to one space: a note or task elsewhere leaves it. Tags are three at most. */
	private fitProject(projectId: string | null, space: string, projects: Map<string, Project>): ProjectId | null {
		if (projectId == null) return null;
		return projects.get(projectId)?.space === space ? (projectId as ProjectId) : null;
	}

	/** Notes as the account has them, written here: changed where they are, new ones at the top. */
	private writeNotes(taken: Note[]) {
		if (taken.length === 0) return;
		const projects = new Map(this.projectsHere().map((p) => [p.id as string, p]));
		const here = new Set(this.chunked<{ id: string }>('SELECT id FROM notes WHERE id IN (#)', taken.map((n) => n.id)).map((r) => r.id));
		for (const n of taken) {
			const fitted: Note = { ...n, projectId: this.fitProject(n.projectId, n.space, projects), tags: capTags(n.tags).slice(0, MAX_TAGS) };
			this.runAll(here.has(n.id) ? updateNote(fitted) : insertNote(fitted));
		}
	}

	/** Notes deleted on the account: each into the trash, with the links tasks had to it emptied. */
	private trashNotes(ids: string[]) {
		for (const id of ids) {
			const [n] = this.notesWhere('n.id = ?', [id]);
			if (!n) continue;
			const linked = this.arrays('SELECT id FROM tasks WHERE note_id = ?', [id]).map((r) => String(r[0]) as TaskId);
			this.toTrash({
				label: `Note “${n.title.trim() || 'Untitled'}”`,
				tasks: [],
				taskIndex: 0,
				notes: [n],
				noteIndex: 0,
				projects: [],
				projectIndex: 0,
				space: null,
				relinks: linked.map((t) => ({ field: 'Note', before: id, after: null, taskId: t, noteId: null }))
			});
			this.runAll(deleteNote(id as NoteId));
			this.run('UPDATE tasks SET note_id = NULL WHERE note_id = ?', [id]);
		}
	}

	/**
	 * Gives note [old] a new id (the account can't take its own: not a UUID, or another's), with the tasks that point to
	 * it; it then goes as new. False when there is no [old].
	 */
	private changeNoteId(old: string): boolean {
		if (this.value('SELECT 1 FROM notes WHERE id = ?', [old]) == null) return false;
		const id = this.newId();
		for (const [table, key] of [
			['notes', 'id'],
			['note_bodies', 'note_id'],
			['note_tags', 'note_id'],
			['note_filter_tags', 'note_id'],
			['note_attachments', 'note_id'],
			['web_note_edits', 'note_id']
		]) {
			this.run(`UPDATE ${table} SET ${key} = ? WHERE ${key} = ?`, [id, old]);
		}
		const linked = this.arrays('SELECT id FROM tasks WHERE note_id = ?', [old]).map((r) => String(r[0]));
		this.run('UPDATE tasks SET note_id = ? WHERE note_id = ?', [id, old]);
		this.run('DELETE FROM note_sync WHERE note_id = ?', [old]);
		const now = this.now();
		this.run(
			'INSERT INTO note_sync (note_id, base_revision, text_base_revision, updated_at, text_updated_at, deleted_at, pending, text_pending, raw, error) VALUES (?, 0, 0, ?, ?, NULL, 1, 1, NULL, NULL)',
			[id, now, now]
		);
		// the tasks now point to a note that goes as new: they go again too
		this.markTasks(linked);
		return true;
	}

	private markTasks(ids: string[]) {
		const now = this.now();
		for (const id of ids) {
			this.run(
				`INSERT INTO task_sync (task_id, base_revision, updated_at, deleted_at, pending, raw, who, error) VALUES (?, 0, ?, NULL, 1, NULL, NULL, NULL)
				 ON CONFLICT(task_id) DO UPDATE SET updated_at = excluded.updated_at, deleted_at = NULL, pending = 1, error = NULL`,
				[id, now]
			);
		}
	}

	/** Gives task [old] a new id, with its subtasks; it then goes as new. False when there is no [old]. */
	private changeTaskId(old: string): boolean {
		if (this.value('SELECT 1 FROM tasks WHERE id = ?', [old]) == null) return false;
		const id = this.newId();
		this.run('UPDATE tasks SET id = ? WHERE id = ?', [id, old]);
		this.run('UPDATE task_tags SET task_id = ? WHERE task_id = ?', [id, old]);
		this.run('UPDATE task_reminders SET task_id = ? WHERE task_id = ?', [id, old]);
		const children = this.arrays('SELECT id FROM tasks WHERE parent_id = ?', [old]).map((r) => String(r[0]));
		this.run('UPDATE tasks SET parent_id = ? WHERE parent_id = ?', [id, old]);
		this.run('DELETE FROM task_sync WHERE task_id = ?', [old]);
		this.markTasks([id, ...children]);
		return true;
	}

	/** Tasks as the account has them: changed where they are, new ones at the top; their people become the space's. */
	private writeTasks(taken: Task[]) {
		if (taken.length === 0) return;
		const projects = new Map(this.projectsHere().map((p) => [p.id as string, p]));
		const here = new Set(this.chunked<{ id: string }>('SELECT id FROM tasks WHERE id IN (#)', taken.map((t) => t.id)).map((r) => r.id));
		for (const t of taken) {
			const fitted: Task = { ...t, projectId: this.fitProject(t.projectId, t.space, projects), tags: capTags(t.tags) };
			this.runAll(here.has(t.id) ? updateTask(fitted) : insertTask(fitted));
		}
		const people = new Map<string, string[]>();
		for (const t of taken) if (t.who !== '' && t.who !== ME) people.set(t.space, [...(people.get(t.space) ?? []), t.who]);
		this.knowPeople(people);
	}

	/** Tasks deleted on the account: each into the trash; their subtasks stay, without a parent. The entry of each. */
	private trashTasks(ids: string[]): Map<string, number> {
		const entries = new Map<string, number>();
		for (const id of ids) {
			const [t] = this.tasksWhere('t.id = ?', [id]);
			if (!t) continue;
			entries.set(id, this.toTrash({ label: `Task “${t.title}”`, tasks: [t], taskIndex: 0, notes: [], noteIndex: 0, projects: [], projectIndex: 0, space: null, relinks: [] }));
			this.runAll(deleteTask(id as TaskId));
			this.run('UPDATE tasks SET parent_id = NULL WHERE parent_id = ?', [id]);
		}
		return entries;
	}

	// ---- what two people did to one task

	/** This account settled the conflict on [kind] of [task], or its value isn't the other's any more: nothing to ask. */
	settled(task: string, kind: string) {
		const known = readConflicts(this.meta(TASK_CONFLICTS));
		this.keepConflicts(known.filter((c) => c.task !== task || c.kind !== kind));
	}

	private keepConflicts(all: StoredConflict[]) {
		const value = all.length > 0 ? JSON.stringify(all) : null;
		if (value !== this.meta(TASK_CONFLICTS)) this.setMeta(TASK_CONFLICTS, value);
	}

	/**
	 * The conflicts after an answer: [found] now, and the ones there were, for the tasks it brought ([before] and
	 * [after]). One whose value was changed here meanwhile is settled; the other's newer value takes the place of theirs,
	 * and one that is now what was put here settles it. Nothing is asked of a task that went, or of one gone that is back.
	 */
	private rememberTaskConflicts(found: StoredConflict[], before: Map<string, Task>, after: Map<string, Task>, by: Map<string, string>) {
		const known = readConflicts(this.meta(TASK_CONFLICTS));
		if (known.length === 0 && found.length === 0) return;
		const kept = known.flatMap((c) => {
			if (found.some((f) => f.task === c.task && (f.kind === c.kind || f.kind === 'gone' || f.kind === 'deleted'))) return [];
			const was = before.get(c.task);
			const now = after.get(c.task);
			if (!was || !now || c.kind === 'gone' || c.kind === 'deleted') return [c];
			if (!samePart(conflictPart(was, c.kind), c.theirs)) return [];
			const theirs = conflictPart(now, c.kind);
			if (samePart(theirs, c.theirs)) return [{ ...c, title: now.title }];
			return samePart(theirs, c.mine) ? [] : [{ ...c, title: now.title, theirs, by: by.get(c.task) ?? c.by }];
		});
		const all = [...kept, ...found];
		const there = new Set(this.chunked<{ id: string }>('SELECT id FROM tasks WHERE id IN (#)', [...new Set(all.map((c) => c.task))]).map((r) => r.id));
		this.keepConflicts(all.filter((c) => there.has(c.task) !== (c.kind === 'gone')));
	}

	// ---- projects

	private projectRows(): ProjectSyncRow[] {
		return this.all<ProjectSyncRow>('SELECT * FROM project_sync');
	}

	/** The project changes to send, each with its id on the account (given here, once, to those without one). */
	prepareProjects(): PendingProject[] {
		const rows = new Map(this.projectRows().map((r) => [r.project_id, r]));
		const projects = this.projectsHere();
		for (const p of projects) {
			const row = rows.get(p.id);
			if (row?.remote_id != null) continue;
			if (row) this.run('UPDATE project_sync SET remote_id = ? WHERE project_id = ?', [this.newId(), p.id]);
			// from before the sync: of unknown age
			else
				this.run('INSERT INTO project_sync (project_id, remote_id, updated_at, deleted_at, base_revision, pending, error) VALUES (?, ?, ?, NULL, 0, 1, NULL)', [
					p.id,
					this.newId(),
					EPOCH_ISO
				]);
		}
		const live = new Map(projects.map((p) => [p.id as string, p]));
		return this.all<ProjectSyncRow>('SELECT * FROM project_sync WHERE pending AND remote_id IS NOT NULL').map((r) => {
			const p = live.get(r.project_id);
			return {
				local: p ? { id: p.id, space: p.space, name: p.name, icon: p.icon } : null,
				localId: r.project_id,
				remoteId: r.remote_id!,
				updatedAt: r.updated_at,
				deletedAt: r.deleted_at,
				baseRevision: Number(r.base_revision)
			};
		});
	}

	// ---- notes

	/**
	 * The note changes to send, each with its ids on the account; notes never sent get their bookkeeping, and an id the
	 * account can't take a UUID, first. A text changed after [quietSince] waits (someone may be writing it); a note
	 * whose space isn't on the account yet waits too. Each text declares at most [noteBlobs] pictures.
	 */
	prepareNotes(quietSince: string, noteBlobs = 100): PendingNote[] {
		// notes from before the sync, or made where it didn't run: their bookkeeping, of unknown age (the account wins)
		const never = this.arrays('SELECT id FROM notes WHERE id NOT IN (SELECT note_id FROM note_sync)').map((r) => String(r[0]));
		for (const id of never) {
			this.run(
				'INSERT INTO note_sync (note_id, base_revision, text_base_revision, updated_at, text_updated_at, deleted_at, pending, text_pending, raw, error) VALUES (?, 0, 0, ?, ?, NULL, 1, 1, NULL, NULL)',
				[id, EPOCH_ISO, EPOCH_ISO]
			);
		}
		// an id the account can't take (an old import's) gets one, once, with its links
		for (const r of this.all<{ note_id: string }>('SELECT note_id FROM note_sync WHERE (pending OR text_pending) AND deleted_at IS NULL')) {
			if (!CANONICAL_UUID.test(r.note_id)) this.changeNoteId(r.note_id);
		}
		const rows = this.all<NoteSyncRow>('SELECT * FROM note_sync WHERE pending OR text_pending');
		const ids = rows.filter((r) => r.deleted_at == null).map((r) => r.note_id);
		const notes = new Map(this.chunkedArrays(`${NOTE_SELECT} WHERE n.id IN (#)`, ids).map(noteFromRow).map((n) => [n.id as string, n]));
		const spaceRemote = this.spaceRemoteIds();
		const projectRemote = this.projectRemoteIds();
		const quiet = micros(quietSince);
		const out: PendingNote[] = [];
		for (const row of rows) {
			if (row.deleted_at != null) {
				// what the account never had needs no word
				if (row.base_revision <= 0) {
					this.run('DELETE FROM note_sync WHERE note_id = ?', [row.note_id]);
					continue;
				}
				out.push({
					id: row.note_id,
					spaceId: null,
					projectId: null,
					data: null,
					title: '',
					body: '',
					updatedAt: row.updated_at,
					textUpdatedAt: row.text_updated_at,
					baseRevision: Number(row.base_revision),
					textBaseRevision: Number(row.text_base_revision),
					deletedAt: row.deleted_at,
					withText: false,
					headerKnown: false,
					textKnown: false,
					blobs: [],
					bytes: 300
				});
				continue;
			}
			const note = notes.get(row.note_id);
			if (!note) continue;
			const space = spaceRemote.get(note.space);
			if (!space) continue;
			// being written: it goes once the writing stops
			if (row.text_pending === 1 && micros(row.text_updated_at) > quiet) continue;
			const withText = row.text_pending === 1 || Number(row.text_base_revision) === 0;
			const data = writeNoteData(noteHeaderOf(note), parseRaw(row.raw));
			const blobs = withText ? this.declared(note.body).slice(0, noteBlobs) : [];
			out.push({
				id: row.note_id,
				spaceId: space,
				projectId: note.projectId ? (projectRemote.get(note.projectId) ?? null) : null,
				data,
				title: note.title,
				body: note.body,
				updatedAt: row.updated_at,
				textUpdatedAt: row.text_updated_at,
				baseRevision: Number(row.base_revision),
				textBaseRevision: Number(row.text_base_revision),
				deletedAt: null,
				withText,
				headerKnown: row.pending === 1 && this.headerKnown(row),
				textKnown: row.text_pending === 1 && row.text_base != null && Number(row.text_base_revision) > 0,
				blobs,
				bytes: 300 + JSON.stringify(data).length + (withText ? note.title.length * 3 + new TextEncoder().encode(note.body).length : 0)
			});
		}
		return out;
	}

	/** Whether [raw] and [base_links] are the header a change here was made from. */
	private headerKnown(row: NoteSyncRow): boolean {
		return Number(row.base_revision) > 0 && row.base_links != null && parseRaw(row.raw) != null;
	}

	/** Whether [raw] is the task a change here was made from. */
	private taskKnown(row: TaskSyncRow): boolean {
		return Number(row.base_revision) > 0 && parseRaw(row.raw) != null;
	}

	/** The pictures [body] shows, as it declares them: their size as the account told it, 0 where not known. */
	private declared(body: string): NoteBlob[] {
		const files = imageFiles(body);
		if (files.length === 0) return [];
		const told = new Map(
			this.chunked<{ hash: string; width: number; height: number; bytes: number }>(
				'SELECT hash, width, height, bytes FROM blob_sync WHERE hash IN (#) AND width > 0',
				files.map(imageHash)
			).map((r) => [r.hash, r])
		);
		const here = new Map(
			this.chunked<{ hash: string; width: number; height: number; bytes: number }>('SELECT hash, width, height, bytes FROM attachments WHERE hash IN (#)', files.map(imageHash)).map(
				(r) => [r.hash, r]
			)
		);
		return files.map((file) => {
			const r = here.get(imageHash(file)) ?? told.get(imageHash(file));
			return { file, width: Number(r?.width ?? 0), height: Number(r?.height ?? 0), bytes: Number(r?.bytes ?? 0) };
		});
	}

	/** Texts that came in [space]: the pictures they show are the account's, with their size when declared. */
	private picturesCame(space: string, body: string, blobs: NoteBlob[]) {
		const declared = new Map(blobs.map((b) => [imageHash(b.file), b]));
		const shown = new Map<string, NoteBlob>();
		for (const f of imageFiles(body)) shown.set(imageHash(f), declared.get(imageHash(f)) ?? { file: f, width: 0, height: 0, bytes: 0 });
		for (const b of blobs) if (!shown.has(imageHash(b.file))) shown.set(imageHash(b.file), b);
		// one added here isn't the account's to give: it is for this browser to send
		const here = new Set(this.chunked<{ hash: string }>('SELECT hash FROM attachments WHERE hash IN (#)', [...shown.keys()]).map((r) => r.hash));
		for (const [hash, b] of shown) {
			if (!/^[0-9a-f]{64}$/.test(hash) || here.has(hash)) continue;
			this.run(
				`INSERT INTO blob_sync (hash, space_id, file, state, wanted, width, height, bytes, error, updated_at) VALUES (?, ?, ?, 'remote', 0, ?, ?, ?, NULL, ?)
				 ON CONFLICT(hash, space_id) DO UPDATE SET width = excluded.width, height = excluded.height, bytes = excluded.bytes
				 WHERE blob_sync.width = 0 AND excluded.width > 0`,
				[hash, space, b.file, Math.max(0, b.width), Math.max(0, b.height), Math.max(0, b.bytes), this.now()]
			);
		}
	}

	// ---- the pictures added here (the app's BlobStore)

	/** The pictures to upload: shown by a note in a space on the account, added in this browser, not known in that space. */
	uploads(): BlobItem[] {
		return this.arrays(
			`SELECT DISTINCT n.space_id, s.remote_id, a.hash, f.mime FROM note_attachments a
			 JOIN notes n ON n.id = a.note_id JOIN space_sync s ON s.space_id = n.space_id JOIN attachments f ON f.hash = a.hash
			 WHERE s.remote_id IS NOT NULL AND s.deleted_at IS NULL
			 AND NOT EXISTS (SELECT 1 FROM blob_sync b WHERE b.hash = a.hash AND b.space_id = n.space_id)`
		).map(([space, remoteSpace, hash, mime]) => ({ space: String(space), remoteSpace: String(remoteSpace), file: `${hash}.${pictureExtension(String(mime))}` }));
	}

	private picture(item: BlobItem, state: 'held' | 'refused' | 'remote', error: string | null) {
		this.run(
			`INSERT INTO blob_sync (hash, space_id, file, state, wanted, width, height, bytes, error, updated_at) VALUES (?, ?, ?, ?, 0, 0, 0, 0, ?, ?)
			 ON CONFLICT(hash, space_id) DO UPDATE SET state = excluded.state, wanted = 0, error = excluded.error, updated_at = excluded.updated_at`,
			[imageHash(item.file), item.space, item.file, state, error, this.now()]
		);
	}

	/** The space on the account has [item]. */
	pictureHeld(item: BlobItem) {
		this.picture(item, 'held', null);
	}

	/** The account won't take [item] ([why]: its error's code); not tried again. */
	pictureRefused(item: BlobItem, why: string) {
		this.picture(item, 'refused', why);
	}

	/** [item] isn't here any more: the account's to give. */
	pictureAway(item: BlobItem) {
		this.picture(item, 'remote', null);
	}

	private spaceRemoteIds(): Map<string, string> {
		return new Map(
			this.spaceRows()
				.filter((r) => r.deleted_at == null && r.remote_id != null)
				.map((r) => [r.space_id, r.remote_id!])
		);
	}

	private projectRemoteIds(): Map<string, string> {
		return new Map(
			this.projectRows()
				.filter((r) => r.remote_id != null && r.deleted_at == null)
				.map((r) => [r.project_id, r.remote_id!])
		);
	}

	// ---- tasks

	/**
	 * The task changes to send, tasks without a parent first, each with its ids on the account and its `who` as it
	 * travels. A task whose space isn't on the account yet waits, as does one for you in a space whose membership isn't
	 * known yet. What it points to that the account will have but hasn't yet is in waitsForNote / waitsForParent.
	 */
	prepareTasks(): PendingTask[] {
		// an id the account can't take (the demo's, an old import's) gets one, once, with its subtasks
		const odd = [
			...this.arrays('SELECT id FROM tasks WHERE id NOT IN (SELECT task_id FROM task_sync)').map((r) => String(r[0])),
			...this.arrays('SELECT task_id FROM task_sync WHERE pending AND deleted_at IS NULL').map((r) => String(r[0]))
		].filter((id, i, all) => !CANONICAL_UUID.test(id) && all.indexOf(id) === i);
		for (const id of odd) this.changeTaskId(id);
		// tasks from before the sync: their bookkeeping, of unknown age
		for (const r of this.arrays('SELECT id FROM tasks WHERE id NOT IN (SELECT task_id FROM task_sync)')) {
			this.run('INSERT INTO task_sync (task_id, base_revision, updated_at, deleted_at, pending, raw, who, error) VALUES (?, 0, ?, NULL, 1, NULL, NULL, NULL)', [
				String(r[0]),
				EPOCH_ISO
			]);
		}
		const rows = this.all<TaskSyncRow>('SELECT * FROM task_sync WHERE pending');
		const tasks = new Map(
			this.chunkedArrays(`${TASK_SELECT} WHERE t.id IN (#)`, rows.filter((r) => r.deleted_at == null).map((r) => r.task_id))
				.map(taskFromRow)
				.map((t) => [t.id as string, t])
		);
		const spaces = new Map(this.spaceRows().filter((r) => r.deleted_at == null && r.remote_id != null).map((r) => [r.space_id, r]));
		const projectRemote = this.projectRemoteIds();
		const noteIds = [...new Set([...tasks.values()].flatMap((t) => (t.noteId ? [t.noteId as string] : [])))];
		const notes = new Map(this.chunked<NoteSyncRow>('SELECT * FROM note_sync WHERE note_id IN (#)', noteIds).map((r) => [r.note_id, r]));
		const parentIds = [...new Set([...tasks.values()].flatMap((t) => (t.parentId ? [t.parentId as string] : [])))];
		const parents = new Map(this.chunked<TaskSyncRow>('SELECT * FROM task_sync WHERE task_id IN (#)', parentIds).map((r) => [r.task_id, r]));
		const coming = (pending: boolean, base: number, deleted: boolean, error: string | null) => pending && base <= 0 && !deleted && error == null;
		const out: PendingTask[] = [];
		for (const row of rows) {
			if (row.deleted_at != null) {
				if (row.base_revision <= 0) {
					this.run('DELETE FROM task_sync WHERE task_id = ?', [row.task_id]);
					continue;
				}
				out.push({
					id: row.task_id,
					spaceId: null,
					projectId: null,
					noteId: null,
					parentId: null,
					data: null,
					updatedAt: row.updated_at,
					baseRevision: Number(row.base_revision),
					deletedAt: row.deleted_at,
					waitsForNote: null,
					waitsForParent: null,
					known: this.taskKnown(row),
					bytes: 300
				});
				continue;
			}
			const task = tasks.get(row.task_id);
			if (!task) continue;
			const space = spaces.get(task.space);
			if (!space) continue;
			const raw = parseRaw(row.raw);
			// `who` as it came while nobody here changed it; "me" waits for this account's membership in the space
			const who = raw && row.who != null && row.who === task.who ? whoOf(raw) : new SpaceWho(space.membership_id, readMembers(space.members)).wire(task.who);
			if (who == null) continue;
			const note = task.noteId ? notes.get(task.noteId) : undefined;
			const parent = task.parentId ? parents.get(task.parentId) : undefined;
			const data = writeTaskData(task, who, raw);
			out.push({
				id: task.id,
				spaceId: space.remote_id,
				projectId: task.projectId ? (projectRemote.get(task.projectId) ?? null) : null,
				noteId: task.noteId,
				parentId: task.parentId,
				data,
				updatedAt: row.updated_at,
				baseRevision: Number(row.base_revision),
				deletedAt: null,
				waitsForNote:
					note && coming(note.pending === 1 || note.text_pending === 1, Number(note.base_revision), note.deleted_at != null, note.error) ? note.note_id : null,
				waitsForParent: parent && coming(parent.pending === 1, Number(parent.base_revision), parent.deleted_at != null, parent.error) ? parent.task_id : null,
				known: this.taskKnown(row),
				bytes: 300 + JSON.stringify(data).length
			});
		}
		// tasks without a parent first, then subtasks
		return [...out.filter((t) => t.parentId == null), ...out.filter((t) => t.parentId != null)];
	}

	// ---- applying an answer

	/**
	 * Applies [delta], the answer to [sentSpaces], [sent], [sentNotes] and [sentTasks], and moves the cursor; what
	 * changed here since it was sent stays to be sent. False (and nothing of the cursor moved past it) when this browser
	 * is no longer in step with [account], or when something has to wait for a later answer. Runs quietly.
	 */
	apply(
		account: string,
		sentSpaces: LocalSpaces,
		sent: PendingProject[],
		delta: SyncDelta,
		initial: boolean,
		sentNotes: PendingNote[] = [],
		sentTasks: PendingTask[] = []
	): boolean {
		if (this.account() !== account) return false;
		// two changes to join, and the rules that join them couldn't be fetched: nothing is applied, the next sync tries again
		if (this.rules() == null && this.joins(delta, sentNotes, sentTasks)) return false;
		const remoteSpaces = delta.spaces;
		// parents first, but deleted spaces stay until what moved out of them is applied
		this.applySpaces(sentSpaces, { ...remoteSpaces, deleted: [] }, false);
		const spaceIds = new Map(
			this.spaceRows()
				.filter((r) => r.deleted_at == null && r.remote_id != null)
				.map((r) => [r.remote_id!, r.space_id])
		);
		const liveSpaces = new Set(this.spacesHere().map((s) => s.id as string));
		const spaceHere = (remote: string | null) => {
			const id = remote == null ? undefined : spaceIds.get(remote);
			return id != null && liveSpaces.has(id) ? id : null;
		};
		const goneOnAccount = (remote: string | null) => this.spaceRows().some((r) => r.remote_id === remote && r.deleted_at != null);
		let blocked: number | null = null;
		const block = (revision: number) => (blocked = blocked == null ? revision : Math.min(blocked, revision));

		this.applyProjects(delta, sent, spaceHere, goneOnAccount, block, remoteSpaces);
		this.applyNotes(delta, sentNotes, spaceHere, goneOnAccount, block);
		this.applyTasks(delta, sentTasks, spaceHere, goneOnAccount, block);

		if (!delta.more && blocked == null) this.applySpaces(sentSpaces, remoteSpaces);
		const next = blocked != null ? Math.min(delta.nextSince, Math.max(0, (blocked as number) - 1)) : delta.nextSince;
		this.setMeta(CURSOR, String(next));
		if (delta.epoch && this.epoch() !== delta.epoch) this.setMeta(EPOCH, delta.epoch);
		if (initial && !delta.more && blocked == null) this.setMeta(INITIALIZED, '1');
		return blocked == null;
	}

	private applyProjects(
		delta: SyncDelta,
		sent: PendingProject[],
		spaceHere: (remote: string | null) => string | null,
		goneOnAccount: (remote: string | null) => boolean,
		block: (revision: number) => void,
		remoteSpaces: RemoteSpaces
	) {
		const sentById = new Map(sent.map((p) => [p.remoteId, p]));
		const local = () => new Map(this.projectsHere().map((p) => [p.id as string, p]));
		const unchanged = (row: ProjectSyncRow) => {
			const s = sentById.get(row.remote_id ?? '');
			if (!s) return false;
			const p = local().get(row.project_id);
			const now = p ? { id: p.id as string, space: p.space as string, name: p.name, icon: p.icon } : null;
			return s.updatedAt === row.updated_at && s.deletedAt === row.deleted_at && JSON.stringify(s.local) === JSON.stringify(now);
		};
		const upsertRow = (id: string, remote: string | null, at: string, deleted: string | null, base: number, pending: boolean, error: string | null) =>
			this.run(
				`INSERT INTO project_sync (project_id, remote_id, updated_at, deleted_at, base_revision, pending, error) VALUES (?, ?, ?, ?, ?, ?, ?)
				 ON CONFLICT(project_id) DO UPDATE SET remote_id = excluded.remote_id, updated_at = excluded.updated_at, deleted_at = excluded.deleted_at,
				 base_revision = excluded.base_revision, pending = excluded.pending, error = excluded.error`,
				[id, remote, at, deleted, base, pending ? 1 : 0, error]
			);
		const take = (p: RemoteProject, requested: string | null = null) => {
			const all = this.projectRows();
			const row = all.find((r) => r.remote_id === p.id) ?? (requested ? all.find((r) => r.remote_id === requested) : undefined);
			if (row && Number(row.base_revision) > p.revision) return;
			const parent = spaceHere(p.spaceId);
			if (parent == null) {
				if (!goneOnAccount(p.spaceId)) block(p.revision);
				return;
			}
			if (row && row.pending === 1 && !unchanged(row)) return;
			const projects = [...local().values()];
			const same = projects.find((x) => x.space === parent && sameProjectName(x.name, p.name));
			const id = row?.project_id ?? same?.id ?? p.id;
			const joins = same ? [same.id as string] : [];
			this.takeProject(id, parent, p.name, joins, p.icon);
			const obsolete = all.filter((r) => r.project_id !== id && (r.remote_id === p.id || joins.includes(r.project_id))).map((r) => r.project_id);
			if (obsolete.length > 0) this.run(`DELETE FROM project_sync WHERE project_id IN (${this.in(obsolete)})`, obsolete);
			this.run('UPDATE project_sync SET remote_id = NULL WHERE remote_id = ? AND project_id <> ?', [p.id, id]);
			upsertRow(id, p.id, p.updatedAt, null, p.revision, false, null);
		};
		const remove = (d: Deletion, requested: string | null = null) => {
			const row = this.projectRows().find((r) => r.remote_id === d.id || (requested != null && r.remote_id === requested));
			if (!row) return;
			if (Number(row.base_revision) > d.revision || (row.pending === 1 && !unchanged(row))) return;
			this.deleteProject(row.project_id);
			upsertRow(row.project_id, d.id, row.updated_at, d.deletedAt, d.revision, false, row.error);
		};
		for (const o of delta.outcomes.filter((x) => x.kind === 'project')) {
			const row = () => this.projectRows().find((r) => r.remote_id === o.id);
			if (o.project) take(o.project, o.id);
			else if (o.deleted) remove(o.deleted, o.id);
			else if (o.code === 'settled') {
				const r = row();
				if (r && unchanged(r) && r.deleted_at != null) this.run('UPDATE project_sync SET pending = 0 WHERE project_id = ?', [r.project_id]);
			} else if (o.code === 'invalid') {
				// refused as it is: not sent again until it changes
				const r = row();
				if (r && unchanged(r)) this.run('UPDATE project_sync SET pending = 0, error = ? WHERE project_id = ?', [o.reason ?? 'invalid', r.project_id]);
			} else if (o.code === 'foreign_id') {
				const r = row();
				if (r && unchanged(r)) {
					if (r.deleted_at != null) this.run('DELETE FROM project_sync WHERE project_id = ?', [r.project_id]);
					else this.run('UPDATE project_sync SET remote_id = NULL, base_revision = 0 WHERE project_id = ?', [r.project_id]);
				}
			} else if (o.code === 'invalid_space') {
				const sentProject = sentById.get(o.id);
				const parentRemote = this.spaceRows().find((r) => r.space_id === sentProject?.local?.space)?.remote_id;
				const r = row();
				const gone = remoteSpaces.deleted.find((d) => d.id === parentRemote);
				if (r && gone && unchanged(r)) {
					this.deleteProject(r.project_id);
					this.run('UPDATE project_sync SET deleted_at = ?, pending = 0 WHERE project_id = ?', [gone.deletedAt, r.project_id]);
				} else block(delta.nextSince);
			}
		}
		for (const p of delta.projects) take(p);
		for (const d of delta.deleted) remove(d);
	}

	/** Whether [delta] has a text for a note changed here too, from one it knows: applying it needs the core. */
	joinsTexts(delta: SyncDelta): boolean {
		const ids = [...delta.notes, ...delta.outcomes.flatMap((o) => (o.note ? [o.note] : []))].filter((n) => n.text != null).map((n) => n.id);
		return this.chunked('SELECT note_id FROM note_sync WHERE note_id IN (#) AND text_pending AND text_base IS NOT NULL', ids).length > 0;
	}

	/** Whether [delta] has something for a record changed here too, from a state known here: applying it needs the core. */
	joins(delta: SyncDelta, sentNotes: PendingNote[] = [], sentTasks: PendingTask[] = []): boolean {
		// an outcome of what is still as it went is taken as it is, but for a conflict
		const answered = new Set(
			delta.outcomes
				.filter((o) => o.code !== 'conflict')
				.filter((o) => {
					const note = o.kind === 'note' ? sentNotes.find((n) => n.id === o.id) : undefined;
					const task = o.kind === 'task' ? sentTasks.find((t) => t.id === o.id) : undefined;
					if (note) return this.value('SELECT 1 FROM note_sync WHERE note_id = ? AND updated_at = ? AND text_updated_at = ? AND deleted_at IS ?', [note.id, note.updatedAt, note.textUpdatedAt, note.deletedAt]) != null;
					return task != null && this.value('SELECT 1 FROM task_sync WHERE task_id = ? AND updated_at = ? AND deleted_at IS ?', [task.id, task.updatedAt, task.deletedAt]) != null;
				})
				.map((o) => o.id)
		);
		const changed = (kind: string, came: { id: string }[]) => [...new Set([...came.map((r) => r.id), ...delta.outcomes.filter((o) => o.kind === kind).map((o) => o.id)])].filter((id) => !answered.has(id));
		return (
			this.joinsTexts(delta) ||
			this.chunked('SELECT note_id FROM note_sync WHERE note_id IN (#) AND pending AND deleted_at IS NULL', changed('note', delta.notes)).length > 0 ||
			this.chunked('SELECT task_id FROM task_sync WHERE task_id IN (#) AND pending', changed('task', delta.tasks)).length > 0
		);
	}

	private applyNotes(
		delta: SyncDelta,
		sent: PendingNote[],
		spaceHere: (remote: string | null) => string | null,
		goneOnAccount: (remote: string | null) => boolean,
		block: (revision: number) => void
	) {
		const outcomes = delta.outcomes.filter((o) => o.kind === 'note');
		if (delta.notes.length === 0 && delta.deletedNotes.length === 0 && outcomes.length === 0) return;
		const ids = [...new Set([...delta.notes.map((n) => n.id), ...delta.deletedNotes.map((n) => n.id), ...outcomes.map((o) => o.id)])];
		const rows = new Map(this.chunked<NoteSyncRow>('SELECT * FROM note_sync WHERE note_id IN (#)', ids).map((r) => [r.note_id, r]));
		const sentById = new Map(sent.map((n) => [n.id, n]));
		const projectIds = new Map(
			this.projectRows()
				.filter((r) => r.remote_id != null && r.deleted_at == null)
				.map((r) => [r.remote_id!, r.project_id])
		);
		const here = new Map(this.chunkedArrays(`${NOTE_SELECT} WHERE n.id IN (#)`, ids).map(noteFromRow).map((n) => [n.id as string, n]));
		const taken = new Map<string, Note>();
		const written = new Map<string, NoteSyncRow>();
		const toTrash: string[] = [];
		const renew: string[] = [];
		const came: { space: string; body: string; blobs: NoteBlob[] }[] = [];
		const makerOf = this.makers();
		// who made each is known from any answer that has it, whatever becomes of the rest
		for (const r of [...delta.notes, ...outcomes.flatMap((o) => (o.note ? [o.note] : []))]) {
			const row = rows.get(r.id);
			if (row && makerOf(r, row) !== Number(row.by_another)) written.set(r.id, { ...row, by_another: makerOf(r, row) });
		}
		const unchanged = (row: NoteSyncRow | undefined) => {
			const s = row ? sentById.get(row.note_id) : undefined;
			return s != null && s.updatedAt === row!.updated_at && s.textUpdatedAt === row!.text_updated_at && s.deletedAt === row!.deleted_at;
		};

		const spaceRemote = this.spaceRemoteIds();
		const projectRemote = this.projectRemoteIds();
		/** The note here as the account would have it: a space or project not there yet by its own id, which is nobody else's. */
		const versionHere = (n: Note) =>
			noteVersion(noteHeaderOf(n), {
				space: spaceRemote.get(n.space) ?? n.space,
				project: n.projectId ? (projectRemote.get(n.projectId) ?? n.projectId) : '',
				note: '',
				parent: ''
			});

		const take = (r: RemoteNote, answer: SyncOutcome | null) => {
			const outcome = answer != null;
			const row = written.get(r.id) ?? rows.get(r.id);
			// applying is idempotent: what isn't past what is here is old
			if (!outcome && row && r.revision <= Number(row.base_revision) && (r.text == null || r.textRevision <= Number(row.text_base_revision))) return;
			const space = spaceHere(r.spaceId);
			if (space == null) {
				// its space comes later in the round, or is gone for this account
				if (r.revision <= delta.until && !goneOnAccount(r.spaceId)) block(r.revision);
				return;
			}
			const acknowledged = outcome && unchanged(row);
			// the account kept (or set aside) what went; in a conflict it is still here to join
			const settled = acknowledged && answer.code !== 'conflict';
			// deleted here, and the deletion not sent yet: it goes, and the account decides
			if (row?.deleted_at != null && row.pending === 1 && !acknowledged) return;
			const text = r.text;
			// a conflict with no text is the header's alone: the text that went is the account's now
			const textHere = row != null && row.text_pending === 1 && !(acknowledged && (settled || text == null));
			const old = taken.get(r.id) ?? here.get(r.id);
			// a note this browser hasn't got comes only with its text
			if (!old && !text) return;
			const header = readNoteData(r.data);
			const links: Links = { space: r.spaceId, project: r.projectId ?? '', note: '', parent: '' };
			// the header changed here and on the account since the same one: both in one. Sent, and changed again here before
			// the answer, it was changed from what went
			const went = outcome ? sentById.get(r.id) : undefined;
			const from =
				row == null || row.pending !== 1 || settled || !old
					? null
					: went?.data && answer?.code === 'settled'
						? noteVersion(readNoteData(went.data), { space: went.spaceId ?? '', project: went.projectId ?? '', note: '', parent: '' })
						: this.headerKnown(row)
							? noteVersion(readNoteData(parseRaw(row.raw)!), readLinks(row.base_links))
							: null;
			const mine = from && versionHere(old!);
			const joinedHeader = from && this.rules()!.note(from, mine!, noteVersion(header, links), micros(row!.updated_at) > micros(r.updatedAt));
			// from a header not known: it stays this browser's, and goes as one that hasn't seen the account's
			const headerHere = row != null && row.pending === 1 && !settled && joinedHeader == null;
			const headerWaits = headerHere || joinedHeader?.differs === true;
			const place = joinedHeader?.note;
			const words = text && wordsOf(text);
			// changed here and on the account since the same text: both in one, which goes on from the account's. Also
			// when the account set this browser's aside, the older of the two
			const both = old && words != null && row?.text_pending === 1 && row.text_base != null ? this.rules()!.words(row.text_base, wordsOf(old), words) : null;
			const joined = both !== words ? both : null;
			// the text stays this browser's when none came, or when it changed here from one not known any more: it goes
			// as written without having seen the account's, which keeps the one that loses among the note's versions
			const keepText = old != null && joined == null && (text == null || (textHere && both == null && wordsOf(old) !== words));
			const waits = joined != null || (keepText && textHere);
			const projectThere = r.projectId ? ((projectIds.get(r.projectId) ?? null) as ProjectId | null) : null;
			const note: Note = {
				id: r.id as NoteId,
				space: ((headerHere && old) || (place && place.space === mine!.space) ? old!.space : space) as SpaceId,
				title: joined != null ? joined.slice(0, joined.indexOf('\n')) : keepText ? old!.title : text!.title,
				body: joined != null ? joined.slice(joined.indexOf('\n') + 1) : keepText ? old!.body : text!.body,
				pinned: place ? place.pinned : headerHere && old ? old.pinned : header.pinned,
				tags: place ? place.tags : headerHere && old ? old.tags : header.tags,
				projectId: (headerHere && old) || (place && place.project === mine!.project) ? old!.projectId : projectThere,
				type: place ? noteTypeOf(place.type) : headerHere && old ? old.type : header.type,
				archived: place ? place.archived : headerHere && old ? old.archived : header.archived,
				createdAt: old?.createdAt ?? header.createdAt
			};
			taken.set(r.id, note);
			if (!keepText && text) came.push({ space, body: text.body, blobs: text.blobs });
			// with no text in its outcome, the one sent is the account's now
			const sentText = text == null && went?.withText ? went : null;
			written.set(r.id, {
				note_id: r.id,
				// a header that hasn't seen the account's new one: the later of the two stays
				base_revision: headerHere && !outcome ? Number(row!.base_revision) : Math.max(Number(row?.base_revision ?? 0), r.revision),
				text_base_revision: (text != null && !keepText) || sentText ? r.textRevision : Number(row?.text_base_revision ?? 0),
				text_base: !waits ? null : joined != null ? words : sentText ? wordsOf(sentText) : (row?.text_base ?? null),
				updated_at: headerWaits ? row!.updated_at : r.updatedAt,
				text_updated_at: waits ? row!.text_updated_at : (text?.updatedAt ?? row?.text_updated_at ?? r.updatedAt),
				deleted_at: null,
				pending: headerWaits ? 1 : 0,
				text_pending: waits ? 1 : 0,
				raw: JSON.stringify(r.data),
				error: null,
				base_links: headerHere ? null : linksText(links, false),
				by_another: makerOf(r, row)
			});
		};

		const remove = (d: Deletion, answer: SyncOutcome | null) => {
			const outcome = answer != null;
			const row = written.get(d.id) ?? rows.get(d.id);
			if (!outcome && row && d.revision <= Number(row.base_revision) && row.deleted_at != null) return;
			const acknowledged = outcome && unchanged(row);
			// changed here since: what this browser sends decides
			if (row && (row.pending === 1 || row.text_pending === 1) && !acknowledged && row.deleted_at == null) return;
			// deleted while this browser changed it, and it wasn't for the account to say which was later: a note changed
			// after goes back whole, from its deletion
			if (row && answer?.code === 'conflict' && row.deleted_at == null) {
				const last = Math.max(row.pending === 1 ? micros(row.updated_at) : 0, row.text_pending === 1 ? micros(row.text_updated_at) : 0);
				if (last > micros(d.deletedAt)) {
					written.set(d.id, { ...row, base_revision: d.revision, text_base_revision: 0, text_base: null, base_links: null, pending: 1, text_pending: 1 });
					return;
				}
			}
			if (here.has(d.id) || taken.has(d.id)) toTrash.push(d.id);
			taken.delete(d.id);
			written.set(d.id, {
				...(row ?? {
					note_id: d.id,
					base_revision: 0,
					text_base_revision: 0,
					updated_at: d.deletedAt,
					text_updated_at: d.deletedAt,
					raw: null,
					base_links: null,
					by_another: 0
				}),
				deleted_at: d.deletedAt,
				base_revision: d.revision,
				pending: 0,
				text_pending: 0,
				error: null,
				text_base: null
			} as NoteSyncRow);
		};

		for (const o of outcomes) {
			const row = rows.get(o.id);
			// pictures its text shows that its space on the account hasn't: to upload again
			if (o.missingBlobs.length > 0) {
				const space = spaceHere(o.note?.spaceId ?? null) ?? here.get(o.id)?.space ?? null;
				if (space) {
					for (const h of o.missingBlobs) this.run("DELETE FROM blob_sync WHERE space_id = ? AND hash = ? AND state = 'held'", [space, h]);
				}
			}
			if (o.note) take(o.note, o);
			else if (o.deleted) remove(o.deleted, o);
			else if (o.code === 'settled') {
				// a deletion of what the account doesn't have: nothing more to say
				if (row && row.deleted_at != null && unchanged(row)) written.set(o.id, { ...row, pending: 0 });
			} else if (o.code === 'text_required') {
				if (row && unchanged(row)) written.set(o.id, { ...row, pending: 1, text_pending: 1, text_base_revision: 0, text_base: null });
			} else if (o.code === 'id_taken') {
				if (row && unchanged(row)) renew.push(o.id);
			} else if (o.code === 'invalid' || o.code === 'invalid_space') {
				// refused as it is, or its space isn't this account's any more: kept here, not sent until it changes
				if (row && unchanged(row)) written.set(o.id, { ...row, pending: 0, text_pending: 0, error: o.reason ?? o.code });
			}
		}
		for (const n of delta.notes) take(n, null);
		for (const d of delta.deletedNotes) remove(d, null);

		this.writeNotes([...taken.values()]);
		this.trashNotes(toTrash);
		for (const id of renew) {
			written.delete(id);
			this.changeNoteId(id);
		}
		for (const w of written.values()) {
			this.run(
				`INSERT INTO note_sync (note_id, base_revision, text_base_revision, updated_at, text_updated_at, deleted_at, pending, text_pending, raw, error, text_base, base_links, by_another)
				 VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
				 ON CONFLICT(note_id) DO UPDATE SET base_revision = excluded.base_revision, text_base_revision = excluded.text_base_revision,
				 updated_at = excluded.updated_at, text_updated_at = excluded.text_updated_at, deleted_at = excluded.deleted_at, pending = excluded.pending,
				 text_pending = excluded.text_pending, raw = excluded.raw, error = excluded.error, text_base = excluded.text_base, base_links = excluded.base_links,
				 by_another = excluded.by_another`,
				[w.note_id, w.base_revision, w.text_base_revision, w.updated_at, w.text_updated_at, w.deleted_at, w.pending, w.text_pending, w.raw, w.error, w.text_base, w.base_links, w.by_another]
			);
		}
		for (const c of came) if (c.blobs.length > 0 || c.body.includes('img/')) this.picturesCame(c.space, c.body, c.blobs);
	}

	private applyTasks(
		delta: SyncDelta,
		sent: PendingTask[],
		spaceHere: (remote: string | null) => string | null,
		goneOnAccount: (remote: string | null) => boolean,
		block: (revision: number) => void
	) {
		const outcomes = delta.outcomes.filter((o) => o.kind === 'task');
		if (delta.tasks.length === 0 && delta.deletedTasks.length === 0 && outcomes.length === 0) return;
		const ids = [...new Set([...delta.tasks.map((t) => t.id), ...delta.deletedTasks.map((t) => t.id), ...outcomes.map((o) => o.id)])];
		const rows = new Map(this.chunked<TaskSyncRow>('SELECT * FROM task_sync WHERE task_id IN (#)', ids).map((r) => [r.task_id, r]));
		const sentById = new Map(sent.map((t) => [t.id, t]));
		const projectIds = new Map(
			this.projectRows()
				.filter((r) => r.remote_id != null && r.deleted_at == null)
				.map((r) => [r.remote_id!, r.project_id])
		);
		const who = new Map(
			this.spaceRows()
				.filter((r) => r.deleted_at == null)
				.map((r) => [r.space_id, new SpaceWho(r.membership_id, readMembers(r.members))])
		);
		const incoming: RemoteTask[] = [...delta.tasks, ...outcomes.flatMap((o) => (o.task ? [o.task] : []))];
		const parentIds = incoming.flatMap((t) => (t.parentId ? [t.parentId] : []));
		const here = new Map(
			this.chunkedArrays(`${TASK_SELECT} WHERE t.id IN (#)`, [...new Set([...ids, ...parentIds])])
				.map(taskFromRow)
				.map((t) => [t.id as string, t])
		);
		const noteIds = [...new Set([...incoming.flatMap((t) => (t.noteId ? [t.noteId] : [])), ...[...here.values()].flatMap((t) => (t.noteId ? [t.noteId as string] : []))])];
		const notesHere = new Set(this.chunked<{ id: string }>('SELECT id FROM notes WHERE id IN (#)', noteIds).map((r) => r.id));
		const notesOnAccount = new Set(
			this.chunked<{ note_id: string }>('SELECT note_id FROM note_sync WHERE note_id IN (#) AND base_revision > 0 AND deleted_at IS NULL', noteIds).map((r) => r.note_id)
		);
		const parentsOnAccount = new Set(
			this.chunked<{ task_id: string }>(
				'SELECT task_id FROM task_sync WHERE task_id IN (#) AND base_revision > 0 AND deleted_at IS NULL',
				[...here.values()].flatMap((t) => (t.parentId ? [t.parentId as string] : []))
			).map((r) => r.task_id)
		);
		const taken = new Map<string, Task>();
		const written = new Map<string, TaskSyncRow>();
		const found: StoredConflict[] = [];
		const authors = new Map<string, string>();
		const spaceRemote = this.spaceRemoteIds();
		const projectRemote = this.projectRemoteIds();
		const nobody = new SpaceWho(null, []);
		const makerOf = this.makers();
		// as for the notes
		for (const r of incoming) {
			const row = rows.get(r.id);
			if (row && makerOf(r, row) !== Number(row.by_another)) written.set(r.id, { ...row, by_another: makerOf(r, row) });
		}
		/** [data] as it was on the account, or went there, at [links]; its person as [seen] here. */
		const versionOf = (data: Json, links: Links, seen: string) => taskVersion({ ...readTaskData(data, {} as Task), who: seen }, links);
		/** The task here as the account would have it: what isn't there yet by its own id, which is nobody else's. */
		const versionHere = (t: Task) =>
			taskVersion(t, {
				space: spaceRemote.get(t.space) ?? t.space,
				project: t.projectId ? (projectRemote.get(t.projectId) ?? t.projectId) : '',
				note: t.noteId ?? '',
				parent: t.parentId ?? ''
			});
		const toTrash: string[] = [];
		const renew: string[] = [];
		const unchanged = (row: TaskSyncRow | undefined) => {
			const s = row ? sentById.get(row.task_id) : undefined;
			return s != null && s.updatedAt === row!.updated_at && s.deletedAt === row!.deleted_at;
		};

		const take = (r: RemoteTask, answer: SyncOutcome | null) => {
			const outcome = answer != null;
			const row = written.get(r.id) ?? rows.get(r.id);
			if (!outcome && row && r.revision <= Number(row.base_revision)) return;
			const space = spaceHere(r.spaceId);
			if (space == null) {
				if (r.revision <= delta.until && !goneOnAccount(r.spaceId)) block(r.revision);
				return;
			}
			const acknowledged = outcome && unchanged(row);
			// the account kept (or set aside) what went; in a conflict it is still here to join
			const waiting = row != null && row.pending === 1 && !(acknowledged && answer.code !== 'conflict') ? row : null;
			const members = who.get(space) ?? nobody;
			const whoHere = members.here(whoOf(r.data));
			const links: Links = { space: r.spaceId, project: r.projectId ?? '', note: r.noteId ?? '', parent: r.parentId ?? '' };
			const theirs = versionOf(r.data, links, whoHere);
			// what a change here was made from: what the account had; or, changed again here before the answer, what went
			const went = outcome && answer.code === 'settled' ? sentById.get(r.id) : undefined;
			const from = !waiting
				? null
				: went?.data
					? versionOf(went.data, { space: went.spaceId ?? '', project: went.projectId ?? '', note: went.noteId ?? '', parent: went.parentId ?? '' }, members.here(whoOf(went.data)))
					: this.taskKnown(waiting)
						? versionOf(parseRaw(waiting.raw)!, readLinks(waiting.base_links), waiting.who ?? members.here(whoOf(parseRaw(waiting.raw)!)))
						: null;
			// not known: what this browser sends decides, the later of the two
			if (waiting && !from) return;
			const other = members.other(r.updatedBy);
			if (other != null) authors.set(r.id, other);
			const parentId = r.parentId;
			const parent = parentId ? (taken.get(parentId) ?? here.get(parentId)) : undefined;
			const noteHere = r.noteId != null && notesHere.has(r.noteId);
			// what it points to comes in the next round, before it
			if (!outcome && r.revision > delta.until && ((parentId != null && !parent) || (r.noteId != null && !noteHere))) return;
			const now = {
				task_id: r.id,
				base_revision: Math.max(Number(row?.base_revision ?? 0), r.revision),
				raw: JSON.stringify(r.data),
				who: whoHere,
				error: null,
				base_links: linksText(links, true),
				by_another: makerOf(r, row)
			};
			if (waiting?.deleted_at != null) {
				// deleted here: it stays so when nobody changed it since, or when this same account did, before. What another
				// person changed comes back, and this one says
				const later = other == null && micros(waiting.deleted_at) > micros(r.updatedAt);
				if (later || !this.rules()!.changedSince(from!, theirs)) {
					written.set(r.id, { ...now, updated_at: waiting.updated_at, deleted_at: waiting.deleted_at, pending: 1 });
					return;
				}
				if (other != null) found.push({ task: r.id, kind: 'deleted', title: theirs.title, space, by: other, base: {}, mine: {}, theirs: {} });
			}
			const envelope: Task = {
				...(here.get(r.id) ?? ({} as Task)),
				id: r.id as TaskId,
				space: space as SpaceId,
				projectId: r.projectId ? ((projectIds.get(r.projectId) ?? null) as ProjectId | null) : null,
				noteId: noteHere ? (r.noteId as NoteId) : null,
				// two levels: a subtask has no subtasks
				parentId: parent && parent.parentId == null ? (parentId as TaskId) : null
			};
			let task: Task = { ...readTaskData(r.data, envelope), who: whoHere };
			// the account empties a link to what it hasn't got: one this browser has and the account doesn't yet stays
			const old = taken.get(r.id) ?? here.get(r.id);
			if (acknowledged && old) {
				if (task.noteId == null && old.noteId != null && !notesOnAccount.has(old.noteId) && notesHere.has(old.noteId)) task = { ...task, noteId: old.noteId };
				if (task.parentId == null && old.parentId != null && !parentsOnAccount.has(old.parentId)) task = { ...task, parentId: old.parentId };
			}
			let waits = false;
			if (waiting && waiting.deleted_at == null && old) {
				// changed here and there since the same task: both in one. Where two people changed the same thing the
				// account's stays, and this one says
				const mine = versionHere(old);
				const joined = this.rules()!.task(from!, mine, theirs, micros(waiting.updated_at) > micros(r.updatedAt), other != null);
				const v = joined.task;
				const base = taskOfVersion(from!, old);
				for (const kind of joined.asked) {
					found.push({
						task: r.id,
						kind,
						title: v.title,
						space: v.space === mine.space ? old.space : space,
						by: other ?? '',
						base: conflictPart(base, kind),
						mine: conflictPart(old, kind),
						theirs: conflictPart(task, kind)
					});
				}
				task = {
					...taskOfVersion(v, task),
					space: (v.space === mine.space ? old.space : space) as SpaceId,
					projectId: v.project === mine.project ? old.projectId : task.projectId,
					noteId: v.note === mine.note ? old.noteId : task.noteId,
					parentId: v.parent === mine.parent ? old.parentId : task.parentId
				};
				waits = joined.differs;
			}
			taken.set(r.id, task);
			written.set(r.id, { ...now, updated_at: waits ? waiting!.updated_at : r.updatedAt, deleted_at: null, pending: waits ? 1 : 0 });
		};

		const remove = (d: Deletion, answer: SyncOutcome | null) => {
			const outcome = answer != null;
			const row = written.get(d.id) ?? rows.get(d.id);
			if (!outcome && row && d.revision <= Number(row.base_revision) && row.deleted_at != null) return;
			const acknowledged = outcome && unchanged(row);
			const old = here.get(d.id);
			if (row && old && row.pending === 1 && row.deleted_at == null && !(acknowledged && answer.code !== 'conflict')) {
				// it can go back from its deletion
				const again = () => written.set(d.id, { ...row, base_revision: Math.max(Number(row.base_revision), d.revision) });
				// deleted from here, and back out of the trash before the answer
				if (outcome && sentById.get(d.id)?.deletedAt != null) return void again();
				// from a state not known: what this browser sends decides
				if (!this.taskKnown(row)) return;
				const space = spaceHere(d.spaceId);
				const asks = space != null && who.get(space)?.shared === true && !delta.spaces.deleted.some((s) => s.id === d.spaceId);
				// only this account is there: the later of the two stays. With others, this one says; meanwhile it is in the trash
				if (!asks && micros(row.updated_at) > micros(d.deletedAt)) return void again();
				if (asks) found.push({ task: d.id, kind: 'gone', title: old.title, space, by: '', base: {}, mine: {}, theirs: {} });
			}
			if (here.has(d.id) || taken.has(d.id)) toTrash.push(d.id);
			taken.delete(d.id);
			written.set(d.id, {
				...(row ?? { task_id: d.id, updated_at: d.deletedAt, raw: null, who: null, base_links: null, by_another: 0 }),
				deleted_at: d.deletedAt,
				base_revision: Math.max(Number(row?.base_revision ?? 0), d.revision),
				pending: 0,
				error: null
			} as TaskSyncRow);
		};

		for (const o of outcomes) {
			const row = rows.get(o.id);
			if (o.task) take(o.task, o);
			else if (o.deleted) remove(o.deleted, o);
			else if (o.code === 'settled') {
				if (row && row.deleted_at != null && unchanged(row)) written.set(o.id, { ...row, pending: 0 });
			} else if (o.code === 'id_taken') {
				if (row && unchanged(row)) renew.push(o.id);
			} else if (o.code === 'invalid' || o.code === 'invalid_space') {
				if (row && unchanged(row)) written.set(o.id, { ...row, pending: 0, error: o.reason ?? o.code });
			}
		}
		for (const t of delta.tasks) take(t, null);
		for (const d of delta.deletedTasks) remove(d, null);

		// the parents first, so that a subtask finds its own when it is written
		const all = [...taken.values()];
		this.writeTasks([...all.filter((t) => t.parentId == null), ...all.filter((t) => t.parentId != null)]);
		const entries = this.trashTasks(toTrash);
		this.rememberTaskConflicts(
			found.map((c) => (c.kind === 'gone' ? { ...c, trash: entries.get(c.task) } : c)),
			here,
			taken,
			authors
		);
		for (const id of renew) {
			written.delete(id);
			this.changeTaskId(id);
		}
		for (const w of written.values()) {
			this.run(
				`INSERT INTO task_sync (task_id, base_revision, updated_at, deleted_at, pending, raw, who, error, base_links, by_another) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
				 ON CONFLICT(task_id) DO UPDATE SET base_revision = excluded.base_revision, updated_at = excluded.updated_at, deleted_at = excluded.deleted_at,
				 pending = excluded.pending, raw = excluded.raw, who = excluded.who, error = excluded.error, base_links = excluded.base_links,
				 by_another = excluded.by_another`,
				[w.task_id, w.base_revision, w.updated_at, w.deleted_at, w.pending, w.raw, w.who, w.error, w.base_links, w.by_another]
			);
		}
	}
}

export type { Json };
