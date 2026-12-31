import type { AutoBackup } from '$lib/data/transfer/AutoBackups';
import { dateLabel, type LocalDate } from '$lib/logic/time';

/** "Today", "Yesterday", "Sun 25 Oct": the day of an automatic backup (backupDayLabel, AutoBackupsDialog.kt). */
export function backupDayLabel(day: LocalDate, today: LocalDate): string {
	return day === today ? 'Today' : day === today - 1 ? 'Yesterday' : dateLabel(day);
}

const some = (n: number, what: string) => `${n} ${n === 1 ? what : `${what}s`}`;

/** What a backup holds, in words: "12 tasks and 1 note". */
export const holds = (b: Pick<AutoBackup, 'tasks' | 'notes'>, and = ' and ') => some(b.tasks, 'task') + and + some(b.notes, 'note');
