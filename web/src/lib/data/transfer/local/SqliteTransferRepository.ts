import type { AttachmentRepository } from '$lib/data/attachments/AttachmentRepository';
import { taskCore } from '$lib/logic/core/sharedCore';
import { imageFiles } from '$lib/logic/notes/noteImages';
import { strFromU8, unzipSync } from 'fflate';
import { newSpaceId, type SpaceId } from '$lib/data/ids';
import type { LocalStore } from '$lib/data/local/LocalStore';
import { insertNote, insertTask } from '$lib/data/local/codecs';
import type { Statement } from '$lib/data/local/protocol';
import type { Note } from '$lib/data/notes/Note';
import type { NoteRepository } from '$lib/data/notes/NoteRepository';
import type { ProjectRepository } from '$lib/data/projects/ProjectRepository';
import { spaceStatements } from '$lib/data/spaces/local/SqliteSpaceRepository';
import { BackupError, readBackup, writeBackup } from '../Backup';
import { planImport } from '../ImportBackup';
import { zipNotes, type ReadPicture, type SavedFile } from '../NoteBundle';
import { isNoteFile, noteExport, noteFileName, parseNoteMarkdown, titleFromFileName, type NoteFormat } from '../NoteFiles';
import type { ImportSummary, PictureElsewhere, TransferRepository } from '../TransferRepository';
import { trashedJson } from '$lib/data/trash/Trash';
import { isoDate, isoDateTime } from '$lib/logic/time';
import { QUIET_OFF, QUIET_ON } from '$lib/data/local/syncMarks';
import { SYNC_META, SYNC_TABLES } from '$lib/data/sync/local/syncKeys';

/** Every table that holds the user's data, emptied by a restore or Erase (the schema stays). */
const DATA_TABLES = [
	'spaces',
	'people',
	'projects',
	'places',
	'notes',
	'note_bodies',
	'note_tags',
	'note_filter_tags',
	'note_attachments',
	'attachments',
	'tasks',
	'task_tags',
	'task_reminders',
	'trash',
	'web_note_edits'
];

/** The files of a zip, by name; what isn't one says so in words. */
function unzipped(bytes: Uint8Array, wanted?: (name: string, size: number) => boolean): Record<string, Uint8Array> {
	try {
		return unzipSync(bytes, wanted && { filter: (f) => wanted(f.name, f.originalSize) });
	} catch {
		throw new BackupError('This file can’t be read: it isn’t a zip, or it is damaged');
	}
}

/**
 * What a restore or Erase does to the sync with Pallino Cloud, as on the phone: it starts again (the account's comes
 * first, then what is only here goes, of unknown age), and the restored rows are nobody's change, so they leave no
 * marks (syncMarks.ts).
 */
const FORGET_SYNC: Statement[] = [
	{ sql: QUIET_ON },
	...SYNC_TABLES.map((t) => ({ sql: `DELETE FROM ${t}` })),
	{ sql: `DELETE FROM meta WHERE key IN (${SYNC_META.map(() => '?').join(', ')})`, bind: SYNC_META }
];

export class SqliteTransferRepository implements TransferRepository {
	constructor(
		private readonly store: LocalStore,
		private readonly notes: NoteRepository,
		private readonly projects: ProjectRepository,
		private readonly attachments: AttachmentRepository
	) {}

	async exportBackup(): Promise<string> {
		const s = this.store;
		const [spaces, projects, places, tasks, notes, settings, trash] = await Promise.all([
			s.spaces.current(),
			s.projects.current(),
			s.places.current(),
			s.tasks.current(),
			s.readNotes(),
			s.settings.current(),
			s.trash.current()
		]);
		return writeBackup({ spaces, projects, places, tasks, notes, settings, trash }, { today: s.clock.today() });
	}

	async backupFile(elsewhere?: PictureElsewhere): Promise<SavedFile> {
		const [json, notes, trash] = await Promise.all([this.exportBackup(), this.store.readNotes(), this.store.trash.current()]);
		const pictures = this.picturesOf([...notes, ...trash.flatMap((e) => e.notes)]);
		const name = `pallino-backup-${isoDate(this.store.clock.today())}`;
		if (pictures.size === 0) return { name: `${name}.json`, data: json, missing: 0 };
		const { bytes, missing } = await zipNotes(new Map([[taskCore().backups.entry, json]]), [...pictures.keys()], this.reader(pictures, elsewhere));
		return { name: `${name}.zip`, data: bytes, missing };
	}

	/** The pictures [notes] show, and the spaces of the notes that show each: on the account it can be in one of them only. */
	private picturesOf(notes: Note[]): Map<string, Set<SpaceId>> {
		const pictures = new Map<string, Set<SpaceId>>();
		for (const n of notes) for (const file of imageFiles(n.body)) pictures.set(file, (pictures.get(file) ?? new Set()).add(n.space));
		return pictures;
	}

	/** Reads one of [pictures] from here, or else from [elsewhere]. */
	private reader(pictures: Map<string, Set<SpaceId>>, elsewhere?: PictureElsewhere): ReadPicture {
		return async (file) => {
			const here = await this.attachments.bytes(file);
			if (here || !elsewhere) return here;
			for (const space of pictures.get(file) ?? []) {
				const there = await elsewhere(space, file);
				if (there) return there;
			}
			return null;
		};
	}

	/** The JSON of a backup's [file]; a zip's pictures are kept here, once it is known to be a backup. */
	private async unpacked(file: Uint8Array): Promise<string> {
		// "PK": a zip, whatever its name says
		if (file[0] !== 0x50 || file[1] !== 0x4b) return strFromU8(file);
		const { entry, pictureOf, maxPictureBytes } = taskCore().backups;
		const entries = unzipped(file, (name, size) => name === entry || (pictureOf(name) != null && size <= maxPictureBytes));
		if (!entries[entry]) throw new BackupError('This zip isn’t a backup: notes come in with Import notes');
		const json = strFromU8(entries[entry]);
		readBackup(json, this.store.clock.today());
		for (const [name, bytes] of Object.entries(entries)) {
			const picture = pictureOf(name);
			if (picture) await this.attachments.addFile(picture, bytes);
		}
		return json;
	}

	async importBackup(file: string | Uint8Array): Promise<ImportSummary> {
		const s = this.store;
		const text = typeof file === 'string' ? file : await this.unpacked(file);
		const b = readBackup(text, s.clock.today());
		const [spaces, projects, places, tasks, notes, trash, settings] = await Promise.all([
			s.spaces.current(),
			s.projects.current(),
			s.places.current(),
			s.tasks.current(),
			s.readNotes(),
			s.trash.current(),
			s.settings.current()
		]);
		const onAccount = spaces.length === 1 ? (await s.db.query('SELECT 1 FROM space_sync WHERE space_id = ? AND remote_id IS NOT NULL', [spaces[0].id])).rows.length > 0 : false;
		const plan = planImport(
			{ spaces, projects, places, tasks, notes, trash: trash.length, hasUser: (settings.user_first ?? '').trim() !== '', startOnAccount: onAccount },
			b
		);
		// what is added is a change here like any other: it goes to Pallino Cloud too, as on the phone
		const statements: Statement[] = [];
		if (plan.dropSpace) statements.push({ sql: 'DELETE FROM spaces WHERE id = ?', bind: [plan.dropSpace] }, { sql: 'DELETE FROM people WHERE space_id = ?', bind: [plan.dropSpace] });
		plan.spaces.forEach((sp, i) => statements.push(...spaceStatements(sp, i)));
		for (const p of plan.projects) {
			statements.push({
				sql: 'INSERT INTO projects (id, space_id, position, name, icon) VALUES (?, ?, (SELECT COALESCE(MAX(position), -1) + 1 FROM projects), ?, ?)',
				bind: [p.id, p.space, p.name, p.icon]
			});
		}
		for (const p of plan.places) statements.push({ sql: 'INSERT INTO places (id, position, name) VALUES (?, (SELECT COALESCE(MAX(position), -1) + 1 FROM places), ?)', bind: [p.id, p.name] });
		// above what is here, in the backup's order: the last first, each at the top
		for (const n of [...plan.notes].reverse()) statements.push(...insertNote(n));
		for (const t of [...plan.tasks].reverse()) statements.push(...insertTask(t));
		if (plan.settings) {
			statements.push({ sql: 'DELETE FROM settings' });
			for (const [k, v] of Object.entries(plan.settings)) statements.push({ sql: 'INSERT INTO settings (key, value) VALUES (?, ?)', bind: [k, v] });
		}
		await s.write(statements);
		return { tasks: plan.tasks.length, notes: plan.notes.length, spaces: plan.spaces.length };
	}

	async restoreBackup(text: string): Promise<ImportSummary> {
		const c = readBackup(text, this.store.clock.today());
		const spaces = c.spaces.length > 0 ? c.spaces : [{ id: newSpaceId(), name: 'Personal', palette: 1, prompt: '', people: [] }];
		const statements: Statement[] = [...FORGET_SYNC, ...DATA_TABLES.map((t) => ({ sql: `DELETE FROM ${t}` }))];
		// without settings (the demo), this computer's preferences stay
		if (c.settings) {
			statements.push({ sql: 'DELETE FROM settings' });
			for (const [k, v] of Object.entries(c.settings)) statements.push({ sql: 'INSERT INTO settings (key, value) VALUES (?, ?)', bind: [k, v] });
		}
		spaces.forEach((sp, i) => statements.push(...spaceStatements(sp, i)));
		c.projects.forEach((p, i) => statements.push({ sql: 'INSERT OR REPLACE INTO projects (id, space_id, position, name, icon) VALUES (?, ?, ?, ?, ?)', bind: [p.id, p.space, i, p.name, p.icon] }));
		c.places.forEach((p, i) => statements.push({ sql: 'INSERT OR REPLACE INTO places (id, position, name) VALUES (?, ?, ?)', bind: [p.id, i, p.name] }));
		c.tasks.forEach((t, i) => statements.push(...insertTask(t, i)));
		c.notes.forEach((n, i) => statements.push(...insertNote(n, i)));
		for (const e of c.trash) {
			statements.push({ sql: 'INSERT OR REPLACE INTO trash (id, at, label, data) VALUES (?, ?, ?, ?)', bind: [e.id, isoDateTime(e.at), e.label, JSON.stringify(trashedJson(e))] });
		}
		statements.push({ sql: QUIET_OFF });
		await this.store.write(statements);
		return { tasks: c.tasks.length, notes: c.notes.length, spaces: spaces.length };
	}

	async exportNotes(format: NoteFormat, elsewhere?: PictureElsewhere): Promise<{ bytes: Uint8Array; missing: number }> {
		const [notes, tasks, projects] = await Promise.all([this.store.readNotes(), this.store.tasks.current(), this.store.projects.current()]);
		const texts = new Map<string, string>();
		for (const n of notes) {
			let name = noteFileName(n, format);
			if (texts.has(name)) name = name.slice(0, -(format.length + 1)) + `-${n.id.slice(0, 8)}.${format}`;
			const project = projects.find((p) => p.id === n.projectId)?.name ?? null;
			texts.set(name, noteExport(n, tasks, project, format));
		}
		const pictures = this.picturesOf(notes);
		return zipNotes(texts, [...pictures.keys()], this.reader(pictures, elsewhere));
	}

	async importNotes(files: { name: string; bytes: Uint8Array }[], space: SpaceId): Promise<number> {
		const texts: { name: string; text: string }[] = [];
		for (const f of files) {
			if (/\.zip$/i.test(f.name)) {
				const { entry, pictureOf } = taskCore().backups;
				const entries = unzipped(f.bytes);
				if (entries[entry]) throw new BackupError('This zip is a backup: it comes in with Import a backup');
				for (const [name, bytes] of Object.entries(entries)) {
					if (name.endsWith('/')) continue;
					const picture = pictureOf(name);
					if (picture) await this.attachments.addFile(picture, bytes);
					else if (isNoteFile(name)) texts.push({ name, text: strFromU8(bytes) });
				}
			} else if (isNoteFile(f.name)) texts.push({ name: f.name, text: strFromU8(f.bytes) });
		}
		let count = 0;
		for (const { name, text } of texts) {
			const imported = parseNoteMarkdown(text, titleFromFileName(name));
			const project = imported.project ? await this.projects.ensure(space, imported.project, true) : null;
			await this.notes.add({
				space,
				title: imported.title,
				body: imported.body,
				pinned: false,
				tags: imported.tags,
				projectId: project?.id ?? null,
				type: imported.type,
				archived: false
			});
			count++;
		}
		return count;
	}

	async eraseAll(): Promise<void> {
		await this.store.write([
			...FORGET_SYNC,
			...DATA_TABLES.map((t) => ({ sql: `DELETE FROM ${t}` })),
			{ sql: 'DELETE FROM settings' },
			...spaceStatements({ id: newSpaceId(), name: 'Personal', palette: 1, prompt: '', people: [] }, 0),
			{ sql: QUIET_OFF }
		]);
	}
}
