import type { Database } from '$lib/data/local/Database';
import type { AutoBackupRepository } from '$lib/data/transfer/AutoBackups';

/** What comes up on the screen goes first: reading everything for a backup takes a moment. */
const AT_REST = 10_000;

/**
 * The day's automatic backup, by the tab that holds the database (MainActivity does it on Android): once Pallino has been
 * open for a while, or as it is left before that; and again when it comes back to the screen, maybe on another day.
 */
export function keepDailyBackup(db: Pick<Database, 'onLeader'>, backups: AutoBackupRepository) {
	let waiting: ReturnType<typeof setTimeout> | undefined;
	let making = false;
	const make = async () => {
		clearTimeout(waiting);
		waiting = undefined;
		if (making) return;
		making = true;
		// no room for it, or the database is another tab's now: tomorrow is another day
		await backups.makeDue().catch(() => false);
		making = false;
	};
	const soon = () => (waiting ??= setTimeout(() => void make(), AT_REST));
	db.onLeader(() => {
		soon();
		document.addEventListener('visibilitychange', () => {
			if (document.visibilityState === 'visible') soon();
			else if (waiting != null) void make();
		});
	});
}
