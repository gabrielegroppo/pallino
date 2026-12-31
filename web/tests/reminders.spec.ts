import { expect, test, type Page } from '@playwright/test';
import { addTasks, start, TODAY } from './helpers';

async function mockNotifications(page: Page) {
	// the browser's notifications, as they would be shown, with the permission given
	await page.addInitScript(() => {
		const shown: { title: string; body: string; data?: unknown }[] = [];
		(window as unknown as { shown: typeof shown }).shown = shown;
		class FakeNotification {
			static permission = 'granted';
			static requestPermission = async () => 'granted';
			constructor(title: string, options: { body?: string } = {}) {
				shown.push({ title, body: options.body ?? '' });
			}
			close() {}
		}
		(window as unknown as { Notification: unknown }).Notification = FakeNotification;
		// once the service worker is there it is the one that shows them
		ServiceWorkerRegistration.prototype.showNotification = async (title: string, options: { body?: string; data?: unknown } = {}) =>
			void shown.push({ title, body: options.body ?? '', data: options.data });
	});
}

test.describe('Reminders on this computer', () => {
	test('go off for your tasks only: one assigned to someone else is theirs to be reminded of', async ({ page }) => {
		await mockNotifications(page);
		await page.clock.install({ time: new Date(`${TODAY}T16:00:00`) });
		await start(page);
		await addTasks(page, 'Call the notary today at 4:10pm', 'Book the hall today at 4:10pm @luca', 'Water the plants today at 4:10pm @me');

		await page.goto(`/profile?today=${TODAY}`);
		await page.getByLabel(/Show reminders on this computer/).check();
		await page.getByLabel('For a task with a time').selectOption({ label: 'At its time' });
		await page.clock.runFor('00:11:00');

		const titles = () => page.evaluate(() => (window as unknown as { shown: { title: string }[] }).shown.map((n) => n.title));
		await expect.poll(titles).toContain('Call the notary');
		await expect.poll(titles).toContain('Water the plants');
		expect(await titles()).not.toContain('Book the hall');
	});
});

test('the service worker shows a reminder, and a click on it opens the task without loading the page again', async ({ page, context, browserName }) => {
	test.skip(browserName !== 'chromium', 'only Chromium lets a test in its service worker');
	// headless, the browser never gives the permission: what it would show is kept, and its click made by hand
	await mockNotifications(page);
	await page.clock.install({ time: new Date(`${TODAY}T16:00:00`) });
	await start(page);
	await addTasks(page, 'Call the notary today at 4:10pm ;0m');
	await page.goto(`/profile?today=${TODAY}`);
	await page.evaluate(async () => void (await navigator.serviceWorker.ready));
	await page.getByLabel(/Show reminders on this computer/).check();
	const shown = () => page.evaluate(() => (window as unknown as { shown: { title: string; data?: { taskId: string } }[] }).shown);
	await page.clock.runFor('00:11:00');
	await expect.poll(async () => (await shown()).map((n) => n.title)).toEqual(['Call the notary']);
	// shown by the service worker: `new Notification` carries nothing
	const { data } = (await shown())[0];
	expect(data?.taskId).toBeTruthy();

	await page.evaluate(() => ((window as unknown as { same: boolean }).same = true));
	await context.serviceWorkers()[0].evaluate((data) => {
		const click = Object.assign(new Event('notificationclick'), { notification: { data, close() {} }, waitUntil: (p: Promise<unknown>) => void p.catch(() => {}) });
		self.dispatchEvent(click);
	}, data);
	await expect(page).toHaveURL(/\/tasks\?task=/);
	await expect(page.getByRole('textbox', { name: 'The task, in one line' })).toHaveValue(/Call the notary/);
	expect(await page.evaluate(() => (window as unknown as { same?: boolean }).same)).toBe(true);
});

test.describe('Local reminders through the clock change', () => {
	test.use({ timezoneId: 'Europe/Rome' });

	async function prepare(page: Page, date: string, instant: string) {
		await mockNotifications(page);
		await page.clock.install({ time: new Date(instant) });
		await start(page, false);
		await page.goto('/profile?today=' + date);
		await page.getByLabel(/Show reminders on this computer/).check();
		await page.getByLabel('For a task with a time').selectOption({ label: 'At its time' });
		await page.goto('/tasks?today=' + date);
		await expect(page.locator('.scroller[data-ready="true"]')).toBeVisible();
	}

	const titles = (page: Page) => page.evaluate(() => (window as unknown as { shown: { title: string }[] }).shown.map(n => n.title));

	test('03:05 goes off before the skipped 02:30, collisions merge and the deadline stays', async ({ page }) => {
		await prepare(page, '2026-03-29', '2026-03-29T00:56:00Z');
		await addTasks(page, 'Late today at 3:30am by today at 7pm ;1h ;today 3:30am',
			'Early today at 3:05am by today at 3:04am', 'Delegated today at 3:05am @luca ;0m');
		const row = page.locator('[data-task]').filter({ hasText: 'Early' });
		await expect(row).toContainText('3:05 AM');
		await page.clock.fastForward('00:10:00');
		await expect.poll(() => titles(page)).toEqual(['Early']);
		await page.clock.fastForward('00:25:00');
		await expect.poll(() => titles(page)).toEqual(['Early', 'Late']);
		await page.clock.fastForward('00:01:00');
		expect(await titles(page)).toEqual(['Early', 'Late']);
		await page.reload();
		await expect(page.locator('[data-task]')).toHaveCount(3);
		await page.clock.fastForward('00:01:00');
		expect(await titles(page)).toEqual([]);
		await row.click();
		await expect(page.getByRole('textbox', { name: 'The task, in one line' })).toHaveValue(/by today 3:04/);
	});

	test('the first 02:30 goes off once across the repeated hour', async ({ page }) => {
		await prepare(page, '2026-10-25', '2026-10-25T00:24:00Z');
		await addTasks(page, 'Once today at 2:30am ;0m');
		await page.clock.fastForward('00:07:00');
		await expect.poll(() => titles(page)).toEqual(['Once']);
		await page.clock.fastForward('00:55:00');
		await page.clock.fastForward('00:05:00');
		expect(await titles(page)).toEqual(['Once']);
	});
});
