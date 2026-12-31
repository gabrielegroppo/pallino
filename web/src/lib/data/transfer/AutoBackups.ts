import type { LocalDate } from '$lib/logic/time';
import type { ImportSummary } from './TransferRepository';

/** An automatic backup kept in this browser: the day it was made, and what it holds. */
export interface AutoBackup {
	day: LocalDate;
	tasks: number;
	notes: number;
}

/**
 * The automatic backups (AutoBackup.kt): a full one a day, the first time Pallino is open that day, and the last seven
 * stay. The rules are the shared core's (AutoBackups.kt). They are for a mistake, not for a lost computer: they live in
 * this browser, outside the database, so Erase leaves them.
 */
export interface AutoBackupRepository {
	/** Makes today's if it is due: Automatic backup is on, somebody uses Pallino here and there is something to keep. */
	makeDue(): Promise<boolean>;
	/** Newest first. */
	list(): Promise<AutoBackup[]>;
	/** Everything here is replaced with the backup of [day], the preferences too; null when it isn't there any more. */
	restore(day: LocalDate): Promise<ImportSummary | null>;
	deleteAll(): Promise<void>;
}
