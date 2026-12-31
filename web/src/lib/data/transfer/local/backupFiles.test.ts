import { strFromU8, strToU8, unzipSync, zipSync } from 'fflate';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type { AttachmentRepository } from '$lib/data/attachments/AttachmentRepository';
import type { NoteId, SpaceId } from '$lib/data/ids';
import { insertNote } from '$lib/data/local/codecs';
import { LocalStore } from '$lib/data/local/LocalStore';
import { memoryDatabase } from '$lib/data/local/testing/memoryDatabase';
import { memoryDb, run } from '$lib/data/local/testing/memoryDb';
import { SqliteNoteRepository } from '$lib/data/notes/local/SqliteNoteRepository';
import { SqliteProjectRepository } from '$lib/data/projects/local/SqliteProjectRepository';
import { SqliteSettingsRepository } from '$lib/data/settings/local/SqliteSettingsRepository';
import { SqliteSpaceRepository, spaceStatements } from '$lib/data/spaces/local/SqliteSpaceRepository';
import { SqliteTaskRepository } from '$lib/data/tasks/local/SqliteTaskRepository';
import { emptyTask } from '$lib/data/tasks/Task';
import { dayClock } from '$lib/data/time/Clock';
import { dateOf } from '$lib/logic/time';
import { BrowserAutoBackups } from './BrowserAutoBackups';
import { SqliteTransferRepository } from './SqliteTransferRepository';

const HOME = 'home' as SpaceId;
const WORK = 'work' as SpaceId;
const picture = (c: string) => `${c.repeat(64)}.webp`;

/** The pictures of a browser, without their hashes: what counts is which ones come and go. */
function pictures(...here: string[]) {
	const kept = new Map(here.map((f) => [f, strToU8(f[0])]));
	const repository = {
		bytes: async (file: string) => kept.get(file) ?? null,
		addFile: async (file: string, bytes: Uint8Array) => (kept.set(file, new Uint8Array(bytes)), true)
	};
	return { kept, repository: repository as unknown as AttachmentRepository };
}

async function browser(day = dateOf(2026, 11, 4), ...here: string[]) {
	const sql = await memoryDb();
	run(sql, [
		...spaceStatements({ id: HOME, name: 'Personal', palette: 1, prompt: '', people: [] }, 0),
		...spaceStatements({ id: WORK, name: 'Work', palette: 2, prompt: '', people: [] }, 1)
	]);
	const { kept, repository } = pictures(...here);
	const at = (today: number) => {
		const store = new LocalStore(memoryDatabase(sql), dayClock(today));
		const projects = new SqliteProjectRepository(store);
		const notes = new SqliteNoteRepository(store, projects);
		const transfer = new SqliteTransferRepository(store, notes, projects, repository);
		const tasks = new SqliteTaskRepository(store, projects, new SqliteSpaceRepository(store));
		return { store, notes, tasks, transfer, settings: new SqliteSettingsRepository(store), backups: new BrowserAutoBackups(store, transfer) };
	};
	const note = (id: string, body: string, space = HOME) =>
		run(sql, insertNote({ id: id as NoteId, title: id, space, body, type: 'note', pinned: false, tags: [], archived: false, projectId: null, createdAt: null }, 0));
	return { sql, kept, note, at, ...at(day) };
}

describe('a backup saved as a file', () => {
	it('is its JSON alone when no note shows a picture, as every backup was', async ({ onTestFinished }) => {
		const b = await browser();
		onTestFinished(() => b.sql.close());
		b.note('Shopping', 'Milk');
		const file = await b.transfer.backupFile();
		expect(file).toMatchObject({ name: 'pallino-backup-2026-11-04.json', missing: 0 });
		expect(JSON.parse(file.data as string)).toMatchObject({ format: 'pallino-backup', version: 8, notes: [{ title: 'Shopping' }] });
	});

	it('is a zip of it and of the pictures, those of the trash and of the account too', async ({ onTestFinished }) => {
		const b = await browser(undefined, picture('a'), picture('b'));
		onTestFinished(() => b.sql.close());
		b.note('Trip', `![The bridge](img/${picture('a')})`);
		b.note('Office', `![](img/${picture('c')})\n![](img/${picture('d')})`, WORK);
		b.note('Gone', `![](img/${picture('b')})`);
		await b.notes.delete('Gone' as NoteId);
		const asked: string[] = [];
		const file = await b.transfer.backupFile(async (space, f) => (asked.push(`${space} ${f[0]}`), f === picture('c') ? strToU8('from the account') : null));
		expect(file).toMatchObject({ name: 'pallino-backup-2026-11-04.zip', missing: 1 });
		expect(asked.sort()).toEqual(['work c', 'work d']);
		const entries = unzipSync(file.data as Uint8Array);
		expect(Object.keys(entries).sort()).toEqual(['backup.json', `img/${picture('a')}`, `img/${picture('b')}`, `img/${picture('c')}`]);
		expect(JSON.parse(strFromU8(entries['backup.json'])).notes).toHaveLength(2);

		// and on another browser it is all there again
		const other = await browser();
		onTestFinished(() => other.sql.close());
		expect(await other.transfer.importBackup(file.data as Uint8Array)).toMatchObject({ notes: 2 });
		expect([...other.kept.keys()].sort()).toEqual([picture('a'), picture('b'), picture('c')]);
		expect(strFromU8(other.kept.get(picture('c'))!)).toBe('from the account');
		expect((await other.store.readNotes()).map((n) => n.title).sort()).toEqual(['Office', 'Trip']);
	});

	it('is read whatever its name: a JSON, or a zip the phone wrote; nothing comes from what isn’t one', async ({ onTestFinished }) => {
		const b = await browser();
		onTestFinished(() => b.sql.close());
		b.note('Shopping', 'Milk');
		const json = await b.transfer.exportBackup();
		const other = await browser();
		onTestFinished(() => other.sql.close());
		expect(await other.transfer.importBackup(strToU8(json))).toMatchObject({ notes: 1 });

		const none = async (bytes: Uint8Array, says: RegExp) => {
			await expect(other.transfer.importBackup(bytes)).rejects.toThrow(says);
			expect(other.kept.size).toBe(0);
			expect(await other.store.readNotes()).toHaveLength(1);
		};
		await none(zipSync({ 'a.md': strToU8('# A'), [`img/${picture('a')}`]: strToU8('a') }), /isn’t a backup/);
		await none(zipSync({ 'backup.json': strToU8('{"format":"other"}'), [`img/${picture('a')}`]: strToU8('a') }), /not a Pallino backup/);
		await none(strToU8('PK, but no zip'), /damaged/);
		await none(strToU8('words'), /not a Pallino backup/);
		// a backup among the notes says where it goes, instead of bringing none
		const zip = zipSync({ 'backup.json': strToU8(json), [`img/${picture('a')}`]: strToU8('a') });
		await expect(other.transfer.importNotes([{ name: 'x.zip', bytes: zip }], HOME)).rejects.toThrow(/is a backup/);
		expect(other.kept.size).toBe(0);
	});
});

describe('the automatic backups', () => {
	afterEach(() => vi.unstubAllGlobals());

	/** The Cache Storage, as far as they use it. */
	function cacheStorage() {
		const all = new Map<string, Map<string, Response>>();
		const open = async (name: string) => {
			const cache = all.get(name) ?? new Map<string, Response>();
			all.set(name, cache);
			return {
				put: async (url: string, r: Response) => void cache.set(url, r),
				match: async (url: string) => cache.get(url)?.clone(),
				keys: async () => [...cache.keys()].map((url) => ({ url: `https://pallino.example${url}` })),
				delete: async (url: string) => cache.delete(url)
			};
		};
		vi.stubGlobal('caches', { open, delete: async (name: string) => all.delete(name) });
		return all;
	}

	const FIRST = dateOf(2026, 10, 20);
	const day = (n: number) => FIRST + n;

	it('one a day, with everything; the last seven stay, and one puts that day back', async ({ onTestFinished }) => {
		cacheStorage();
		const b = await browser(day(0));
		onTestFinished(() => b.sql.close());
		await b.settings.update((s) => ({ ...s, firstName: 'Ada' }));
		b.note('Shopping', 'Milk');
		for (let n = 0; n < 9; n++) {
			const { tasks, backups } = b.at(day(n));
			await tasks.add({ ...emptyTask(HOME), title: `Task ${n}` });
			expect(await backups.makeDue()).toBe(true);
			expect(await backups.makeDue()).toBe(false);
		}
		const { backups, store, settings } = b.at(day(8));
		expect(await backups.list()).toEqual([8, 7, 6, 5, 4, 3, 2].map((n) => ({ day: day(n), tasks: n + 1, notes: 1 })));

		await settings.update((s) => ({ ...s, firstName: 'Grace' }));
		expect(await backups.restore(day(3))).toMatchObject({ tasks: 4, notes: 1 });
		const now = b.at(day(8));
		expect((await now.store.tasks.current()).map((t) => t.title).sort()).toEqual(['Task 0', 'Task 1', 'Task 2', 'Task 3']);
		expect((await now.store.settings.current()).user_first).toBe('Ada');
		// the backups stay as they are, and one no longer there does nothing
		expect(await backups.list()).toHaveLength(7);
		expect(await backups.restore(day(0))).toBeNull();
		expect(await store.readNotes()).toHaveLength(1);

		await backups.deleteAll();
		expect(await backups.list()).toEqual([]);
	});

	it('none when it is off, before the welcome or with nothing to keep', async ({ onTestFinished }) => {
		cacheStorage();
		const b = await browser(day(0));
		onTestFinished(() => b.sql.close());
		await b.settings.update((s) => ({ ...s, firstName: 'Ada' }));
		expect(await b.backups.makeDue()).toBe(false);
		b.note('Shopping', 'Milk');
		await b.settings.update((s) => ({ ...s, autoBackup: false }));
		expect(await b.backups.makeDue()).toBe(false);
		await b.settings.update((s) => ({ ...s, autoBackup: true, firstName: '' }));
		expect(await b.backups.makeDue()).toBe(false);
		expect(await b.backups.list()).toEqual([]);
	});

	it('without a Cache Storage there are none, and nothing breaks', async ({ onTestFinished }) => {
		const b = await browser(day(0));
		onTestFinished(() => b.sql.close());
		expect(await b.backups.makeDue()).toBe(false);
		expect(await b.backups.list()).toEqual([]);
		expect(await b.backups.restore(day(0))).toBeNull();
		await b.backups.deleteAll();
	});
});
