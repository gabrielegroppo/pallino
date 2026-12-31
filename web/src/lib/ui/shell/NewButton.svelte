<script lang="ts">
	import Icon from '$lib/ui/components/Icon.svelte';
	import { shell } from '$lib/ui/context';
	import type { Section } from '$lib/ui/navigation';

	/** A phone's + (PoolLineBar.kt, NewButton), over the bar, the one thing that adds: a new one of what the page is of. Round for a task, squared for a note. */
	let { section }: { section: Section } = $props();
	const { openAdd } = shell();
</script>

<button class="round-new" class:note={section === 'notes'} aria-label={section === 'notes' ? 'New note' : 'New task'} onclick={() => openAdd()}>
	<Icon name="plus" size={24} strokeWidth={2.2} />
</button>

<style>
	.round-new {
		position: absolute;
		right: 12px;
		bottom: calc(84px + var(--safe-bottom));
		z-index: 5;
		width: 56px;
		height: 56px;
		border: 0;
		border-radius: 50%;
		background: var(--accent);
		color: var(--on-accent);
		box-shadow: var(--shadow-bar);
		display: grid;
		place-items: center;
	}
	/* what makes a note is squared, as a sheet of paper */
	.note {
		border-radius: 8px;
	}
</style>
