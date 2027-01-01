<script lang="ts">
	/** Said before your things go to [space], which [others] are in too: what was only yours would be theirs (SpaceConflictDialog.kt). */
	let { space, others }: { space: string; others: string[] } = $props();
	const who = $derived(others.length > 2 ? `${others.length} other people` : others.join(' and '));
</script>

{#if others.length > 0}
	<p>“{space}” is shared: {who} would see everything you move there.</p>
{/if}

<style>
	p {
		margin: 12px 0 0;
		color: var(--danger);
		font-size: 15px;
		overflow-wrap: anywhere;
	}
</style>
