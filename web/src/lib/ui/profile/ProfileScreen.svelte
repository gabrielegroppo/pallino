<script lang="ts">
	import { onDestroy } from 'svelte';
	import type { SpaceId } from '$lib/data/ids';
	import { DAY_PART_ORDER, NOTE_FONTS, type AppTheme, type DayPart, type ThemeMode } from '$lib/data/settings/AppSettings';
	import { NOTE_FONT_LOOKS, THEME_LOOKS, offeredThemes } from '$lib/ui/theme/themes';
	import { isoDate, isoTime, parseIsoTime } from '$lib/logic/time';
	import ConfirmDialog from '$lib/ui/components/ConfirmDialog.svelte';
	import Icon from '$lib/ui/components/Icon.svelte';
	import ContextMenu, { type ContextMenuState } from '$lib/ui/components/ContextMenu.svelte';
	import Page from '$lib/ui/shell/Page.svelte';
	import Face from '$lib/ui/you/Face.svelte';
	import { profilePhoto } from '$lib/ui/you/profilePhoto.svelte';
	import { shell } from '$lib/ui/context';
	import { download, withoutPictures } from '$lib/ui/download';
	import { importNoteFiles, NOTE_FILES } from '$lib/ui/notes/importNotes';
	import { askNotificationPermission } from '$lib/ui/notify/reminders';
	import { phone } from '$lib/ui/phone.svelte';
	import { ProfileViewModel } from './ProfileViewModel.svelte';
	import CloudSection from '$lib/ui/cloud/CloudSection.svelte';
	import WhatsNewButton from '$lib/ui/news/WhatsNewButton.svelte';
	import { holds } from './autoBackupWords';

	const { app, toast, vm: shellVm } = shell();
	const vm = new ProfileViewModel(app);
	onDestroy(() => vm.dispose());
	const s = $derived(vm.uiState);
	/** The themes' previews in light or dark, as the app is now. */
	let dark = $state(document.documentElement.dataset.theme === 'dark');
	$effect(() => {
		const root = document.documentElement;
		const watch = new MutationObserver(() => (dark = root.dataset.theme === 'dark'));
		watch.observe(root, { attributes: true, attributeFilter: ['data-theme'] });
		return () => watch.disconnect();
	});

	// signed in, what is written here goes to the account: the demo would go to every device, Erase would come back
	let signedIn = $state(false);
	onDestroy(app.cloud.observeAccount().subscribe((a) => (signedIn = a.kind === 'signedIn')));

	let confirm = $state<null | { title: string; message: string; label: string; action: () => void }>(null);
	let backupInput = $state<HTMLInputElement>();
	let notesInput = $state<HTMLInputElement>();
	let notesSpace = $derived<SpaceId | ''>(vm.uiState.spaces[0]?.id ?? '');
	let busy = $state(false);

	const DAY_PART_LABEL: Record<DayPart, string> = { Morning: 'Morning', Afternoon: 'Afternoon', Evening: 'Evening' };
	const partKey = (p: DayPart) => (p === 'Morning' ? 'morning' : p === 'Afternoon' ? 'afternoon' : 'evening') as 'morning' | 'afternoon' | 'evening';

	async function run(label: string, f: () => Promise<string | void>) {
		busy = true;
		try {
			const msg = await f();
			if (msg) toast(msg);
		} catch (e) {
			toast(`${label}: ${String((e as Error).message ?? e)}`);
		} finally {
			busy = false;
		}
	}

	// Only a change to the saved names (e.g. signing in) should replace an edit in progress.
	const savedFirst = $derived(s.settings.firstName);
	const savedLast = $derived(s.settings.lastName);
	let firstName = $derived(savedFirst);
	let lastName = $derived(savedLast);
	const nameError = $derived(!firstName.trim() ? 'Enter a first name.' : signedIn && !lastName.trim() ? 'Pallino Cloud requires a last name.' : '');
	const canSaveName = $derived(!busy && !nameError && (firstName.trim() !== savedFirst || lastName.trim() !== savedLast));

	function saveName(e: SubmitEvent) {
		e.preventDefault();
		if (!canSaveName) return;
		const first = firstName.trim();
		const last = lastName.trim();
		void run('Save name', async () => {
			await vm.update((x) => ({ ...x, firstName: first, lastName: last }));
			if (signedIn) void app.cloud.syncNow();
			return signedIn ? 'Name saved in this browser' : 'Name saved';
		});
	}

	let photoInput = $state<HTMLInputElement>();
	let photoMenu = $state.raw<ContextMenuState | null>(null);
	/** The circle: with no photo it picks one, else there is what to do with it. */
	function onPhoto(e: MouseEvent & { currentTarget: HTMLElement }) {
		if (!profilePhoto.url) return photoInput?.click();
		const r = e.currentTarget.getBoundingClientRect();
		photoMenu = {
			x: r.left,
			y: r.bottom + 6,
			label: 'Photo',
			items: [
				{ label: 'Change photo', icon: 'image', onclick: () => photoInput?.click() },
				{ label: 'Remove photo', icon: 'trash', onclick: () => profilePhoto.remove() }
			]
		};
	}

	// read once asked for: few open them
	let autoBackupsShown = $state(false);

	async function toggleReminders(on: boolean) {
		if (on && !(await askNotificationPermission())) {
			toast('The browser said no to notifications: allow them for this site in its settings');
			return;
		}
		await vm.update((x) => ({ ...x, webReminders: on }));
	}
</script>

<Page title="Profile" crumbs={[{ label: 'you', href: '/you' }, { label: 'profile' }]}>
	<div class="sections">
		<section>
			<h2>You</h2>
			<div class="me">
			<button class="photo" type="button" aria-label={profilePhoto.url ? 'Change or remove the photo' : 'Add a photo'} title={profilePhoto.url ? 'Change or remove the photo' : 'Add a photo'} onclick={onPhoto}>
				<Face />
			</button>
			<input
				bind:this={photoInput}
				type="file"
				accept="image/*"
				hidden
				onchange={async (e) => {
					const f = e.currentTarget.files?.[0];
					e.currentTarget.value = '';
					if (f && !(await profilePhoto.choose(f))) toast('Couldn’t read that picture');
				}}
			/>
			<form class="name-form" onsubmit={saveName}>
				<label>First name<input autocomplete="given-name" required maxlength={signedIn ? 100 : undefined} bind:value={firstName} /></label>
				<label>Last name<input autocomplete="family-name" required={signedIn} maxlength={signedIn ? 100 : undefined} bind:value={lastName} /></label>
				<button class="secondary" type="submit" disabled={!canSaveName}><Icon name="check" size={18} />Save name</button>
			</form>
			</div>
			{#if nameError}<p class="help error" role="alert">{nameError}</p>{/if}
		</section>

		<CloudSection />

		<section>
			<h2>Appearance</h2>
			<!-- the themes, each drawn as it looks (ProfileScreen.kt, ThemePicker): its page, text, a chip, its colour and a header -->
			<div class="themes" role="radiogroup" aria-label="Theme">
				{#each offeredThemes(s.settings.appTheme) as id (id)}
					{@const look = THEME_LOOKS[id]}
					{@const p = dark ? look.dark : look.light}
					<button
						class="theme"
						role="radio"
						aria-checked={s.settings.appTheme === id}
						onclick={() => vm.update((x) => ({ ...x, appTheme: id as AppTheme }))}
						style:--p-surface={p.surface}
						style:--p-text={p.text}
						style:--p-chip={p.chip}
						style:--p-accent={p.accent}
						style:--p-header={p.header}
					>
						<span class="preview" aria-hidden="true">
							<span class="p-head"></span>
							<span class="p-body"><span class="p-line"></span><span class="p-line short"></span><span class="p-row"><span class="p-chip"></span><span class="p-dot"></span></span></span>
						</span>
						<span class="theme-name">{look.label}</span>
					</button>
				{/each}
			</div>
			<p class="help">Each theme has its colours and typefaces, in light and dark alike.</p>
			<span class="field" id="light-label">Light or dark</span>
			<div class="seg" role="radiogroup" aria-labelledby="light-label">
				{#each [['system', phone.current ? 'Like the phone' : 'Like the computer'], ['light', 'Light'], ['dark', 'Dark']] as [id, label] (id)}
					<button role="radio" aria-checked={s.settings.theme === id} onclick={() => vm.update((x) => ({ ...x, theme: id as ThemeMode }))}>{label}</button>
				{/each}
			</div>
			<span class="field" id="font-label">Note font</span>
			<div class="seg wrap" role="radiogroup" aria-labelledby="font-label">
				{#each NOTE_FONTS as id (id)}
					<button role="radio" aria-checked={s.settings.noteFont === id} style:font-family={NOTE_FONT_LOOKS[id].family} onclick={() => vm.update((x) => ({ ...x, noteFont: id }))}
						>{NOTE_FONT_LOOKS[id].label}</button
					>
				{/each}
			</div>
			<p class="help">The title and text of notes, written and read. Theme's: the theme's own (Inter, or iA Writer Quattro in Typewriter). Code is always in JetBrains Mono.</p>
		</section>

		<section>
			<h2>Morning, afternoon, evening</h2>
			<p class="help">The time a task gets from “tomorrow morning”, “this afternoon”, “domani sera”.</p>
			<div class="row3">
				{#each DAY_PART_ORDER as part (part)}
					<label
						>{DAY_PART_LABEL[part]}<input
							type="time"
							value={isoTime(s.settings.dayParts[partKey(part)])}
							onchange={(e) => {
								const t = parseIsoTime(e.currentTarget.value);
								if (t != null) void vm.update((x) => ({ ...x, dayParts: { ...x.dayParts, [partKey(part)]: t } }));
							}}
						/></label
					>
				{/each}
			</div>
		</section>

		<section>
			<h2>Reminders</h2>
			<label class="switch"
				><span>Show reminders on this {phone.current ? 'phone' : 'computer'} while Pallino is open</span><input
					class="toggle"
					type="checkbox"
					checked={s.settings.webReminders}
					onchange={(e) => toggleReminders(e.currentTarget.checked)}
				/></label
			>
			<label
				>For a task with a time<select
					value={s.settings.reminderLead == null ? 'off' : String(s.settings.reminderLead)}
					onchange={(e) => vm.update((x) => ({ ...x, reminderLead: e.currentTarget.value === 'off' ? null : Number(e.currentTarget.value) }))}
				>
					<option value="0">At its time</option>
					<option value="10">10 min before</option>
					<option value="30">30 min before</option>
					<option value="60">1 h before</option>
					<option value="off">No reminder</option>
				</select></label
			>
			<p class="help">
				{phone.current
					? 'A page rings only while it is on the screen: in the background a phone soon puts it to sleep, and what it missed rings when you are back.'
					: 'Browsers show them only while a Pallino tab is open, in the background too.'} The reminders you can count on are the Android app’s.
			</p>
		</section>

		<section>
			<h2>What you deleted</h2>
			<ul class="links">
				<li><a href="/trash"><Icon name="trash" size={20} />Trash<Icon name="chevronRight" size={18} /></a></li>
			</ul>
		</section>

		<section>
			<h2>Your data</h2>
			<div class="buttons">
				<button
					class="secondary"
					disabled={busy}
					onclick={() =>
						run('Backup', async () => {
							const b = await vm.backup();
							download(b.name, b.data, b.name.endsWith('.zip') ? 'application/zip' : 'application/json');
							return b.missing > 0 ? `Backup saved, ${withoutPictures(b.missing)}` : 'Backup saved';
						})}><Icon name="download" size={18} />Save a backup</button
				>
				<button class="secondary" disabled={busy} onclick={() => backupInput?.click()}><Icon name="upload" size={18} />Import a backup…</button>
				{#each [['md', 'All notes as Markdown (.zip)'], ['pallino', 'All notes as .pallino (.zip)']] as const as [format, label] (format)}
					<button
						class="secondary"
						disabled={busy}
						title={format === 'md' ? 'For other apps: the title, the text (without highlight and underline) and the pictures' : 'To keep everything: project, tags, linked tasks and pictures too'}
						onclick={() =>
							run('Export', async () => {
								const z = await vm.exportNotes(format);
								download(z.name, z.bytes, 'application/zip');
								return z.missing > 0 ? `Notes saved, ${withoutPictures(z.missing)}` : 'Notes saved';
							})}><Icon name="download" size={18} />{label}</button
					>
				{/each}
				<span class="import">
					<select bind:value={notesSpace} aria-label="Space for imported notes">
						{#each s.spaces as sp (sp.id)}<option value={sp.id}>{sp.name}</option>{/each}
					</select>
					<button class="secondary" disabled={busy} onclick={() => notesInput?.click()}><Icon name="upload" size={18} />Import notes…</button>
				</span>
			</div>
			<p class="help">
				A backup is the same file the phone writes (Profile → Backup there), with the pictures of the notes: it moves everything between the
				two. Notes import from .md, .pallino and .zip files.
			</p>
			<label class="switch">
				Automatic backup
				<input class="toggle" type="checkbox" checked={s.settings.autoBackup} onchange={(e) => vm.update((x) => ({ ...x, autoBackup: e.currentTarget.checked }))} />
			</label>
			<p class="help">
				Once a day, as you use Pallino: everything but the pictures, kept in this browser, the last 7. For a mistake: for a copy elsewhere, save a backup.
			</p>
			<div class="buttons">
				<button class="secondary" disabled={busy} onclick={() => (autoBackupsShown = true)}><Icon name="history" size={18} />Automatic backups…</button>
			</div>
			<input
				bind:this={backupInput}
				type="file"
				accept=".json,.zip,application/json,application/zip"
				hidden
				onchange={(e) => {
					const f = e.currentTarget.files?.[0];
					e.currentTarget.value = '';
					if (!f) return;
					confirm = {
						title: 'Import this backup?',
						message:
							'It is added to what is here, as on the phone: its spaces and projects join yours by name, and nothing here changes or goes. What is already here is not added twice.' +
							(signedIn ? ' Signed in, what it adds goes to your Pallino Cloud account too.' : ''),
						label: 'Import',
						action: () =>
							run('Import', async () => {
								const r = await vm.importBackup(f);
								return `Added ${r.tasks} tasks and ${r.notes} notes`;
							})
					};
				}}
			/>
			<input
				bind:this={notesInput}
				type="file"
				accept={NOTE_FILES}
				multiple
				hidden
				onchange={async (e) => {
					const list = [...(e.currentTarget.files ?? [])];
					e.currentTarget.value = '';
					const space = notesSpace;
					if (list.length === 0 || !space) return;
					await run('Import', async () => {
						return `Imported ${await importNoteFiles(app, list, space)}`;
					});
				}}
			/>
			<div class="buttons">
				<button
					class="secondary"
					disabled={busy}
					onclick={() =>
						(confirm = {
							title: 'Add the demo?',
							message:
								'The demo is added to what is here, its dates counting from today; its spaces join yours by name. Your preferences stay.' +
								(signedIn ? ' Signed in, it goes to your Pallino Cloud account and your other devices too.' : ''),
							label: 'Add the demo',
							action: () =>
								run('Demo', async () => {
									const r = await vm.loadDemo();
									return `Added ${r.tasks} tasks and ${r.notes} notes`;
								})
						})}>Add the demo</button
				>
				<button
					class="secondary danger"
					disabled={busy}
					onclick={() =>
						(confirm = {
							title: 'Erase everything?',
							message: signedIn
								? 'Tasks, notes, spaces and preferences go from this browser, and it signs out of Pallino Cloud: the account and what it keeps stay, and come back if you sign in again.'
								: 'Tasks, notes, spaces and preferences go, from this browser. The phone keeps its own.',
							label: 'Erase',
							action: () => run('Erase', async () => void (await vm.erase()))
						})}>Erase everything</button
				>
			</div>
		</section>

		{#if s.storage}
			<section>
				<h2>Storage</h2>
				<dl>
					<dt>Where</dt>
					<dd>{s.storage.where}</dd>
					<dt>Kept by the browser</dt>
					<dd>
						{s.storage.persisted ? 'Yes: it is not cleared to free space' : 'Not yet'}
						{#if !s.storage.persisted}<button class="link" onclick={() => vm.askPersistence()}>Ask to keep it</button>{/if}
					</dd>
					{#if s.storage.usage != null}<dt>Used</dt>
						<dd>{(s.storage.usage / 1024 / 1024).toFixed(1)} MB</dd>{/if}
					<dt>This tab</dt>
					<dd>{s.storage.leader ? 'Holds the database' : 'Uses the database of another Pallino tab'}</dd>
					<dt>SQLite</dt>
					<dd>{s.storage.sqlite}</dd>
				</dl>
				<p class="help">
					Clearing this site's data in the browser erases what is here. Keep a backup, or sign in to Pallino Cloud. Firefox on Linux doesn't install
					web apps yet: Pallino works in a tab, or with the PWAsForFirefox extension.
				</p>
			</section>
		{/if}
		<p class="version">Pallino {__APP_VERSION__}<WhatsNewButton /></p>
	</div>
</Page>

<ContextMenu menu={photoMenu} onclose={() => (photoMenu = null)} />

{#if autoBackupsShown}
	{#await import('./AutoBackupsDialog.svelte') then { default: AutoBackupsDialog }}
		<AutoBackupsDialog
			open
			backups={vm.autoBackups}
			today={vm.today}
			onclose={() => (autoBackupsShown = false)}
			onrestore={(b) => {
				autoBackupsShown = false;
				confirm = {
					title: 'Restore this backup?',
					message:
						`${holds(b)} from ${isoDate(b.day)}, with their spaces and projects. What is in this browser now is replaced, preferences too.` +
						(signedIn ? ' Then it joins your Pallino Cloud account again: what is there comes back, and wins where both have it.' : ''),
					label: 'Restore',
					action: () => run('Restore', async () => ((await vm.restoreAutoBackup(b.day)) ? 'Backup restored' : 'That backup isn’t here any more'))
				};
			}}
		/>
	{/await}
{/if}

{#if confirm}
	<ConfirmDialog
		open
		title={confirm.title}
		message={confirm.message}
		choices={[{ label: confirm.label, danger: true, action: confirm.action }]}
		onclose={() => (confirm = null)}
	/>
{/if}

<style>
	.sections {
		display: flex;
		flex-direction: column;
		gap: 34px;
	}
	section {
		display: flex;
		flex-direction: column;
		gap: 12px;
	}
	h2 {
		margin: 0;
		font-size: 18px;
		font-weight: 600;
	}
	.links {
		list-style: none;
		margin: 0 -10px;
		padding: 0;
	}
	.links a {
		min-height: 48px;
		padding: 0 10px;
		border-radius: 14px;
		display: flex;
		align-items: center;
		gap: 14px;
		text-decoration: none;
	}
	.links a:hover {
		background: var(--chip);
	}
	.links a > :global(.ico) {
		color: var(--muted);
	}
	.links a > :global(.ico:last-child) {
		margin-left: auto;
		color: var(--faint);
	}
	.help {
		margin: 0;
		color: var(--faint);
		font-size: 13px;
		line-height: 1.45;
	}
	label {
		display: flex;
		flex-direction: column;
		gap: 6px;
		font-size: 13px;
		color: var(--muted);
	}
	/* the name of a choice that isn't one field: as a label's */
	.field {
		font-size: 13px;
		color: var(--muted);
		margin-bottom: -6px;
	}
	input:not(.toggle),
	select {
		border: 1px solid var(--line);
		background: var(--surface);
		border-radius: 9px;
		padding: 9px 12px;
		font-size: 14px;
		color: var(--text);
		outline-offset: -1px;
	}
	input:not(.toggle):focus,
	select:focus {
		border-color: var(--muted);
	}
	.version {
		margin: 0;
		display: flex;
		flex-direction: column;
		align-items: center;
		gap: 12px;
		color: var(--faint);
		font-size: 13px;
	}
	.me {
		display: flex;
		align-items: flex-end;
		gap: 18px;
	}
	.me form {
		flex: 1;
		min-width: 0;
	}
	.photo {
		width: 56px;
		height: 56px;
		padding: 0;
		border: 0;
		border-radius: 50%;
		background: var(--accent);
		color: var(--on-accent);
		font-size: 22px;
		font-weight: 700;
		display: grid;
		place-items: center;
		flex: none;
	}
	.name-form,
	.row3 {
		display: grid;
		gap: 12px;
	}
	.name-form {
		grid-template-columns: repeat(2, minmax(0, 1fr)) auto;
		align-items: end;
	}
	.name-form button {
		justify-content: center;
	}
	.name-form button:enabled {
		background: var(--accent);
		border-color: var(--accent);
		color: var(--on-accent);
	}
	.name-form button:disabled {
		opacity: 0.55;
	}
	.row3 {
		grid-template-columns: repeat(3, minmax(0, 1fr));
	}
	.switch {
		flex-direction: row;
		align-items: center;
		justify-content: space-between;
		gap: 16px;
		min-height: 40px;
		color: var(--text);
		font-size: 14.5px;
		cursor: pointer;
	}
	.themes {
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(112px, 1fr));
		gap: 10px;
		margin-bottom: 4px;
	}
	.theme {
		display: flex;
		flex-direction: column;
		gap: 6px;
		padding: 6px 6px 8px;
		border: 1px solid var(--line);
		border-radius: 11px;
		background: var(--surface);
		color: var(--text);
		font: inherit;
		font-weight: 550;
		cursor: pointer;
	}
	.theme[aria-checked='true'] {
		border-color: var(--accent);
		box-shadow: 0 0 0 1px var(--accent);
	}
	.theme .preview {
		display: flex;
		flex-direction: column;
		height: 70px;
		border-radius: 7px;
		overflow: hidden;
		background: var(--p-surface);
		border: 1px solid color-mix(in srgb, var(--p-text) 12%, transparent);
	}
	.p-head {
		height: 18px;
		background: var(--p-header);
	}
	.p-body {
		flex: 1;
		display: flex;
		flex-direction: column;
		gap: 5px;
		padding: 7px 8px;
	}
	.p-line {
		height: 5px;
		width: 80%;
		border-radius: 3px;
		background: var(--p-text);
		opacity: 0.85;
	}
	.p-line.short {
		width: 55%;
		opacity: 0.5;
	}
	.p-row {
		display: flex;
		align-items: center;
		gap: 6px;
		margin-top: auto;
	}
	.p-chip {
		width: 34px;
		height: 12px;
		border-radius: 5px;
		background: var(--p-chip);
	}
	.p-dot {
		width: 12px;
		height: 12px;
		border-radius: 50%;
		background: var(--p-accent);
	}
	.theme-name {
		font-size: 13px;
	}
	.seg {
		display: flex;
		gap: 6px;
		flex-wrap: wrap;
	}
	.seg button {
		border: 1px solid var(--line);
		background: var(--surface);
		border-radius: 8px;
		padding: 7px 13px;
		font-size: 13px;
		font-weight: 550;
	}
	.seg button:hover {
		background: var(--chip);
	}
	.seg button[aria-checked='true'] {
		background: var(--accent);
		border-color: var(--accent);
		color: var(--on-accent);
	}
	.buttons {
		display: flex;
		flex-wrap: wrap;
		gap: 8px;
		align-items: center;
	}
	.import {
		display: flex;
		gap: 6px;
		align-items: center;
	}
	.secondary {
		height: 37px;
		padding: 0 13px;
		border-radius: 8px;
		border: 1px solid var(--line);
		background: var(--surface);
		display: inline-flex;
		align-items: center;
		gap: 7px;
		font-weight: 560;
		font-size: 13px;
		text-decoration: none;
		color: var(--text);
	}
	.secondary:hover {
		background: var(--chip);
	}
	.danger {
		color: var(--danger);
	}
	dl {
		display: grid;
		grid-template-columns: max-content 1fr;
		gap: 6px 16px;
		margin: 0;
		font-size: 14px;
	}
	dt {
		color: var(--faint);
	}
	dd {
		margin: 0;
		min-width: 0;
		overflow-wrap: anywhere;
	}
	.link {
		border: 0;
		background: none;
		text-decoration: underline;
		color: var(--muted);
		padding: 0 0 0 8px;
	}
	@media (max-width: 700px) {
		input:not(.toggle),
		select {
			min-height: 44px;
			font-size: 16px;
		}
		.buttons .secondary {
			flex: 1 1 100%;
			justify-content: flex-start;
			height: 44px;
		}
		.import {
			flex: 1 1 100%;
			flex-wrap: wrap;
		}
		.import select {
			flex: 1;
		}
		.row3,
		.name-form {
			grid-template-columns: minmax(0, 1fr);
		}
		/* beside the first name, under what it is called */
		.me {
			align-items: flex-start;
		}
		.photo {
			margin-top: 20px;
		}
	}
</style>
