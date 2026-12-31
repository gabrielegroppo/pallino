import type { Flow } from '$lib/data/Flow';
import type { SpaceId, TaskId } from '$lib/data/ids';
import { recurrence } from '$lib/logic/tasks/recurrence';
import type { AskedField } from '$lib/logic/core/TaskCore';
import type { Task } from './Task';

/*
 * What two people did to the same task, each their own way, and only this account can say which stays (the app's
 * TaskConflict; cloud/docs/DATA.md, "Due modifiche dello stesso record"). Meanwhile the task has the other's value,
 * which got to the account first: nothing waits for the answer.
 */

/** [AskedField], or: the other changed a task deleted here (`deleted`), or deleted one changed here (`gone`). */
export type ConflictKind = AskedField | 'deleted' | 'gone';

export interface TaskConflict {
	task: TaskId;
	kind: ConflictKind;
	/** The task's title, and the space it is in. */
	title: string;
	space: SpaceId;
	/** Who the other is; empty when it isn't known. */
	by: string;
	/** Of a field ([conflictPart]): what both started from, what was put here, what the other put. */
	base: Partial<Task>;
	mine: Partial<Task>;
	theirs: Partial<Task>;
}

export interface TaskConflictRepository {
	/** The ones still to settle, the first found first. */
	observe(): Flow<TaskConflict[]>;
	/**
	 * Settles [c]: with what was done here (the value; the task deleted; the task back, as it was changed here), or with
	 * what the other did.
	 */
	settle(c: TaskConflict, mine: boolean): Promise<void>;
}

/** What of [t] a conflict on [kind] is about; nothing for a task that went. */
export function conflictPart(t: Task, kind: ConflictKind): Partial<Task> {
	switch (kind) {
		case 'title':
			return { title: t.title };
		case 'due':
			return { day: t.day, time: t.time };
		case 'deadline':
			return { deadline: t.deadline, deadlineTime: t.deadlineTime };
		case 'recurrence':
			// the day of the month it goes back to is found again when it is put back
			return { recurrence: t.recurrence && recurrence(t.recurrence.unit, t.recurrence.interval, t.recurrence.fromCompletion) };
		case 'who':
			return { who: t.who };
		default:
			return {};
	}
}

export const samePart = (a: Partial<Task>, b: Partial<Task>): boolean => JSON.stringify(a) === JSON.stringify(b);
