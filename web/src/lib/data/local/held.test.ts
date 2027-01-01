import { beforeEach, describe, expect, it } from 'vitest';
import { first } from '$lib/data/Flow';
import type { NoteId, SpaceId, TaskId } from '$lib/data/ids';
import { SqliteNoteRepository } from '$lib/data/notes/local/SqliteNoteRepository';
import { SqliteProjectRepository } from '$lib/data/projects/local/SqliteProjectRepository';
import { SqliteSpaceRepository, spaceStatements } from '$lib/data/spaces/local/SqliteSpaceRepository';
import { SqliteTaskRepository } from '$lib/data/tasks/local/SqliteTaskRepository';
import { emptyTask } from '$lib/data/tasks/Task';
import { dayClock } from '$lib/data/time/Clock';
import { LocalStore } from './LocalStore';
import { memoryDatabase } from './testing/memoryDatabase';
import { memoryDb, run } from './testing/memoryDb';

/** Somebody else's space, in which this account is a member, and its own: what can leave each (the app's CreatorsSyncTest). */
const HOUSE = 'house' as SpaceId;
const MINE = 'mine' as SpaceId;

describe('what somebody else made in a space of theirs stays there', () => {
	let sql: Awaited<ReturnType<typeof memoryDb>>;
	let store: LocalStore;
	let notes: SqliteNoteRepository;
	let tasks: SqliteTaskRepository;

	beforeEach(async () => {
		sql = await memoryDb();
		run(sql, [
			...spaceStatements({ id: HOUSE, name: 'House', palette: 1, prompt: '', people: [] }, 0),
			...spaceStatements({ id: MINE, name: 'Mine', palette: 2, prompt: '', people: [] }, 1),
			{ sql: "INSERT OR REPLACE INTO space_sync (space_id, remote_id, updated_at, pending, role) VALUES ('house', 'H', '', 0, 'member'), ('mine', 'M', '', 0, 'owner')" }
		]);
		store = new LocalStore(memoryDatabase(sql), dayClock(20_000));
		const projects = new SqliteProjectRepository(store);
		tasks = new SqliteTaskRepository(store, projects, new SqliteSpaceRepository(store));
		notes = new SqliteNoteRepository(store, projects);
		notes.tasks = tasks;
	});

	const byAnother = (kind: 'note' | 'task', id: string) =>
		run(sql, [
			{ sql: `INSERT INTO ${kind}_sync (${kind}_id, base_revision, ${kind === 'note' ? 'text_base_revision, text_updated_at, text_pending, ' : ''}updated_at, pending) VALUES (?, 1, ${kind === 'note' ? "1, '', 0, " : ''}'', 0) ON CONFLICT DO NOTHING`, bind: [id] },
			{ sql: `UPDATE ${kind}_sync SET by_another = 1 WHERE ${kind}_id = ?`, bind: [id] }
		]);
	const addNote = async (space: SpaceId, title: string) => (await notes.add({ space, title, body: title, type: 'note', pinned: false, tags: [], archived: false, projectId: null, createdAt: null } as never)).id;
	const addTask = async (space: SpaceId, title: string, more: { noteId?: NoteId; parentId?: TaskId } = {}) => (await tasks.add({ ...emptyTask(space), title, ...more })).id;
	const task = async (id: TaskId) => (await store.tasks.current()).find((t) => t.id === id)!;
	const at = async (id: TaskId) => {
		const t = await task(id);
		return [t.space, t.noteId, t.parentId];
	};

	it('a task keeps the rest of the change, and isn’t put under one of another space', async () => {
		const id = await addTask(HOUSE, 'Hers');
		expect(await first(tasks.observeCanMove(id))).toBe(true);
		byAnother('task', id);
		expect(await first(tasks.observeCanMove(id))).toBe(false);
		await tasks.update({ ...(await task(id)), title: 'Changed', space: MINE });
		expect(await task(id)).toMatchObject({ title: 'Changed', space: HOUSE });
		const parent = await addTask(MINE, 'Parent');
		expect(await tasks.setParent(id, parent)).toBe(false);
		expect(await tasks.setParent(id, await addTask(HOUSE, 'Here'))).toBe(true);
		// out of a space of one's own anything goes
		byAnother('task', parent);
		expect(await first(tasks.observeCanMove(parent))).toBe(true);
		await tasks.update({ ...(await task(parent)), space: HOUSE });
		expect((await task(parent)).space).toBe(HOUSE);
	});

	it('a task of one’s own goes, and leaves the subtasks that aren’t', async () => {
		const parent = await addTask(HOUSE, 'Mine');
		const own = await addTask(HOUSE, 'Mine too', { parentId: parent });
		const hers = await addTask(HOUSE, 'Hers', { parentId: parent });
		byAnother('task', hers);
		await tasks.update({ ...(await task(parent)), space: MINE });
		expect([await at(parent), await at(own), await at(hers)]).toEqual([[MINE, null, null], [MINE, null, parent], [HOUSE, null, null]]);
	});

	it('so does a note, with the tasks that can go', async () => {
		const note = await addNote(HOUSE, 'Ours');
		const own = await addTask(HOUSE, 'Mine', { noteId: note });
		const hers = await addTask(HOUSE, 'Hers', { noteId: note });
		const under = await addTask(HOUSE, 'Hers, under mine', { parentId: own });
		[hers, under].forEach((t) => byAnother('task', t));
		const before = await store.tasks.current();
		const changed = (await notes.moveToSpace(note, MINE))!;
		expect(new Set(changed.map((t) => t.id))).toEqual(new Set([own, hers, under]));
		expect([await at(own), await at(hers), await at(under)]).toEqual([[MINE, note, null], [HOUSE, null, null], [HOUSE, null, null]]);
		await tasks.restore(changed);
		expect(await store.tasks.current()).toEqual(before);
	});

	it('a note that isn’t doesn’t move, nor do its tasks', async () => {
		const note = await addNote(HOUSE, 'Hers');
		const own = await addTask(HOUSE, 'Mine', { noteId: note });
		expect(await first(notes.observeCanMove(note))).toBe(true);
		byAnother('note', note);
		expect(await first(notes.observeCanMove(note))).toBe(false);
		expect(await notes.moveToSpace(note, MINE)).toBeNull();
		expect((await first(notes.observeNote(note)))!.space).toBe(HOUSE);
		expect(await at(own)).toEqual([HOUSE, note, null]);
	});
});
