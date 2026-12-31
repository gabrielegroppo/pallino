<script lang="ts">
	import { shell } from '$lib/ui/context';
	import { profilePhoto } from './profilePhoto.svelte';

	/** What the user's circle has in it, wherever it is: their photo, or their initials. */
	const { vm } = shell();
</script>

{#if profilePhoto.url}<img src={profilePhoto.url} alt="" />{:else}{vm.initials}{/if}

<style>
	img {
		display: block;
		width: 100%;
		height: 100%;
		border-radius: 50%;
		object-fit: cover;
	}
</style>
