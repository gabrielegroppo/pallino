import { readFileSync } from 'node:fs';
import { expect, test, type Page } from '@playwright/test';
import { strFromU8, unzipSync } from 'fflate';
import { addTasks, noteRow, start, TODAY, unlockNote } from './helpers';

/* What is kept of what is written here: the backup with its pictures, the ones Pallino makes by itself, the photo. */

/** A picture, its left half [colour] and the right one [other], as a PNG. */
async function png(page: Page, width: number, height: number, colour = '#c00', other = '#00c'): Promise<Buffer> {
	const bytes = await page.evaluate(
		async ([w, h, a, b]) => {
			const canvas = new OffscreenCanvas(w as number, h as number);
			const ctx = canvas.getContext('2d')!;
			ctx.fillStyle = a as string;
			ctx.fillRect(0, 0, (w as number) / 2, h as number);
			ctx.fillStyle = b as string;
			ctx.fillRect((w as number) / 2, 0, (w as number) / 2, h as number);
			return [...new Uint8Array(await (await canvas.convertToBlob({ type: 'image/png' })).arrayBuffer())];
		},
		[width, height, colour, other] as const
	);
	return Buffer.from(bytes);
}

const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true });
/** The rows of the list, however many are drawn. */
const task = (page: Page, title: string) => page.getByRole('option', { name: new RegExp(title) });

test('a backup has the pictures of the notes, and they come back with it in another browser', async ({ page, browser }) => {
	await start(page);
	await page.goto('/notes');
	await noteRow(page, 'Passport renewal').click();
	await unlockNote(page);
	await page.locator('.cm-content').click();
	await page.keyboard.press('Control+End');
	let chooser = page.waitForEvent('filechooser');
	await page.getByRole('toolbar', { name: 'Formatting' }).getByRole('button', { name: 'Picture' }).click();
	await (await chooser).setFiles({ name: 'photo.png', mimeType: 'image/png', buffer: await png(page, 320, 160) });
	await expect(page.locator('.cm-live-picture img')).toBeVisible();
	await page.goto('/profile');
	// the note is saved a moment after it is written
	let entries: Record<string, Uint8Array> = {};
	let zip = Buffer.alloc(0);
	await expect(async () => {
		const saving = page.waitForEvent('download');
		await button(page, 'Save a backup').click();
		const file = await saving;
		expect(file.suggestedFilename()).toBe(`pallino-backup-${TODAY}.zip`);
		zip = readFileSync(await file.path());
		entries = unzipSync(new Uint8Array(zip));
	}).toPass();
	const names = Object.keys(entries);
	expect(names).toHaveLength(2);
	expect(names[0]).toBe('backup.json');
	expect(names[1]).toMatch(/^img\/[0-9a-f]{64}\.webp$/);
	expect(JSON.parse(strFromU8(entries['backup.json'])).notes.some((n: { body: string }) => n.body.includes(`](${names[1]})`))).toBe(true);

	const context = await browser.newContext();
	const other = await context.newPage();
	await other.goto(`/tasks?today=${TODAY}`);
	await expect(other.getByRole('dialog', { name: 'Welcome to Pallino' })).toBeVisible();
	chooser = other.waitForEvent('filechooser');
	await other.getByRole('button', { name: /backup/i }).click();
	await (await chooser).setFiles({ name: 'pallino-backup.zip', mimeType: 'application/zip', buffer: zip });
	await expect(other.getByRole('dialog', { name: 'Welcome to Pallino' })).toBeHidden();
	await other.goto('/notes');
	await noteRow(other, 'Passport renewal').click();
	const picture = other.locator('.cm-live-picture img, main img[src^="blob:"]').first();
	await expect(picture).toBeVisible();
	expect(await picture.evaluate((img) => (img as HTMLImageElement).naturalWidth)).toBe(320);
	await context.close();
});

test('a file that is not a backup changes nothing, and says why', async ({ page }) => {
	await start(page, false);
	await page.goto('/profile');
	const chooser = page.waitForEvent('filechooser');
	await button(page, 'Import a backup…').click();
	await (await chooser).setFiles({ name: 'notes.zip', mimeType: 'application/zip', buffer: Buffer.from('PK\u0003\u0004 nothing in it') });
	await button(page, 'Import').click();
	await expect(page.getByText(/This file can’t be read/)).toBeVisible();
});

/** The page is put away, as when the window is left: the day's backup is made then, if it hasn't been. */
const putAway = (page: Page) =>
	page.evaluate(() => {
		Object.defineProperty(document, 'visibilityState', { value: 'hidden', configurable: true });
		document.dispatchEvent(new Event('visibilitychange'));
	});

test('Pallino makes a backup a day by itself, and one puts everything back', async ({ page }) => {
	await start(page, false);
	await addTasks(page, 'Water the plants', 'Call Anna');
	await page.goto('/profile');
	await button(page, 'Automatic backups…').click();
	const list = page.getByRole('dialog', { name: 'Automatic backups' });
	await expect(list.getByText(/^None yet/)).toBeVisible();
	await list.getByRole('button', { name: 'Close' }).click();
	await putAway(page);
	await expect(async () => {
		await button(page, 'Automatic backups…').click();
		await expect(list.getByText('2 tasks · 0 notes')).toBeVisible({ timeout: 1000 });
	}).toPass();
	await expect(list.getByText('Today')).toBeVisible();

	// the day after, another task is there and the name is another
	await page.goto('/tasks?today=2026-11-05');
	await addTasks(page, 'Buy bread');
	await page.goto('/profile');
	await page.getByLabel('First name').fill('Ada');
	await button(page, 'Save name').click();
	await expect(page.getByText('Name saved', { exact: true })).toBeVisible();
	await putAway(page);
	await button(page, 'Automatic backups…').click();
	await expect(list.getByText('Yesterday')).toBeVisible();
	await list.getByRole('button', { name: 'Restore the backup of Yesterday' }).click();
	const ask = page.getByRole('dialog', { name: 'Restore this backup?' });
	await expect(ask.getByText(/^2 tasks and 0 notes from 2026-11-04/)).toBeVisible();
	await ask.getByRole('button', { name: 'Restore' }).click();
	await expect(page.getByText('Backup restored')).toBeVisible();
	await expect(page.getByLabel('First name')).toHaveValue('Gabriele');
	await page.goto('/tasks');
	await expect(task(page, 'Water the plants')).toBeVisible();
	await expect(task(page, 'Buy bread')).toHaveCount(0);

	// the backups outlive it, until they are deleted
	await page.goto('/profile');
	await button(page, 'Automatic backups…').click();
	await list.getByRole('button', { name: 'Delete all' }).click();
	await page.getByRole('dialog', { name: 'Delete the automatic backups?' }).getByRole('button', { name: 'Delete', exact: true }).click();
	await expect(list.getByText(/^None yet/)).toBeVisible();
});

test('a photo takes the place of the initials, wherever they are, and goes with Erase', async ({ page }) => {
	await start(page, false);
	await page.goto('/profile');
	const chooser = page.waitForEvent('filechooser');
	await button(page, 'Add a photo').click();
	// wider than tall: its middle is kept
	await (await chooser).setFiles({ name: 'me.png', mimeType: 'image/png', buffer: await png(page, 900, 600) });
	const face = page.getByRole('navigation', { name: 'Main' }).locator('.face img');
	await expect(face).toBeVisible();
	expect(await face.evaluate((img) => [(img as HTMLImageElement).naturalWidth, (img as HTMLImageElement).naturalHeight])).toEqual([256, 256]);
	await page.reload();
	await expect(face).toBeVisible();
	await button(page, 'Change or remove the photo').click();
	await page.getByRole('menuitem', { name: 'Remove photo' }).click();
	await expect(face).toHaveCount(0);
	await expect(page.locator('.face')).toHaveText('GG');

	// something that isn't a picture
	const again = page.waitForEvent('filechooser');
	await button(page, 'Add a photo').click();
	await (await again).setFiles({ name: 'me.png', mimeType: 'image/png', buffer: Buffer.from('no picture') });
	await expect(page.getByText('Couldn’t read that picture')).toBeVisible();

	const last = page.waitForEvent('filechooser');
	await button(page, 'Add a photo').click();
	await (await last).setFiles({ name: 'me.png', mimeType: 'image/png', buffer: await png(page, 100, 100) });
	await expect(face).toBeVisible();
	await button(page, 'Erase everything').click();
	await button(page, 'Erase').click();
	await expect(page.getByRole('dialog', { name: 'Welcome to Pallino' })).toBeVisible();
	expect(await page.evaluate(() => localStorage.getItem('pallino.photo'))).toBeNull();
});

test('What’s new opens by itself once after an update, and from where the version is', async ({ page }) => {
	await start(page, false);
	const news = page.getByRole('dialog', { name: 'What’s new' });
	// new here: nothing is new
	await page.reload();
	await expect(page.locator('.scroller[data-ready="true"]')).toBeVisible();
	await expect.poll(() => page.evaluate(() => localStorage.getItem('pallino.news'))).toBeTruthy();
	await expect(news).toBeHidden();

	await page.evaluate(() => localStorage.setItem('pallino.news', 'the one before'));
	await page.reload();
	await expect(news).toBeVisible();
	// the newest is open, whatever it is about
	const [, newest] = readFileSync('whats-new.md', 'utf8').split(/^## \[.*$/m);
	await expect(news.getByRole('heading', { name: /^### (.+)$/m.exec(newest)![1] })).toBeVisible();
	await expect(news.getByText(/^- (.+)$/m.exec(newest)![1])).toBeVisible();
	await news.getByText('0.29.0').click();
	await expect(news.getByText('A ring around your initials says if you are connected.')).toBeVisible();
	await news.getByRole('button', { name: 'Got it' }).click();
	await expect(news).toBeHidden();
	await page.reload();
	await expect(page.locator('.scroller[data-ready="true"]')).toBeVisible();
	await page.waitForTimeout(2500);
	await expect(news).toBeHidden();

	await page.goto('/about');
	await button(page, 'What’s new').click();
	await expect(news).toBeVisible();
});
