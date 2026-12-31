<script lang="ts">
	import Dialog from '$lib/ui/components/Dialog.svelte';
	import type { SpaceConflictUiState } from './SpaceConflictViewModel.svelte';

	/**
	 * Two spaces made apart have one name (SpaceConflictDialog.kt). Nothing has mixed, and both stay as they are until there
	 * is an answer: a click outside, or Esc, only puts it off until Pallino is opened again.
	 */
	let {
		asked,
		busy,
		onanswer,
		onclose
	}: { asked: SpaceConflictUiState | null; busy: boolean; onanswer: (merge: boolean) => void; onclose: () => void } = $props();
	const c = $derived(asked?.conflict);
	const names = (all: string[]) => (all.length > 2 ? `${all.length} other people` : all.join(' and '));
</script>

<Dialog open={c != null} label={c ? `Two spaces called “${c.keptName}”` : ''} {onclose} width={480} calm>
	{#if c}
		<div class="box">
			<h2>Two spaces called “{c.keptName}”</h2>
			<p>
				They were made apart, so they are different spaces, and the second is now called “{c.renamedName}”. Keep both, or merge them: what is in
				“{c.renamedName}” moves to “{c.keptName}”.
			</p>
			{#if asked && asked.moves.length > 0}
				<p id="space-moves">If you merge:</p>
				<ul aria-labelledby="space-moves">
					{#each asked.moves as m (m.project)}
						<li>{c.renamedName}.{m.project} {m.joins ? `joins ${c.keptName}.${m.joins}` : `moves to ${c.keptName}.${m.project}`}</li>
					{/each}
				</ul>
			{/if}
			{#if asked && asked.others.length > 0}
				<!-- the phone doesn't say it: what was only yours would be theirs too -->
				<p class="warning">“{c.keptName}” is shared: {names(asked.others)} would see everything you move there.</p>
			{/if}
			<div class="choices">
				<button class="other" disabled={busy} onclick={() => onanswer(false)}>Keep both</button>
				<button disabled={busy} onclick={() => onanswer(true)}>Merge</button>
			</div>
		</div>
	{/if}
</Dialog>

<style>
	.box {
		padding: 24px 28px;
	}
	h2 {
		margin: 0 0 8px;
		font-size: 21px;
		overflow-wrap: anywhere;
	}
	p,
	li {
		color: var(--muted);
		font-size: 15px;
		overflow-wrap: anywhere;
	}
	p {
		margin: 0;
	}
	#space-moves {
		margin-top: 12px;
	}
	.warning {
		margin-top: 12px;
		color: var(--danger);
	}
	ul {
		margin: 4px 0 0;
		padding: 0 0 0 18px;
	}
	.choices {
		display: flex;
		justify-content: flex-end;
		gap: 8px;
		margin-top: 18px;
	}
	button {
		min-height: 42px;
		padding: 0 18px;
		border: 0;
		border-radius: 999px;
		background: var(--accent);
		color: var(--on-accent);
		font-weight: 500;
		font-size: 15px;
	}
	.other {
		background: var(--chip);
		color: var(--text);
	}
</style>
