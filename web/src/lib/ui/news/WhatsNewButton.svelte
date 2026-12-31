<script lang="ts">
	import Icon from '$lib/ui/components/Icon.svelte';
	import { shell } from '$lib/ui/context';

	/** What opens What's new, where the version is said. */
	const { openNews } = shell();
</script>

<button onclick={openNews}><Icon name="sparkle" size={18} />What’s new</button>

<style>
	button {
		height: 48px;
		padding: 0 22px;
		border: 0;
		border-radius: 999px;
		background: var(--neutral-container);
		color: var(--text);
		font-size: 15px;
		font-weight: 500;
		display: inline-flex;
		align-items: center;
		gap: 8px;
	}
</style>
