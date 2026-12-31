import type { ConflictKind } from '$lib/data/tasks/TaskConflict';
import type { Task } from '$lib/data/tasks/Task';

/**
 * What two people did to one task, waiting for this account to say, as [TASK_CONFLICTS] keeps them: [base], [mine] and
 * [theirs] are parts of a task (conflictPart); [trash]: where the task changed here went, when the other deleted it.
 */
export interface StoredConflict {
	task: string;
	kind: ConflictKind;
	title: string;
	space: string;
	by: string;
	base: Partial<Task>;
	mine: Partial<Task>;
	theirs: Partial<Task>;
	trash?: number;
}

export function readConflicts(text: string | null | undefined): StoredConflict[] {
	try {
		const v = JSON.parse(text ?? '[]');
		return Array.isArray(v) ? v.filter((c) => typeof c?.task === 'string' && typeof c?.kind === 'string') : [];
	} catch {
		return [];
	}
}
