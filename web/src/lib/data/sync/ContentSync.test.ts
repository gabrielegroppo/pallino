import { expect, it } from 'vitest';
import { memoryDb, rows, run } from '$lib/data/local/testing/memoryDb';
import { spaceStatements } from '$lib/data/spaces/local/SqliteSpaceRepository';
import type { SpaceId } from '$lib/data/ids';
import type { CloudResult } from '$lib/data/account/CloudAccount';
import { ContentSync, type SessionPort } from './ContentSync';
import { SqliteSyncStore } from './local/SqliteSyncStore';
import { PROTOCOL_1 } from './remote/SyncApi';
import { storePort } from './testing/TestClient';
import type { RemoteTask, SyncDelta, SyncRequest } from './SyncExchange';

const SPACE = '10000000-0000-4000-8000-000000000001';
const ME = 'aaaaaaaa-0000-4000-8000-000000000001';
const ANNA = 'aaaaaaaa-0000-4000-8000-000000000002';

/** The engine against an account written by hand: what was here before the server said who made it is asked once. */
it('who made what is asked once when the server starts saying it, without moving the cursor', async () => {
	const db = await memoryDb();
	run(db, spaceStatements({ id: SPACE as SpaceId, name: 'House', palette: 1, prompt: '', people: [] }, 0));
	const store = new SqliteSyncStore(db);
	let creators = false;
	let broken = false;
	const asked: SyncRequest[] = [];
	const task = (n: number, maker: string): RemoteTask => ({
		id: `30000000-0000-4000-8000-00000000000${n}`, spaceId: SPACE, projectId: null, noteId: null, parentId: null, updatedAt: '2026-11-16T10:00:00Z', revision: n, data: { title: `Task ${n}` },
		...(creators ? { createdBy: maker } : {})
	});
	// two tasks, one a page when everything is asked
	const answer = (r: SyncRequest): CloudResult<SyncDelta> => {
		asked.push(r);
		if (broken && r.since === 0) return { ok: false, error: { kind: 'unreachable' } } as never;
		const first = r.since === 0 && r.page == null;
		const all = [task(1, ME), task(2, ANNA)];
		return {
			ok: true,
			value: {
				revision: 2, until: 2, nextSince: first ? 0 : 2, more: first, page: first ? 'p2' : null, epoch: 'e1', projects: [], deleted: [], notes: [], deletedNotes: [],
				tasks: r.since >= 2 ? [] : first ? [all[0]] : [all[1]], deletedTasks: [], outcomes: [],
				spaces: {
					spaces: [{
						id: SPACE, name: 'House', palette: 1, prompt: '', updatedAt: '2026-11-16T10:00:00Z', owned: false,
						sharing: { membershipId: ME, owner: 'anna', members: [{ id: ANNA, name: 'Anna', role: 'owner' }, { id: ME, name: 'Ada', role: 'member' }] }
					}],
					deleted: [], rejected: []
				}
			} as SyncDelta
		};
	};
	const session = {
		account: { kind: 'signedIn', server: 'http://cloud', profile: { id: 'u1', email: 'a@example.com' } },
		authorized: (call: (server: string, token: string) => unknown) => call('http://cloud', 't')
	} as unknown as SessionPort;
	const api = { sync: async (_: string, __: string, r: SyncRequest) => answer(r), spaces: async () => ({ ok: true, value: [] }) as never };
	const engine = () => new ContentSync(session, api, storePort(store), async () => ({ ...PROTOCOL_1, protocol: 2, kinds: ['project', 'note', 'task'], creators }));
	const another = () => rows<{ by: number }>(db, 'SELECT by_another AS by FROM task_sync ORDER BY task_id').map((r) => r.by);
	const fromStart = () => asked.filter((r) => r.since === 0).length;
	const sync = async () => expect(await engine().sync()).toEqual({ kind: 'synced' });

	await sync();
	expect([another(), fromStart(), store.cursor()]).toEqual([[0, 0], 2, 2]);
	await sync();
	expect(fromStart()).toBe(2);
	creators = true;
	// it can't be read now: in step all the same, and asked again the next time
	broken = true;
	await sync();
	expect([another(), fromStart()]).toEqual([[0, 0], 3]);
	broken = false;
	await sync();
	expect([another(), fromStart(), store.cursor()]).toEqual([[0, 1], 5, 2]);
	await sync();
	expect(fromStart()).toBe(5);
});
