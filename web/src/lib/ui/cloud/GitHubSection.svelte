<script lang="ts">
	import { onDestroy } from 'svelte';
	import { errorText, type CloudResult } from '$lib/data/account/CloudAccount';
	import type { GitHubConnection, GitHubPlace } from '$lib/data/github/GitHubConnection';
	import type { SharedSpace } from '$lib/data/sync/local/SqliteSyncStore';
	import { gitHubProblemText, gitHubSpaces, gitHubStatusText } from '$lib/logic/github/gitHubText';
	import ConfirmDialog from '$lib/ui/components/ConfirmDialog.svelte';
	import Icon from '$lib/ui/components/Icon.svelte';
	import { shell } from '$lib/ui/context';

	/**
	 * The GitHub issues assigned to the user, as tasks (the app's ui/github/GitHubSection.kt): connecting with a code typed
	 * on GitHub, where new issues go, disconnecting. The server does the rest, and the tasks come with the sync.
	 */
	const { app, toast, vm: frame } = shell();

	let loading = $state(true);
	let working = $state(false);
	let connection = $state.raw<GitHubConnection | null>(null);
	let problem = $state<string | null>(null);
	/** Nothing is known of the connection: there is only trying again. */
	let unread = $state(false);
	let disconnecting = $state(false);
	/** Until when the page asks again how a round goes, and what the last one before it said. */
	let round = $state.raw<{ until: number; before: string | null; troubled: boolean } | null>(null);
	let now = $state(new Date());
	let shared = $state.raw<SharedSpace[]>([]);
	onDestroy(app.cloud.observeSharing().subscribe((s) => (shared = s)));
	/** How many things the user has asked for: what the server said before the last one is not shown after it. */
	let asked = 0;
	let alive = true;
	onDestroy(() => (alive = false));

	/** Chosen here, and not sent yet: only before connecting. */
	let chosen = $state.raw<GitHubPlace | null>(null);

	const spaces = $derived(gitHubSpaces(frame.pool.spaces, shared));
	const connected = $derived(connection?.state === 'active');
	const waiting = $derived(connection?.state === 'pending' && connection.code != null);
	const place = $derived<GitHubPlace | null>(connected ? connection!.place : (chosen ?? connection?.place ?? (spaces[0] ? { space: spaces[0].id, project: null } : null)));
	const projects = $derived(frame.pool.projects.filter((p) => p.space === place?.space));
	const trouble = $derived(problem ?? (connection ? gitHubProblemText(connection) : null));

	function problemOf(r: CloudResult<unknown>): string | null {
		if (r.ok) return null;
		if (r.error.kind === 'rejected') {
			if (r.error.code === 'space_shared') return 'Issues go only to a space with nobody else in it.';
			if (r.error.code === 'github_unavailable') return 'GitHub doesn’t answer: try again in a while.';
			if (r.error.status === 404) return 'That space isn’t on the account any more.';
		}
		return errorText(r.error);
	}

	/** Shows what the server answered; [quietly], a call that didn't work leaves what is shown. */
	function show(r: CloudResult<GitHubConnection | null>, quietly = false) {
		if (!alive) return;
		now = new Date();
		if (!r.ok) {
			if (!quietly) problem = problemOf(r);
			return;
		}
		const was = connection;
		connection = r.value;
		unread = false;
		problem = null;
		if (r.value?.state !== 'active') return;
		if (was?.state === 'pending') toast(r.value.login ? `Connected to GitHub as @${r.value.login}` : 'Connected to GitHub');
		if (r.value.syncedAt == null && r.value.problem == null) round ??= { until: Date.now() + 60_000, before: null, troubled: false };
		if (round && (r.value.syncedAt !== round.before || (r.value.problem != null && !round.troubled) || Date.now() > round.until)) round = null;
	}

	async function load() {
		loading = true;
		const r = await app.cloud.gitHub();
		unread = !r.ok;
		show(r);
		loading = false;
	}
	void load();

	// while a code waits, and while a round goes, the server is asked how it went
	const asking = $derived(waiting || round != null);
	$effect(() => {
		if (!asking) return;
		let busy = false;
		const timer = setInterval(async () => {
			if (busy || working || document.visibilityState !== 'visible') return;
			busy = true;
			const mine = asked;
			const r = await app.cloud.gitHub();
			if (mine === asked) show(r, true);
			busy = false;
		}, 3_000);
		return () => clearInterval(timer);
	});
	$effect(() => {
		const timer = setInterval(() => (now = new Date()), 30_000);
		return () => clearInterval(timer);
	});

	/** Back from GitHub: the code may have been typed, or the repositories chosen. */
	async function back() {
		if (document.visibilityState !== 'visible' || working) return;
		if (waiting) show(await app.cloud.gitHub(), true);
		else if (connected && !connection!.installed) await look(true);
	}

	async function run(call: () => Promise<CloudResult<unknown>>): Promise<boolean> {
		asked++;
		working = true;
		problem = null;
		const r = await call();
		working = false;
		if (!r.ok) problem = problemOf(r);
		return r.ok;
	}

	async function look(quietly = false) {
		const before = connection?.syncedAt ?? null;
		const troubled = connection?.problem != null;
		const r = await app.cloud.syncGitHub();
		// after one that didn't work, another that doesn't can't be told from it: it isn't waited for as long
		if (r.ok) round = { until: Date.now() + (troubled ? 15_000 : 60_000), before, troubled };
		else if (!quietly) problem = problemOf(r);
	}

	async function connect() {
		const to = place;
		if (!to) return;
		await run(async () => {
			const r = await app.cloud.connectGitHub(to);
			show(r);
			return r;
		});
	}

	/** Before connecting it is only chosen; after, it is where new issues go from now on. */
	async function choose(to: GitHubPlace) {
		if (!connected) {
			chosen = to;
			return;
		}
		await run(async () => {
			const r = await app.cloud.moveGitHub(to);
			show(r);
			return r;
		});
	}

	async function disconnect() {
		const cancelled = waiting;
		if (!(await run(() => app.cloud.disconnectGitHub()))) return;
		connection = null;
		round = null;
		if (!cancelled) toast('GitHub disconnected');
	}

	async function copy(code: string) {
		try {
			await navigator.clipboard.writeText(code);
			toast('Copied');
		} catch {
			toast('Select the code and copy it');
		}
	}
</script>

<svelte:document onvisibilitychange={back} />

{#snippet destination()}
	<div class="place">
		<label
			>New issues go to<select
				disabled={working}
				value={place?.space ?? ''}
				onchange={(e) => e.currentTarget.value && void choose({ space: e.currentTarget.value, project: null })}
			>
				{#if !place}<option value="">{connection?.elsewhere ? 'A space not on this computer' : 'Choose a space'}</option>{/if}
				<!-- where they go already, whatever has happened to it since -->
				{#each frame.pool.spaces.filter((s) => s.id === place?.space || spaces.includes(s)) as s (s.id)}<option value={s.id}>{s.name}</option>{/each}
			</select></label
		>
		{#if place && projects.length > 0}
			<label
				>Project<select disabled={working} value={place.project ?? ''} onchange={(e) => void choose({ space: place.space, project: e.currentTarget.value || null })}>
					<option value="">None</option>
					{#each projects as p (p.id)}<option value={p.id}>{p.name}</option>{/each}
				</select></label
			>
		{/if}
	</div>
{/snippet}

<section aria-labelledby="github">
	<h2 id="github">GitHub</h2>
	{#if loading}
		<p class="help">Loading…</p>
	{:else if unread}
		<p class="error" role="alert">{problem}</p>
		<div class="buttons"><button class="secondary" onclick={load}>Try again</button></div>
	{:else if waiting && connection?.code}
		<p>Type this code on GitHub to connect your account:</p>
		<code aria-label="The code for GitHub">{connection.code.text}</code>
		{#if trouble}<p class="error" role="alert">{trouble}</p>{/if}
		<div class="buttons">
			<a class="primary" href={connection.code.url} target="_blank" rel="noopener noreferrer">Open GitHub</a>
			<button class="secondary" onclick={() => copy(connection!.code!.text)}><Icon name="copy" size={18} />Copy</button>
			<button class="secondary" disabled={working} onclick={disconnect}>Cancel</button>
		</div>
		<p class="help" role="status">Waiting for GitHub…</p>
	{:else if connected && connection}
		<p role="status">
			<strong>{connection.login ? `Connected as @${connection.login}` : 'Connected'}</strong><br />
			<span class="help">{round ? 'Looking at your issues…' : gitHubStatusText(connection, now)}</span>
		</p>
		{#if trouble}<p class="error" role="alert">{trouble}</p>{/if}
		{#if !connection.installed}
			<p>One step is left: choose on GitHub the repositories whose issues can come here.</p>
			<div class="buttons"><a class="primary" href={connection.installUrl} target="_blank" rel="noopener noreferrer">Choose repositories</a></div>
		{/if}
		{#if !connection.place && !connection.elsewhere}
			<p class="error" role="alert">New issues have nowhere to go: they need a space with nobody else in it.</p>
		{/if}
		{@render destination()}
		<div class="buttons">
			<button class="secondary" disabled={working || round != null} onclick={() => look()}>Look now</button>
			{#if connection.installed}<a class="secondary" href={connection.installUrl} target="_blank" rel="noopener noreferrer">Repositories</a>{/if}
			<button class="secondary danger" disabled={working} onclick={() => (disconnecting = true)}>Disconnect…</button>
		</div>
	{:else}
		<p>The open issues assigned to you become tasks. Complete one and its issue is closed; close the issue and the task is done. Dates and priorities stay in Pallino.</p>
		{#if trouble}<p class="error" role="alert">{trouble}</p>{/if}
		{#if spaces.length === 0}
			<p class="help">Issues go to a space on your account with nobody else in it, and there is none yet.</p>
		{:else}
			{@render destination()}
			<div class="buttons">
				<button class="primary" disabled={working} onclick={connect}>{connection ? 'Connect again' : 'Connect GitHub'}</button>
			</div>
		{/if}
	{/if}
</section>

{#if disconnecting}
	<ConfirmDialog
		open
		title="Disconnect GitHub?"
		message="Your tasks stay, and no longer follow their issues. Nothing changes on GitHub."
		choices={[{ label: 'Disconnect', danger: true, action: () => void disconnect() }]}
		onclose={() => (disconnecting = false)}
	/>
{/if}

<style>
	section {
		display: flex;
		flex-direction: column;
		gap: 14px;
	}
	h2 {
		margin: 0;
		font-size: 22px;
	}
	p {
		margin: 0;
	}
	.help {
		color: var(--faint);
		font-size: 14px;
	}
	.error {
		color: var(--danger);
		font-size: 14px;
	}
	code {
		align-self: flex-start;
		padding: 12px 18px;
		border-radius: 12px;
		background: var(--chip);
		font-size: 24px;
		letter-spacing: 0.08em;
		user-select: all;
	}
	.place {
		display: flex;
		flex-wrap: wrap;
		gap: 12px;
	}
	label {
		flex: 1 1 180px;
		min-width: 0;
		display: flex;
		flex-direction: column;
		gap: 6px;
		font-size: 13px;
		color: var(--faint);
	}
	select {
		width: 100%;
		border: 1px solid transparent;
		background: var(--chip);
		border-radius: 12px;
		padding: 10px 14px;
		font-size: 15px;
		color: var(--text);
	}
	.buttons {
		display: flex;
		flex-wrap: wrap;
		gap: 8px;
		align-items: center;
	}
	.secondary,
	.primary {
		height: 42px;
		padding: 0 16px;
		border-radius: 999px;
		border: 1px solid var(--line);
		background: var(--surface);
		display: inline-flex;
		align-items: center;
		gap: 8px;
		font-weight: 500;
		font-size: 15px;
		color: var(--text);
		text-decoration: none;
		cursor: pointer;
	}
	.secondary:hover {
		background: var(--chip);
	}
	.primary {
		background: var(--accent);
		border-color: var(--accent);
		color: var(--on-accent);
	}
	button:disabled {
		opacity: 0.5;
		cursor: default;
	}
	.danger {
		color: var(--danger);
	}
</style>
