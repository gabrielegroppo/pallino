<script lang="ts">
	import type { TaskConflict } from '$lib/data/tasks/TaskConflict';
	import Dialog from '$lib/ui/components/Dialog.svelte';
	import type { LocalDate } from '$lib/logic/time';
	import { conflictAnswers, conflictStory, partLabel } from './conflictWords';

	/**
	 * Two people changed the same thing: what it was, what each put, and which stays. Nothing is lost by closing it: the
	 * other's value stays in the task, this one waits. [others]: how many more there are after it.
	 */
	let {
		conflict: c,
		others,
		today,
		busy,
		onsettle,
		onedit,
		onclose
	}: {
		conflict: TaskConflict | null;
		others: number;
		today: LocalDate;
		busy: boolean;
		onsettle: (c: TaskConflict, mine: boolean) => void;
		/** The task open, to write something else. */
		onedit: (c: TaskConflict) => void;
		onclose: () => void;
	} = $props();
</script>

<Dialog open={c != null} label="Conflicting change" {onclose} width={480} calm>
	{#if c}
		{@const answers = conflictAnswers(c)}
		{@const field = c.kind !== 'deleted' && c.kind !== 'gone'}
		<div class="box">
			<h2>Conflicting change</h2>
			<p>{conflictStory(c)}</p>
			{#if field}
				<dl>
					<div><dt>Before</dt><dd>{partLabel(c, c.base, today)}</dd></div>
					<div class="mine"><dt>Yours</dt><dd>{partLabel(c, c.mine, today)}</dd></div>
					<div><dt>{c.by ? `${c.by}’s` : 'Theirs'}</dt><dd>{partLabel(c, c.theirs, today)}</dd></div>
				</dl>
				<p class="now">Until you choose, the task has {c.by ? `${c.by}’s` : 'theirs'}.</p>
			{/if}
			<div class="choices">
				{#if others > 0}<span class="more">{others} more after this</span>{/if}
				{#if field}<button class="ghost" disabled={busy} onclick={() => onedit(c)}>Edit</button>{:else}<button class="ghost" onclick={onclose}>Not now</button>{/if}
				<button class="other" disabled={busy} onclick={() => onsettle(c, false)}>{answers.theirs}</button>
				<button class:danger={c.kind === 'deleted'} disabled={busy} onclick={() => onsettle(c, true)}>{answers.mine}</button>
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
	}
	p {
		margin: 0;
		color: var(--muted);
		font-size: 15px;
		overflow-wrap: anywhere;
	}
	dl {
		margin: 16px 0 12px;
		display: flex;
		flex-direction: column;
		gap: 6px;
	}
	dl div {
		display: grid;
		grid-template-columns: minmax(72px, 28%) minmax(0, 1fr);
		gap: 12px;
		padding: 10px 14px;
		border-radius: 14px;
		background: var(--chip);
		font-size: 15px;
	}
	dt {
		color: var(--muted);
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}
	dd {
		margin: 0;
		overflow-wrap: anywhere;
	}
	.mine dd {
		font-weight: 600;
	}
	.now {
		font-size: 13.5px;
	}
	.choices {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		justify-content: flex-end;
		gap: 8px;
		margin-top: 18px;
	}
	.more {
		margin-right: auto;
		color: var(--muted);
		font-size: 13.5px;
	}
	button {
		min-height: 42px;
		padding: 0 18px;
		border-radius: 999px;
		border: 0;
		font-weight: 500;
		font-size: 15px;
		background: var(--accent);
		color: var(--on-accent);
	}
	.ghost {
		background: transparent;
		color: var(--muted);
	}
	.other {
		background: var(--chip);
		color: var(--text);
	}
	.danger {
		background: var(--danger);
		color: #fff;
	}
</style>
