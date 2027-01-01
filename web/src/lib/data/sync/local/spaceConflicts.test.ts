import { beforeEach, describe, expect, it } from 'vitest';
import { first, StateFlow, type Flow } from '$lib/data/Flow';
import type { ProjectId, SpaceId, TaskId } from '$lib/data/ids';
import { insertTask } from '$lib/data/local/codecs';
import { LocalStore } from '$lib/data/local/LocalStore';
import { memoryDatabase } from '$lib/data/local/testing/memoryDatabase';
import { memoryDb, rows, run } from '$lib/data/local/testing/memoryDb';
import type { SpaceConflict } from '$lib/data/spaces/SpaceConflict';
import { SqliteSpaceRepository } from '$lib/data/spaces/local/SqliteSpaceRepository';
import { SyncedSpaceConflicts } from '$lib/data/spaces/local/SyncedSpaceConflicts';
import { emptyTask } from '$lib/data/tasks/Task';
import { dayClock } from '$lib/data/time/Clock';
import { dateOf } from '$lib/logic/time';
import { SpaceConflictViewModel } from '$lib/ui/spaces/SpaceConflictViewModel.svelte';
import type { SyncDelta } from '../SyncExchange';
import { SqliteSyncStore, type SharedSpace } from './SqliteSyncStore';
import { readSpaceConflicts } from './spaceConflicts';

/* Two spaces made apart with one name, as the phone settles them (SpaceConflictViewModelTest, SpaceSyncTest). */

const ACCOUNT = 'http://cloud|u1';
const UNI = '10000000-0000-4000-8000-000000000001' as SpaceId;
const OTHER = '10000000-0000-4000-8000-000000000002' as SpaceId;

type Db = Awaited<ReturnType<typeof memoryDb>>;
let db: Db;
let store: SqliteSyncStore;

const space = (id: string, name: string, at: string) => ({
	id, name, palette: 1, prompt: '', updatedAt: at, owned: true,
	sharing: { membershipId: `m-${id}`, owner: 'ada', members: [] }
});

function repository() {
	const local = new LocalStore(memoryDatabase(db), dayClock(dateOf(2027, 1, 4)));
	const spaces = new SqliteSpaceRepository(local);
	return { local, spaces, conflicts: new SyncedSpaceConflicts(local, spaces, async (renamed) => void store.transaction(() => store.spaceSettled(renamed))) };
}
const shared = (id: SpaceId, role: SharedSpace['role'], ...members: SharedSpace['members']): SharedSpace => ({ spaceId: id, remoteId: id, role, membershipId: 'm1', owner: 'ada', members, ownLook: false });
const sharing = (...members: SharedSpace['members']): Flow<SharedSpace[]> => ({
	subscribe: (f) => (f([shared(UNI, 'owner', ...members)]), () => {})
});
const kept = () => readSpaceConflicts(rows<{ value: string }>(db, "SELECT value FROM meta WHERE key = 'space_conflicts'")[0]?.value);

beforeEach(async () => {
	db = await memoryDb();
	store = new SqliteSyncStore(db);
	const delta: SyncDelta = {
		revision: 100, nextSince: 100, more: false, page: null, epoch: 'e1', until: 100,
		projects: [], deleted: [], notes: [], deletedNotes: [], tasks: [], deletedTasks: [], outcomes: [],
		spaces: { spaces: [space(UNI, 'Uni', '2020-01-01T10:00:00Z'), space(OTHER, 'Uni', '2020-01-02T10:00:00Z')], deleted: [], rejected: [] }
	};
	store.transaction(() => {
		store.forAccount(ACCOUNT);
		store.assignSpaces([]);
	});
	store.transaction(() => store.apply(ACCOUNT, store.readSpaces(), [], delta, false, [], []), true);
	run(db, [
		{ sql: "INSERT INTO projects (id, space_id, position, name, icon) VALUES ('thesis', ?, 0, 'Thesis', ''), ('thesis2', ?, 1, 'thesis', ''), ('exams', ?, 2, 'Exams', '')", bind: [UNI, OTHER, OTHER] },
		...insertTask({ ...emptyTask(OTHER), id: 't1' as TaskId, title: 'Chapter one', projectId: 'thesis2' as ProjectId }),
		...insertTask({ ...emptyTask(OTHER), id: 't2' as TaskId, title: 'Physics', projectId: 'exams' as ProjectId })
	]);
});

describe('two spaces with one name', () => {
	it('stay apart, the second with a number, and are asked about', async () => {
		const { conflicts } = repository();
		expect(await first(conflicts.observe())).toEqual([{ kept: UNI, keptName: 'Uni', renamed: OTHER, renamedName: 'Uni 2' }]);
	});

	it('merged: its tasks and projects go to the other, one with the same name joins it, and the sync sends a deletion', async () => {
		const { local, spaces, conflicts } = repository();
		const said: string[] = [];
		const vm = new SpaceConflictViewModel(conflicts, spaces, sharing(), (m) => said.push(m));
		await expect.poll(() => vm.current?.moves).toEqual([{ project: 'thesis', joins: 'Thesis' }, { project: 'Exams', joins: null }]);
		expect(vm.current).toMatchObject({ others: [], canMerge: true });
		await vm.answer(true);
		expect(said).toEqual(['Merged into “Uni”']);
		expect((await local.spaces.current()).map((s) => s.name)).toEqual(['Uni']);
		expect((await local.projects.current()).map((p) => [p.name, p.space])).toEqual([['Thesis', UNI], ['Exams', UNI]]);
		expect((await local.tasks.current()).map((t) => [t.title, t.space, t.projectId])).toEqual(expect.arrayContaining([['Chapter one', UNI, 'thesis'], ['Physics', UNI, 'exams']]));
		expect(kept()).toEqual([]);
		expect(rows(db, 'SELECT pending FROM space_sync WHERE space_id = ? AND deleted_at IS NOT NULL', [OTHER])).toEqual([{ pending: 1 }]);
		vm.dispose();
	});

	it.each([['kept', UNI], ['renamed', OTHER]])('the one %s is someone else’s: they can’t be merged, and it says so', async (_, theirs) => {
		run(db, [{ sql: "UPDATE space_sync SET role = 'member' WHERE space_id = ?", bind: [theirs] }]);
		const { local, spaces, conflicts } = repository();
		const who = new StateFlow([shared(theirs, 'member', { id: 'm0', name: 'Anna', role: 'owner' }, { id: 'm1', name: 'Me', role: 'member' })]);
		const vm = new SpaceConflictViewModel(conflicts, spaces, who, () => {});
		await expect.poll(() => vm.current).toMatchObject({ canMerge: false, moves: [], others: [] });
		const before = await local.tasks.current();
		// not even asked for directly, nor by deleting one with what is in it moved to the other
		expect(await spaces.delete(OTHER, UNI)).toBeNull();
		expect(await conflicts.merge(vm.current!.conflict)).toBe(false);
		expect((await local.spaces.current()).map((s) => s.name)).toEqual(['Uni', 'Uni 2']);
		expect(await local.tasks.current()).toEqual(before);
		expect(rows(db, 'SELECT 1 FROM trash')).toEqual([]);
		vm.dispose();
	});

	it('kept both: they stay as they are, and nothing more is asked', async () => {
		const { local, conflicts } = repository();
		const [c] = await first(conflicts.observe());
		await conflicts.keepBoth(c);
		expect(kept()).toEqual([]);
		expect((await local.spaces.current()).map((s) => s.name)).toEqual(['Uni', 'Uni 2']);
	});

	it('one renamed, or deleted, has decided', async () => {
		const { spaces, conflicts, local } = repository();
		const renamed = (await local.spaces.current()).find((s) => s.id === OTHER)!;
		await spaces.update({ ...renamed, name: 'Work' });
		expect(await first(conflicts.observe())).toEqual([]);
	});

	it('put off, it is asked again only when Pallino opens again', async () => {
		const { spaces, conflicts } = repository();
		// the one kept has somebody else in it: they would see what is moved
		const vm = new SpaceConflictViewModel(conflicts, spaces, sharing({ id: 'm1', name: 'Me', role: 'owner' }, { id: 'm2', name: 'Anna', role: 'member' }), () => {});
		await expect.poll(() => vm.current?.conflict.renamedName).toBe('Uni 2');
		expect(vm.current?.others).toEqual(['Anna']);
		vm.putOff();
		expect(vm.current).toBeNull();
		expect(kept()).toHaveLength(1);
		vm.dispose();
	});

	it('who is in the space kept is said as soon as it is known, the question asked already', async () => {
		const { spaces, conflicts } = repository();
		const who = new StateFlow<SharedSpace[]>([]);
		const vm = new SpaceConflictViewModel(conflicts, spaces, who, () => {});
		await expect.poll(() => vm.current?.conflict.renamedName).toBe('Uni 2');
		expect(vm.current?.others).toEqual([]);
		who.value = await first(sharing({ id: 'm1', name: 'Me', role: 'owner' }, { id: 'm2', name: 'Anna', role: 'member' }));
		await expect.poll(() => vm.current?.others).toEqual(['Anna']);
		vm.dispose();
	});

	it('an answer isn’t a “later”: the next question comes at once', async () => {
		const asked = new StateFlow<SpaceConflict[]>([{ kept: UNI, keptName: 'Uni', renamed: OTHER, renamedName: 'Uni 2' }]);
		const { spaces } = repository();
		const vm = new SpaceConflictViewModel({ observe: () => asked, keepBoth: async () => void (asked.value = []), merge: async () => true }, spaces, sharing(), () => {});
		await expect.poll(() => vm.current).not.toBeNull();
		await vm.answer(false);
		await expect.poll(() => vm.current).toBeNull();
		// the dialog closes, and says it did
		vm.putOff();
		asked.value = [{ kept: UNI, keptName: 'Uni', renamed: OTHER, renamedName: 'Uni 3' }];
		await expect.poll(() => vm.current?.conflict.renamedName).toBe('Uni 3');
		vm.dispose();
	});

	it('one kept by a version before the ids is found by its names; what can’t be read is nothing', async () => {
		run(db, [{ sql: `UPDATE meta SET value = '[{"kept":"Uni","renamed":"Uni 2"},{"kept":1}]' WHERE key = 'space_conflicts'` }]);
		const { conflicts } = repository();
		expect(await first(conflicts.observe())).toEqual([{ kept: UNI, keptName: 'Uni', renamed: OTHER, renamedName: 'Uni 2' }]);
		expect(readSpaceConflicts('nonsense')).toEqual([]);
	});
});
