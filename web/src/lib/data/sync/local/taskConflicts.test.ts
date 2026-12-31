import { beforeEach, describe, expect, it } from 'vitest';
import { first } from '$lib/data/Flow';
import type { SpaceId, TaskId } from '$lib/data/ids';
import { TASK_SELECT, deleteTask, insertTask, taskFromRow, updateTask } from '$lib/data/local/codecs';
import { LocalStore } from '$lib/data/local/LocalStore';
import { memoryDatabase } from '$lib/data/local/testing/memoryDatabase';
import { memoryDb, rows, run } from '$lib/data/local/testing/memoryDb';
import { SqliteProjectRepository } from '$lib/data/projects/local/SqliteProjectRepository';
import { SqliteSpaceRepository, spaceStatements } from '$lib/data/spaces/local/SqliteSpaceRepository';
import { SqliteTaskRepository } from '$lib/data/tasks/local/SqliteTaskRepository';
import { SyncedTaskConflicts } from '$lib/data/tasks/local/SyncedTaskConflicts';
import { ME, NO_HABIT, type Task } from '$lib/data/tasks/Task';
import { dayClock } from '$lib/data/time/Clock';
import { SqliteTrashRepository } from '$lib/data/trash/local/SqliteTrashRepository';
import { parseIsoDate } from '$lib/logic/time';
import type { PendingTask, RemoteTask, SyncDelta, SyncOutcome } from '../SyncExchange';
import { SqliteSyncStore } from './SqliteSyncStore';

/*
 * What becomes of a task changed here and on the account (the app's TaskConflictTest): joined field by field, asked
 * when two people changed the same one. The account's answers are written by hand; two real browsers do it against a
 * server in ../cloud.test.ts.
 */

const ACCOUNT = 'http://cloud|u1';
const SPACE = '10000000-0000-4000-8000-000000000001' as SpaceId;
const HOME = '10000000-0000-4000-8000-000000000002' as SpaceId;
const MINE = 'aaaaaaaa-0000-4000-8000-000000000001';
const ANNA = 'aaaaaaaa-0000-4000-8000-000000000002';
const T1 = '30000000-0000-4000-8000-000000000001' as TaskId;
/** Before and after what is changed here, which is now. */
const EARLIER = '2020-01-01T10:00:00Z';
const LATER = '2099-01-01T10:00:00Z';

type Db = Awaited<ReturnType<typeof memoryDb>>;
let db: Db;
let store: SqliteSyncStore;
let revision = 0;

const REPORT = { title: 'Report', deadline: '2027-01-10', prio: 3, tags: ['work'] };

const delta = (more: Partial<SyncDelta> = {}): SyncDelta => ({
	revision: 100, nextSince: 100, more: false, page: null, epoch: 'e1', until: 100,
	projects: [], deleted: [], notes: [], deletedNotes: [], tasks: [], deletedTasks: [], outcomes: [],
	spaces: {
		spaces: [
			{
				id: SPACE, name: 'Casa', palette: 1, prompt: '', updatedAt: EARLIER, owned: true,
				sharing: { membershipId: MINE, owner: 'ada', members: [{ id: MINE, name: 'Ada', role: 'owner' }, { id: ANNA, name: 'Anna', role: 'member' }] }
			},
			{ id: HOME, name: 'Alone', palette: 2, prompt: '', updatedAt: EARLIER, owned: true, sharing: { membershipId: MINE, owner: 'ada', members: [{ id: MINE, name: 'Ada', role: 'owner' }] } }
		],
		deleted: [], rejected: []
	},
	...more
});
const remote = (data: object, more: Partial<RemoteTask> = {}): RemoteTask => ({
	id: T1, spaceId: SPACE, projectId: null, noteId: null, parentId: null, updatedAt: EARLIER, revision: ++revision, updatedBy: ANNA, data: { schema: 1, ...REPORT, ...data }, ...more
});
const apply = (more: Partial<SyncDelta>, sent: PendingTask[] = []) =>
	store.transaction(() => store.apply(ACCOUNT, store.readSpaces(), [], delta(more), false, [], sent), true).value;
const pending = () => store.transaction(() => store.prepareTasks()).value;
const here = (): Task | undefined =>
	(db.exec({ sql: TASK_SELECT, rowMode: 'array', returnValue: 'resultRows' }) as never[]).map(taskFromRow).find((t) => t.id === T1);
const change = (more: Partial<Task>) => run(db, updateTask({ ...here()!, ...more }));
const mark = () => rows<Record<string, unknown>>(db, 'SELECT * FROM task_sync WHERE task_id = ?', [T1])[0];
const day = (text: string) => parseIsoDate(text)!;
const gone = (more: object = {}) => ({ id: T1, spaceId: SPACE as string, deletedAt: LATER, revision: ++revision, ...more });

/** What the person sees and answers, over the same database. */
function repository() {
	const local = new LocalStore(memoryDatabase(db), dayClock(day('2027-01-04')));
	const trash = new SqliteTrashRepository(local);
	const tasks = new SqliteTaskRepository(local, new SqliteProjectRepository(local), new SqliteSpaceRepository(local));
	const conflicts = new SyncedTaskConflicts(local, tasks, trash, async (id, kind) => void store.transaction(() => store.settled(id, kind)));
	return { conflicts, tasks, all: () => first(conflicts.observe()) };
}

beforeEach(async () => {
	db = await memoryDb();
	revision = 0;
	store = new SqliteSyncStore(db);
	run(db, [...spaceStatements({ id: SPACE, name: 'Casa', palette: 1, prompt: '', people: [] }, 0), ...spaceStatements({ id: HOME, name: 'Alone', palette: 2, prompt: '', people: [] }, 1)]);
	store.transaction(() => {
		store.forAccount(ACCOUNT);
		store.assignSpaces([]);
	});
	apply({ tasks: [remote({})] });
});

describe('a task changed here and on the account', () => {
	it('different fields: both changes, and only what is of here goes', async () => {
		change({ prio: 1, desc: 'mine' });
		apply({ tasks: [remote({ title: 'Final report', tags: ['work', 'urgent'] })] });
		expect(here()).toMatchObject({ title: 'Final report', prio: 1, desc: 'mine', tags: ['work', 'urgent'] });
		expect(await repository().all()).toEqual([]);
		expect(pending()).toMatchObject([{ id: T1, baseRevision: 2, known: true, data: { title: 'Final report', prio: 1 } }]);
	});

	it('the same value from both: nothing to ask, nothing to send', async () => {
		change({ deadline: day('2027-01-12') });
		apply({ tasks: [remote({ deadline: '2027-01-12' })] });
		expect(await repository().all()).toEqual([]);
		expect(mark()).toMatchObject({ pending: 0, base_revision: 2 });
	});

	it('a field of little weight: the latest, without asking', async () => {
		change({ prio: 1 });
		apply({ tasks: [remote({ prio: 2 })] });
		expect(here()!.prio).toBe(1);
		change({ prio: 2 });
		apply({ tasks: [remote({ prio: 3 }, { updatedAt: LATER })] });
		expect(here()!.prio).toBe(3);
		expect(await repository().all()).toEqual([]);
	});

	it('the deadline from two people: Anna’s stays, mine is kept aside, the rest goes', async () => {
		change({ deadline: day('2027-01-12'), prio: 1 });
		apply({ tasks: [remote({ deadline: '2027-01-08' })] });
		expect(here()).toMatchObject({ deadline: day('2027-01-08'), prio: 1 });
		const { conflicts, all } = repository();
		const [c] = await all();
		expect(c).toMatchObject({
			task: T1, kind: 'deadline', title: 'Report', by: 'Anna',
			base: { deadline: day('2027-01-10') }, mine: { deadline: day('2027-01-12') }, theirs: { deadline: day('2027-01-08') }
		});
		// mine: a change like any other, from what the account has now
		await conflicts.settle(c, true);
		expect(here()!.deadline).toBe(day('2027-01-12'));
		expect(pending()).toMatchObject([{ baseRevision: 2, known: true, data: { deadline: '2027-01-12', prio: 1 } }]);
		expect(rows(db, "SELECT * FROM meta WHERE `key` = 'task_conflicts'")).toEqual([]);
	});

	it('Anna’s chosen: nothing more to send; the title, the day, the repeat and the person are asked too', async () => {
		change({ title: 'Mine', day: day('2027-01-05'), time: '9:00 AM', who: ME, recurrence: { unit: 'Week', interval: 1, fromCompletion: false, anchorDay: null } });
		apply({ tasks: [remote({ title: 'Hers', due: '2027-01-06', who: ANNA, recurrence: { unit: 'Day', interval: 2 } })] });
		const { conflicts, all } = repository();
		const asked = await all();
		expect(asked.map((c) => c.kind).sort()).toEqual(['due', 'recurrence', 'title', 'who']);
		expect(asked.find((c) => c.kind === 'who')).toMatchObject({ mine: { who: ME }, theirs: { who: 'Anna' } });
		for (const c of asked) await conflicts.settle(c, false);
		expect(here()).toMatchObject({ title: 'Hers', day: day('2027-01-06'), time: '', who: 'Anna', recurrence: { unit: 'Day', interval: 2 } });
		expect(await repository().all()).toEqual([]);
		expect(pending()).toEqual([]);
	});

	it('from another device of this account: the latest, without asking', async () => {
		change({ title: 'Here' });
		apply({ tasks: [remote({ title: 'There' }, { updatedBy: MINE })] });
		expect(here()!.title).toBe('Here');
		change({ title: 'Here again' });
		apply({ tasks: [remote({ title: 'There, later' }, { updatedBy: MINE, updatedAt: LATER })] });
		expect(here()!.title).toBe('There, later');
		expect(await repository().all()).toEqual([]);
	});

	it('the account held what went: joined to what it has, and it goes again', async () => {
		change({ title: 'Mine', prio: 1 });
		const sent = pending();
		const outcome: SyncOutcome = { kind: 'task', id: T1, code: 'conflict', task: remote({ title: 'Hers' }) } as unknown as SyncOutcome;
		apply({ outcomes: [outcome] }, sent);
		expect(here()).toMatchObject({ title: 'Hers', prio: 1 });
		expect(await repository().all()).toMatchObject([{ kind: 'title', mine: { title: 'Mine' }, theirs: { title: 'Hers' } }]);
		expect(mark()).toMatchObject({ pending: 1, base_revision: 2 });
		// accepted: what the account answers stays as it is
		const again = pending();
		apply({ outcomes: [{ ...outcome, code: 'settled', task: remote({ title: 'Hers', prio: 1 }, { updatedBy: MINE }) }] }, again);
		expect(mark()).toMatchObject({ pending: 0, base_revision: 3 });
		expect(await repository().all()).toHaveLength(1);
	});

	it('changed again before the answer: only the second change is still to go, and nobody is asked', async () => {
		change({ title: 'First' });
		const sent = pending();
		run(db, [{ sql: "UPDATE task_sync SET updated_at = '2020-01-02T00:00:00Z'" }]);
		sent[0] = { ...sent[0], updatedAt: '2020-01-02T00:00:00Z' };
		change({ title: 'Second' });
		apply({ outcomes: [{ kind: 'task', id: T1, code: 'settled', task: remote({ title: 'First' }, { updatedBy: MINE }) } as unknown as SyncOutcome] }, sent);
		expect(here()!.title).toBe('Second');
		expect(mark()).toMatchObject({ pending: 1, base_revision: 2 });
		expect(await repository().all()).toEqual([]);
	});

	it('a conflict follows what Anna writes next, and ends when the value is written here or becomes mine', async () => {
		change({ title: 'Mine' });
		apply({ tasks: [remote({ title: 'Hers' })] });
		apply({ tasks: [remote({ title: 'Hers, better' })] });
		expect(await repository().all()).toMatchObject([{ kind: 'title', mine: { title: 'Mine' }, theirs: { title: 'Hers, better' } }]);
		change({ title: 'Something else' });
		expect(await repository().all()).toEqual([]);
		apply({ tasks: [remote({ title: 'Hers, better', prio: 1 })] });
		expect(here()!.title).toBe('Something else');
		expect(rows(db, "SELECT * FROM meta WHERE `key` = 'task_conflicts'")).toEqual([]);
	});

	it('Anna puts what I had put: settled', async () => {
		change({ title: 'Mine' });
		apply({ tasks: [remote({ title: 'Hers' })] });
		apply({ tasks: [remote({ title: 'Mine' })] });
		expect(rows(db, "SELECT * FROM meta WHERE `key` = 'task_conflicts'")).toEqual([]);
	});

	it('from a state not known, nothing is joined: what is here goes, and the later of the two stays', () => {
		change({ title: 'Mine' });
		run(db, [{ sql: 'UPDATE task_sync SET raw = NULL' }]);
		expect(pending()).toMatchObject([{ known: false }]);
		apply({ tasks: [remote({ title: 'Hers' })] });
		expect(here()!.title).toBe('Mine');
		expect(mark()).toMatchObject({ pending: 1, base_revision: 1 });
	});

	it('without the rules nothing is applied, and the cursor stays', () => {
		store = new SqliteSyncStore(db, undefined, undefined, () => null);
		expect(apply({ tasks: [remote({}, { id: '30000000-0000-4000-8000-000000000009' })] })).toBe(true);
		change({ prio: 1 });
		const before = rows(db, 'SELECT * FROM meta ORDER BY `key`');
		expect(apply({ tasks: [remote({ title: 'Hers' })] })).toBe(false);
		expect(rows(db, 'SELECT * FROM meta ORDER BY `key`')).toEqual(before);
		expect(here()!.title).toBe('Report');
	});
});

describe('deleted by one, changed by the other', () => {
	it('changed by Anna, deleted here: it comes back, and this one says', async () => {
		run(db, deleteTask(T1));
		apply({ tasks: [remote({ title: 'Hers' })] });
		expect(here()!.title).toBe('Hers');
		const { conflicts, all } = repository();
		const [c] = await all();
		expect(c).toMatchObject({ kind: 'deleted', title: 'Hers', by: 'Anna' });
		await conflicts.settle(c, true);
		expect(here()).toBeUndefined();
		expect(await all()).toEqual([]);
		expect(pending()).toMatchObject([{ id: T1, baseRevision: 2, known: true }]);
		expect(pending()[0].deletedAt).not.toBeNull();
	});

	it('nothing of it changed: the deletion stands', async () => {
		run(db, deleteTask(T1));
		apply({ tasks: [remote({})] });
		expect(here()).toBeUndefined();
		expect(mark()).toMatchObject({ pending: 1, base_revision: 2 });
		expect(await repository().all()).toEqual([]);
	});

	it('changed on another device of this account: the later of the two', async () => {
		run(db, deleteTask(T1));
		apply({ tasks: [remote({ title: 'There' }, { updatedBy: MINE })] });
		expect(here()).toBeUndefined();
		apply({ tasks: [remote({ title: 'There, later' }, { updatedBy: MINE, updatedAt: LATER })] });
		expect(here()!.title).toBe('There, later');
		expect(await repository().all()).toEqual([]);
	});

	it('deleted by someone, changed here: in the trash with the change, and back with it when chosen', async () => {
		change({ title: 'Mine' });
		apply({ deletedTasks: [gone()] });
		expect(here()).toBeUndefined();
		const { conflicts, all } = repository();
		const [c] = await all();
		expect(c).toMatchObject({ kind: 'gone', title: 'Mine' });
		await conflicts.settle(c, true);
		expect(here()!.title).toBe('Mine');
		expect(await all()).toEqual([]);
		expect(pending()).toMatchObject([{ id: T1, deletedAt: null, baseRevision: 2, known: true }]);
	});

	it('left deleted: it stays in the trash, and nothing goes', async () => {
		change({ title: 'Mine' });
		apply({ deletedTasks: [gone()] });
		const { conflicts, all } = repository();
		await conflicts.settle((await all())[0], false);
		expect(here()).toBeUndefined();
		expect(pending()).toEqual([]);
		expect(rows(db, 'SELECT * FROM trash')).toHaveLength(1);
	});

	it('where only this account is, the later of the two, without asking', async () => {
		run(db, insertTask({ ...here()!, id: '30000000-0000-4000-8000-000000000007' as TaskId, space: HOME, habit: NO_HABIT }));
		const own = (more: object) => remote(more, { id: '30000000-0000-4000-8000-000000000008', spaceId: HOME, updatedBy: MINE });
		apply({ tasks: [own({ title: 'Alone' })] });
		run(db, [{ sql: "UPDATE tasks SET title = 'Changed' WHERE title = 'Alone'" }]);
		apply({ deletedTasks: [gone({ id: '30000000-0000-4000-8000-000000000008', spaceId: HOME, deletedAt: EARLIER })] });
		expect(rows(db, "SELECT title FROM tasks WHERE title = 'Changed'")).toHaveLength(1);
		apply({ deletedTasks: [gone({ id: '30000000-0000-4000-8000-000000000008', spaceId: HOME, deletedAt: LATER })] });
		expect(rows(db, "SELECT title FROM tasks WHERE title = 'Changed'")).toHaveLength(0);
		expect(await repository().all()).toEqual([]);
	});
});
