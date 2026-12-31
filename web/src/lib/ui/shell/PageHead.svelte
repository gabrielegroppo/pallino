<script lang="ts">
	import type { Snippet } from 'svelte';
	import type { Space } from '$lib/data/spaces/Space';

	/**
	 * The top of a list on a phone (PageHead.kt): its [name], and under it what is [said] of it. Of the [space] chosen there
	 * is only the colour behind (ListTop), and its name read aloud. [end] is what the page has at the right.
	 */
	let { name, space, said, end }: { name: string; space: Space | null; said: string; end?: Snippet } = $props();
</script>

<header>
	<div>
		<h1>{name}</h1>
		<p>{#if space}<span class="visually-hidden">{space.name}, </span>{/if}{said}</p>
	</div>
	{@render end?.()}
</header>

<style>
	header {
		display: flex;
		gap: 12px;
		padding: 14px 10px 14px 24px;
	}
	div {
		flex: 1;
		min-width: 0;
	}
	h1,
	p {
		margin: 0;
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}
	h1 {
		font-size: 22px;
		line-height: 30px;
		font-weight: 700;
	}
	p {
		position: relative;
		padding-top: 2px;
		font-size: 15px;
		line-height: 24px;
		color: var(--muted);
	}
</style>
