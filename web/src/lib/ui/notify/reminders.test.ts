import { afterEach, describe, expect, it, vi } from 'vitest';
import type { AppContainer } from '$lib/app/AppContainer';
import { StateFlow } from '$lib/data/Flow';
import type { SpaceId, TaskId } from '$lib/data/ids';
import { DEFAULT_SETTINGS } from '$lib/data/settings/AppSettings';
import { emptyTask, type Task } from '$lib/data/tasks/Task';
import { dateOfMoment, parseIsoDateTime } from '$lib/logic/time';
import { onReminderOpened, startReminders } from './reminders';

afterEach(() => {
	vi.useRealTimers();
	vi.unstubAllGlobals();
});

it('only the leader rings, respects revocation and reassignment and never replays on restart', async () => {
	const start = parseIsoDateTime('2026-12-19T13:00')!;
	vi.useFakeTimers();
	vi.setSystemTime(dateOfMoment(start));
	const shown: string[] = [];
	class Notification {
		static permission = 'granted';
		constructor(title: string) { shown.push(title); }
	}
	vi.stubGlobal('Notification', Notification);
	const settings = new StateFlow({ ...DEFAULT_SETTINGS, webReminders: true });
	const tasks = new StateFlow<Task[]>(Array.from({ length: 7 }, (_, i) => ({
		...emptyTask('s' as SpaceId), id: String(i) as TaskId, title: 'T' + i,
		reminders: [{ kind: 'at', time: start + i }, { kind: 'at', time: start + i }]
	})));
	function tab(db: { isLeader: boolean }) {
		return startReminders({ db, settings: { observeSettings: () => settings }, tasks: { observeTasks: () => tasks } } as unknown as AppContainer);
	}
	const a = { isLeader: true };
	const b = { isLeader: false };
	const stopA = tab(a);
	const stopB = tab(b);
	// each tab starts once the shared core is there
	await Promise.resolve();
	// a reminder is shown once the page has looked for its service worker (none here)
	const minute = () => vi.advanceTimersByTimeAsync(60_000);
	await minute();
	expect(shown).toEqual(['T1']);
	a.isLeader = false;
	b.isLeader = true;
	tasks.value = tasks.value.map(t => t.title === 'T2' ? { ...t, who: 'Luca' } : t);
	await minute();
	Notification.permission = 'denied';
	await minute();
	Notification.permission = 'granted';
	settings.value = { ...settings.value, webReminders: false };
	await minute();
	settings.value = { ...settings.value, webReminders: true };
	await minute();
	expect(shown).toEqual(['T1', 'T5']);
	stopA();
	stopB();
	const stop = tab(b);
	await Promise.resolve();
	await minute();
	stop();
	expect(shown).toEqual(['T1', 'T5', 'T6']);
});

describe('with a service worker', () => {
	const at = parseIsoDateTime('2026-12-19T13:00')!;
	function app(webReminders = true) {
		const settings = new StateFlow({ ...DEFAULT_SETTINGS, webReminders });
		const tasks = new StateFlow<Task[]>([{ ...emptyTask('s' as SpaceId), id: 'call' as TaskId, title: 'Call Anna', desc: 'About the flat', time: '1:01 PM', reminders: [{ kind: 'at', time: at + 1 }] }]);
		return { db: { isLeader: true }, settings: { observeSettings: () => settings }, tasks: { observeTasks: () => tasks } } as unknown as AppContainer;
	}

	it('it shows them, as a phone wants: a page of its own can’t', async () => {
		vi.useFakeTimers();
		vi.setSystemTime(dateOfMoment(at));
		class Notification {
			static permission = 'granted';
			constructor() {
				throw new TypeError("Failed to construct 'Notification': Illegal constructor");
			}
		}
		vi.stubGlobal('Notification', Notification);
		const showNotification = vi.fn(async () => {});
		const registration = { active: {}, showNotification };
		vi.stubGlobal('navigator', { serviceWorker: { getRegistration: async () => registration } });
		const stop = startReminders(app());
		await vi.advanceTimersByTimeAsync(80_000);
		expect(showNotification).toHaveBeenCalledTimes(1);
		expect(showNotification).toHaveBeenCalledWith('Call Anna', { body: '1:01 PM · About the flat', tag: 'call', icon: '/icons/icon-192.png', data: { taskId: 'call' } });
		stop();

		// where nothing can show it, nothing breaks
		vi.stubGlobal('navigator', { serviceWorker: { getRegistration: async () => undefined } });
		vi.setSystemTime(dateOfMoment(at));
		const again = startReminders(app());
		await vi.advanceTimersByTimeAsync(80_000);
		again();
		expect(showNotification).toHaveBeenCalledTimes(1);
	});

	it('the page of the one clicked opens in the tab it is brought to', () => {
		let heard: (e: { data: unknown }) => void = () => {};
		const removeEventListener = vi.fn();
		vi.stubGlobal('navigator', { serviceWorker: { addEventListener: (_: string, f: typeof heard) => (heard = f), removeEventListener } });
		const opened: string[] = [];
		const stop = onReminderOpened((url) => opened.push(url));
		heard({ data: { type: 'OPEN', url: '/tasks?task=call' } });
		heard({ data: { type: 'OPEN', url: 'https://elsewhere.example' } });
		heard({ data: 'something else' });
		expect(opened).toEqual(['/tasks?task=call']);
		stop();
		expect(removeEventListener).toHaveBeenCalled();
	});
});
