import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import type { AutoBackupRepository } from '$lib/data/transfer/AutoBackups';
import { keepDailyBackup } from './dailyBackup';

const document = Object.assign(new EventTarget(), { visibilityState: 'visible' });
beforeEach(() => {
	vi.useFakeTimers();
	vi.stubGlobal('document', document);
});
afterEach(() => {
	vi.useRealTimers();
	vi.unstubAllGlobals();
});

function page(state: DocumentVisibilityState) {
	document.visibilityState = state;
	document.dispatchEvent(new Event('visibilitychange'));
}

it('is made once the page is at rest, or as it is left before; and again when it comes back', async () => {
	const makeDue = vi.fn(async () => true);
	let lead = () => {};
	keepDailyBackup({ onLeader: (l) => ((lead = l), () => {}) }, { makeDue } as unknown as AutoBackupRepository);
	await vi.advanceTimersByTimeAsync(60_000);
	// another tab holds the database
	expect(makeDue).not.toHaveBeenCalled();
	lead();
	await vi.advanceTimersByTimeAsync(5_000);
	expect(makeDue).not.toHaveBeenCalled();
	page('hidden');
	await vi.advanceTimersByTimeAsync(0);
	expect(makeDue).toHaveBeenCalledTimes(1);
	await vi.advanceTimersByTimeAsync(60_000);
	expect(makeDue).toHaveBeenCalledTimes(1);
	page('visible');
	await vi.advanceTimersByTimeAsync(10_000);
	expect(makeDue).toHaveBeenCalledTimes(2);
	page('hidden');
	await vi.advanceTimersByTimeAsync(0);
	expect(makeDue).toHaveBeenCalledTimes(2);
});
