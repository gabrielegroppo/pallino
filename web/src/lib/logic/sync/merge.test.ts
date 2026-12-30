import { describe, expect, it } from 'vitest';
import contract from '$core/contracts/merge.json';
import { kotlinMerge } from '$lib/logic/core/kotlinMerge';
import type { NoteVersion, TaskVersion } from '$lib/logic/core/TaskCore';

const task = (more: object): TaskVersion => ({
	space: '', project: '', note: '', parent: '', title: '', desc: '', due: '', time: '', deadline: '', deadlineTime: '', repeat: '', anchorDay: 0,
	who: '', prio: 4, minutes: 0, location: '', tags: [], reminders: [], done: false, started: false, habit: '', source: '', ...more
});
const note = (more: object): NoteVersion => ({ space: '', project: '', type: 'note', pinned: false, archived: false, tags: [], ...more });

describe('two changes of the same record (core/contracts/merge.json)', () => {
	it.each(contract.task)('$name', (c) => {
		const merged = kotlinMerge.task(task(c.base), task(c.mine), task(c.theirs), c.later, c.ask);
		expect({ ...merged, asked: [...merged.asked] }).toEqual({ task: task(c.expected), asked: c.asked, differs: c.differs });
	});
	it.each(contract.note)('$name', (c) => {
		expect(kotlinMerge.note(note(c.base), note(c.mine), note(c.theirs), c.later)).toEqual({ note: note(c.expected), differs: c.differs });
	});
	it.each(contract.deleted)('$name', (c) => {
		expect(kotlinMerge.changedSince(task(c.base), task(c.theirs))).toBe(c.expected);
	});
});
