import type { LocalStore } from '$lib/data/local/LocalStore';
import { settingsFromRows } from '$lib/data/settings/AppSettings';
import { loadTaskCore } from '$lib/logic/core/sharedCore';
import { isoDate, parseIsoDate, type LocalDate } from '$lib/logic/time';
import type { AutoBackup, AutoBackupRepository } from '../AutoBackups';
import type { ImportSummary, TransferRepository } from '../TransferRepository';

const CACHE = 'pallino-backups-1';
const PATH = '/__pallino/backups/';
/** What a backup holds, beside it: the list says it without reading them all. */
const TASKS = 'Pallino-Tasks';
const NOTES = 'Pallino-Notes';

/** [AutoBackupRepository] in the Cache Storage, as the pictures (PictureCache): each is its JSON, under its file's name. */
export class BrowserAutoBackups implements AutoBackupRepository {
	constructor(
		private readonly store: LocalStore,
		private readonly transfer: TransferRepository
	) {}

	private async open(): Promise<Cache | null> {
		try {
			return typeof caches === 'undefined' ? null : await caches.open(CACHE);
		} catch {
			// a private window, or an address that isn't secure
			return null;
		}
	}

	private async names(cache: Cache): Promise<string[]> {
		return (await cache.keys()).map((r) => new URL(r.url).pathname).flatMap((p) => (p.startsWith(PATH) ? [p.slice(PATH.length)] : []));
	}

	async makeDue(): Promise<boolean> {
		const { backups } = await loadTaskCore();
		const cache = await this.open();
		if (!cache) return false;
		const s = this.store;
		const settings = settingsFromRows(await s.settings.current());
		const { rows } = await s.db.query('SELECT (SELECT COUNT(*) FROM tasks), (SELECT COUNT(*) FROM notes)');
		const [tasks, notes] = rows[0].map(Number);
		const today = isoDate(s.clock.today());
		if (!backups.due(settings.autoBackup, settings.firstName.trim() !== '', tasks + notes > 0, await this.names(cache), today)) return false;
		const json = await this.transfer.exportBackup();
		await cache.put(PATH + backups.nameOf(today), new Response(json, { headers: { 'Content-Type': 'application/json', [TASKS]: String(tasks), [NOTES]: String(notes) } }));
		for (const old of backups.old(await this.names(cache))) await cache.delete(PATH + old);
		return true;
	}

	async list(): Promise<AutoBackup[]> {
		const { backups } = await loadTaskCore();
		const cache = await this.open();
		if (!cache) return [];
		const found: AutoBackup[] = [];
		for (const name of backups.list(await this.names(cache))) {
			const day = parseIsoDate(backups.dayOf(name));
			const kept = await cache.match(PATH + name);
			if (day != null && kept) found.push({ day, tasks: Number(kept.headers.get(TASKS)), notes: Number(kept.headers.get(NOTES)) });
		}
		return found;
	}

	async restore(day: LocalDate): Promise<ImportSummary | null> {
		const { backups } = await loadTaskCore();
		const kept = await (await this.open())?.match(PATH + backups.nameOf(isoDate(day)));
		return kept ? this.transfer.restoreBackup(await kept.text()) : null;
	}

	async deleteAll(): Promise<void> {
		if (typeof caches !== 'undefined') await caches.delete(CACHE);
	}
}
