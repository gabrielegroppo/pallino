import type { TaskConflict } from '$lib/data/tasks/TaskConflict';
import { ME, type Task } from '$lib/data/tasks/Task';
import { clockOf, dayOf } from '$lib/logic/pool/labels';
import { recurrenceLabel } from '$lib/logic/tasks/recurrence';
import type { LocalDate } from '$lib/logic/time';

/* What a conflict says (the app's TaskConflictWords.kt). */

const NAMES = { title: 'title', due: 'date', deadline: 'deadline', recurrence: 'repetition', who: 'person' };

/** Who the other is, where their name isn't known. */
export const otherName = (c: TaskConflict): string => c.by || 'Someone else';

/** What happened, in one sentence. */
export function conflictStory(c: TaskConflict): string {
	switch (c.kind) {
		case 'deleted':
			return `You deleted “${c.title}”, and ${c.by || 'someone else'} changed it in the meantime. It is back, with their change.`;
		case 'gone':
			return `“${c.title}” was deleted by someone else while you were changing it. It is in the trash, as you changed it.`;
		default:
			return `${otherName(c)} changed the ${NAMES[c.kind]} of “${c.title}” while you were changing it too.`;
	}
}

/** The answers: what was done here, then what the other did. */
export function conflictAnswers(c: TaskConflict): { mine: string; theirs: string } {
	if (c.kind === 'deleted') return { mine: 'Delete it anyway', theirs: 'Keep it' };
	if (c.kind === 'gone') return { mine: 'Put it back', theirs: 'Leave it deleted' };
	return { mine: 'Keep mine', theirs: c.by ? `Use ${c.by}’s` : 'Use theirs' };
}

/** A part of a task (conflictPart), as it is read. */
export function partLabel(c: TaskConflict, part: Partial<Task>, today: LocalDate): string {
	const at = (day: LocalDate | null | undefined, time: string | undefined, none: string) =>
		[day == null ? (time ? '' : none) : dayOf(day, today), time ? clockOf(time) : ''].filter(Boolean).join(', ');
	switch (c.kind) {
		case 'title':
			return part.title || 'Untitled';
		case 'due':
			return at(part.day, part.time, 'No date');
		case 'deadline':
			return at(part.deadline, part.deadlineTime, 'No deadline');
		case 'recurrence':
			return part.recurrence ? recurrenceLabel(part.recurrence) : 'Doesn’t repeat';
		case 'who':
			return part.who === ME ? 'Me' : part.who || 'Nobody';
		default:
			return '';
	}
}
