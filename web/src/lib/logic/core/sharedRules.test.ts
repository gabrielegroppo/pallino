import { describe, expect, it } from 'vitest';
import backups from '$core/contracts/backups.json';
import subtasks from '$core/contracts/subtask-project.json';
import news from '$core/contracts/whats-new.json';
import type { ProjectId } from '$lib/data/ids';
import { kotlinCore } from './kotlinCore';

/** The rules the web takes from the core as they are, on the cases Android reads too. */
describe("a subtask's project after its parent has moved (core/contracts/subtask-project.json)", () => {
	const id = (p: string | null) => p as ProjectId | null;
	it.each(subtasks.cases)('$name', (c) => {
		expect(kotlinCore.projectOfSubtask(id(c.own), id(c.was), id(c.now), (p) => c.fits.includes(p))).toBe(c.expected);
	});
});

describe('the files of a backup (core/contracts/backups.json)', () => {
	const b = kotlinCore.backups;
	it.each(backups.days)('the day of $file', (c) => {
		expect(b.dayOf(c.file)).toBe(c.day);
		if (c.day) expect(b.nameOf(c.day)).toBe(c.file);
	});
	it.each(backups.due)('due: $name', (c) => expect(b.due(c.on, c.hasUser, c.hasOwnData, c.made, c.today)).toBe(c.expected));
	it.each(backups.old)('which go: $name', (c) => {
		expect(b.old(c.files)).toEqual(c.expected);
		expect(b.list(c.files)).toHaveLength(c.files.filter((f) => b.dayOf(f)).length);
	});
	it.each(backups.entries)('the picture in $entry', (c) => {
		expect(b.pictureOf(c.entry)).toBe(c.picture);
		if (c.picture) expect(b.pictureOf(b.entryOf(c.picture))).toBe(c.picture);
	});
});

describe("a whats-new.md (core/contracts/whats-new.json)", () => {
	it.each(news.cases)('$name', (c) => expect(kotlinCore.releases(c.text.join('\n'))).toEqual(c.releases));
});
