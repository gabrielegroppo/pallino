<script lang="ts">
	import type { AutoBackup, AutoBackupRepository } from '$lib/data/transfer/AutoBackups';
	import { isoDate, type LocalDate } from '$lib/logic/time';
	import ConfirmDialog from '$lib/ui/components/ConfirmDialog.svelte';
	import Dialog from '$lib/ui/components/Dialog.svelte';
	import { backupDayLabel, holds } from './autoBackupWords';

	/** The automatic backups of this browser, newest first (AutoBackupsDialog.kt); [onrestore] gets the one picked. */
	let {
		open,
		backups,
		today,
		onrestore,
		onclose
	}: { open: boolean; backups: AutoBackupRepository; today: LocalDate; onrestore: (b: AutoBackup) => void; onclose: () => void } = $props();

	let list = $state.raw<AutoBackup[] | null>(null);
	let deleting = $state(false);
	$effect(() => {
		if (open) void backups.list().then((l) => (list = l));
	});
</script>

<Dialog {open} label="Automatic backups" {onclose} width={440} calm>
	<div class="box">
		<h2>Automatic backups</h2>
		{#if list?.length === 0}
			<p>None yet. With Automatic backup on, one is made each day you open Pallino; the last 7 stay.</p>
		{:else if list}
			<p>Restoring one replaces what is in this browser now.</p>
			<ul>
				{#each list as b (b.day)}
					<li>
						<span><b><time datetime={isoDate(b.day)}>{backupDayLabel(b.day, today)}</time></b><small>{holds(b, ' · ')}</small></span>
						<button class="quiet" aria-label={`Restore the backup of ${backupDayLabel(b.day, today)}`} onclick={() => onrestore(b)}>Restore</button>
					</li>
				{/each}
			</ul>
		{/if}
		<div class="choices">
			{#if list?.length}<button class="quiet danger" onclick={() => (deleting = true)}>Delete all</button>{/if}
			<button onclick={onclose}>Close</button>
		</div>
	</div>
</Dialog>
{#if deleting}
	<ConfirmDialog
		open
		title="Delete the automatic backups?"
		message={`The ${list?.length} in this browser go. With Automatic backup on, a new one is made the next time Pallino opens.`}
		choices={[{ label: 'Delete', danger: true, action: () => void backups.deleteAll().then(() => (list = [])) }]}
		onclose={() => (deleting = false)}
	/>
{/if}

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
	}
	ul {
		margin: 12px 0 0;
		padding: 0;
		list-style: none;
	}
	li {
		display: flex;
		align-items: center;
		gap: 12px;
		min-height: 56px;
	}
	li span {
		flex: 1;
		min-width: 0;
		display: flex;
		flex-direction: column;
	}
	b {
		font-size: 15.5px;
		font-weight: 500;
	}
	small {
		color: var(--muted);
		font-size: 13.5px;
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
	.quiet {
		background: var(--chip);
		color: var(--text);
	}
	.danger {
		margin-right: auto;
		background: transparent;
		color: var(--danger);
	}
</style>
