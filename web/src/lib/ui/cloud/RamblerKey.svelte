<script lang="ts">
	import { errorText } from '$lib/data/account/CloudAccount';
	import type { AiKey, AiService } from '$lib/data/keys/AiKey';
	import { AI_SERVICES, aiKeyLine, aiKeyProblem, serviceName } from '$lib/logic/keys/aiKey';
	import ConfirmDialog from '$lib/ui/components/ConfirmDialog.svelte';
	import { shell } from '$lib/ui/context';

	/**
	 * The key of an AI service that Rambler uses on Pallino Cloud (cloud/docs/API.md, «Rambler»): given with the password,
	 * replaced and removed. Before it is given, it says who could read it and where the texts go.
	 */
	const { app, toast } = shell();

	/** undefined while it isn't known. */
	let saved = $state<AiKey | null | undefined>(undefined);
	let unread = $state<string | null>(null);
	let editing = $state(false);
	let removing = $state(false);

	let service = $state<AiService>('google');
	let key = $state('');
	let password = $state('');
	let working = $state(false);
	let problem = $state<string | null>(null);

	const info = $derived(AI_SERVICES.find((s) => s.id === service)!);
	const canSave = $derived(!working && key.trim() !== '' && password !== '');

	async function load() {
		unread = null;
		const r = await app.cloud.aiKey();
		if (r.ok) saved = r.value;
		else unread = errorText(r.error);
	}
	void load();

	function edit() {
		service = saved?.service ?? 'google';
		problem = null;
		editing = true;
	}

	/** The key is in this page only while it is being given. */
	function close() {
		key = '';
		password = '';
		editing = false;
	}

	async function save(e: SubmitEvent) {
		e.preventDefault();
		if (!canSave) return;
		working = true;
		problem = null;
		const r = await app.cloud.saveAiKey(service, key, password);
		working = false;
		if (r.ok) {
			saved = r.value;
			close();
			toast('AI key saved');
			return;
		}
		problem = aiKeyProblem(r.error, service);
		if (r.error.kind === 'wrongCredentials') password = '';
	}

	async function remove() {
		const r = await app.cloud.removeAiKey();
		const gone = r.ok || (r.error.kind === 'rejected' && r.error.status === 404);
		if (gone) saved = null;
		toast(gone ? 'AI key removed' : errorText(r.error));
	}
</script>

<section aria-labelledby="rambler-title">
	<h2 id="rambler-title">Rambler</h2>
	<p>A program can send Pallino a text, “tomorrow at 3 the bike to the shop”, and get its tasks back, to save the ones you want. An AI reads it, with a key of yours.</p>
	{#if editing}
		<form onsubmit={save}>
			<label
				>AI service<select bind:value={service} onchange={() => (problem = null)}>
					{#each AI_SERVICES as s (s.id)}<option value={s.id}>{s.name}</option>{/each}
				</select></label
			>
			<ul class="notes">
				<li>
					Make a key only for Pallino, <strong>with a spending limit</strong>, on <a href={info.keysPage} target="_blank" rel="noreferrer">{new URL(info.keysPage).host}</a>. {info.note}
				</li>
				<li>It is encrypted on the server and never shown again, but the server has to use it: <strong>whoever runs the server could read it</strong>.</li>
				<li>{info.name} gets the texts, and the names of the spaces, projects and people that the program can see. Never your notes and tasks.</li>
				<li>The keys in the app on your phone are others, and stay there.</li>
			</ul>
			<label>AI key<input type="password" autocomplete="off" spellcheck="false" bind:value={key} oninput={() => (problem = null)} /></label>
			<label>Your Pallino password<input type="password" autocomplete="current-password" bind:value={password} oninput={() => (problem = null)} /></label>
			{#if problem}<p class="error" role="alert">{problem}</p>{/if}
			<div class="buttons end">
				<button type="button" onclick={close}>Cancel</button>
				<button class="primary" disabled={!canSave}>{working ? `Asking ${info.name}…` : 'Save the AI key'}</button>
			</div>
		</form>
	{:else if unread}
		<p class="error" role="alert">{unread}</p>
		<div class="buttons"><button onclick={load}>Try again</button></div>
	{:else if saved}
		<p class="help">{aiKeyLine(saved)}. Each API key uses it only if you turn on <em>Use Rambler</em> there.</p>
		<div class="buttons">
			<button onclick={edit}>Replace the AI key…</button>
			<button class="danger" onclick={() => (removing = true)}>Remove…</button>
		</div>
	{:else if saved === null}
		<div class="buttons"><button onclick={edit}>Add an AI key…</button></div>
	{/if}
</section>

<ConfirmDialog
	open={removing}
	title="Remove the AI key?"
	message={`The programs that use Rambler are refused until there is another. The key still works at ${saved ? serviceName(saved.service) : 'its service'}: delete it there too if you don’t need it.`}
	choices={[{ label: 'Remove', danger: true, action: () => void remove() }]}
	onclose={() => (removing = false)}
/>

<style>
	section,
	form {
		display: flex;
		flex-direction: column;
		gap: 12px;
	}
	section {
		border-top: 1px solid var(--line);
		padding-top: 20px;
		margin-top: 10px;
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
	.notes {
		margin: 0;
		padding: 12px 14px 12px 32px;
		border: 1px solid var(--line);
		border-radius: 14px;
		display: flex;
		flex-direction: column;
		gap: 6px;
		font-size: 14px;
	}
	label {
		display: flex;
		flex-direction: column;
		gap: 6px;
		font-size: 13px;
		color: var(--faint);
	}
	input,
	select {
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
	}
	.buttons.end {
		justify-content: flex-end;
	}
	button {
		height: 42px;
		padding: 0 16px;
		border-radius: 999px;
		border: 1px solid var(--line);
		background: var(--surface);
		font-weight: 500;
		font-size: 15px;
		color: var(--text);
		cursor: pointer;
	}
	button:hover {
		background: var(--chip);
	}
	button.primary {
		background: var(--accent);
		border-color: var(--accent);
		color: var(--on-accent);
	}
	button:disabled {
		opacity: 0.5;
		cursor: default;
	}
	button.danger,
	.error {
		color: var(--danger);
	}
	.error {
		font-size: 14px;
	}
</style>
