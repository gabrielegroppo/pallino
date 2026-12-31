import { readFileSync } from 'node:fs';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { Release } from '$lib/logic/core/TaskCore';
import { taskCore } from '$lib/logic/core/sharedCore';
import { PATHS } from '$lib/ui/components/Icon.svelte';
import { NewsViewModel } from './NewsViewModel.svelte';
import { PART_ICONS } from './parts';

/* As the phone's WhatsNewFileTest and NewsViewModelTest. */

it('the web app’s own news are short, newest first, and each part has its icon', () => {
	const releases = taskCore().releases(readFileSync('whats-new.md', 'utf8'));
	expect(releases.length).toBeGreaterThan(0);
	// only the first may have no version yet
	const days = releases.slice(releases[0].version == null ? 1 : 0).map((r) => r.day);
	expect(days.every((d) => /^\d{4}-\d\d-\d\d$/.test(d ?? ''))).toBe(true);
	expect(days).toEqual([...days].sort().reverse());
	expect(new Set(releases.map((r) => r.version)).size).toBe(releases.length);
	for (const { part, lines } of releases.flatMap((r) => r.news)) {
		expect(PATHS[PART_ICONS[part]], `an icon for ${part}`).toBeTruthy();
		for (const line of lines) expect(line.length, line).toBeLessThanOrEqual(100);
	}
});

describe('what’s new', () => {
	const release = (mark: string): Release => ({ version: null, day: null, news: [{ part: 'Tasks', lines: ['A line'] }], mark });
	const open = (...marks: string[]) => new NewsViewModel(async () => marks.map(release));
	beforeEach(() => {
		const kept = new Map<string, string>();
		vi.stubGlobal('localStorage', { getItem: (k: string) => kept.get(k) ?? null, setItem: (k: string, v: string) => void kept.set(k, v) });
		return () => vi.unstubAllGlobals();
	});

	it('waits to be shown to who had Pallino before the update, once', async () => {
		const vm = open('b', 'a');
		await vm.started();
		expect([vm.waiting, vm.isOpen]).toEqual([true, false]);
		await vm.show();
		expect(vm.isOpen).toBe(true);
		// read once closed: a page loaded again before comes back to it
		const again = open('b', 'a');
		await again.started();
		expect(again.waiting).toBe(true);
		vm.close();
		expect([vm.waiting, vm.isOpen]).toEqual([false, false]);
		const after = open('b', 'a');
		await after.started();
		expect(after.waiting).toBe(false);
		const updated = open('c', 'b', 'a');
		await updated.started();
		expect(updated.waiting).toBe(true);
	});

	it('nothing is new to who is new here, and it is there when asked for', async () => {
		const vm = open('a');
		await vm.welcomed();
		await vm.started();
		expect(vm.waiting).toBe(false);
		await vm.show();
		expect(vm.isOpen).toBe(true);
		expect(vm.releases).toHaveLength(1);
	});

	it('no news, no page', async () => {
		const vm = open();
		await vm.started();
		await vm.show();
		expect([vm.waiting, vm.isOpen]).toEqual([false, false]);
	});
});
