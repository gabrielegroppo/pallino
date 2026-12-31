<script lang="ts">
	import Icon from '$lib/ui/components/Icon.svelte';
	import { shell } from '$lib/ui/context';
	import { placeHref, type Section } from '$lib/ui/navigation';
	import SpaceButton from './SpaceButton.svelte';

	/**
	 * What floats at the bottom of a phone's lists (PoolNavBar.kt): the two places, between the space shown and the search,
	 * which is no place as it looks in both. A tap on the place one is in goes back to its top.
	 */
	let { section }: { section: Section } = $props();
	const { vm, openSearch } = shell();

	const PLACES = [
		{ id: 'tasks', label: 'Tasks', icon: 'listCheck' },
		{ id: 'notes', label: 'Notes', icon: 'noteDoc' }
	] as const;

	function onclick(e: MouseEvent, id: Section) {
		if (section !== id) return;
		e.preventDefault();
		document.querySelector('[data-page-scroll]')?.scrollTo({ top: 0, behavior: 'smooth' });
	}
</script>

<div class="bottom">
	{#if !vm.loaded || vm.pool.spaces.length > 1}<SpaceButton {section} />{/if}
	<nav aria-label="Main">
		{#each PLACES as p (p.id)}
			<a href={placeHref(p.id, vm.place)} aria-current={section === p.id ? 'page' : undefined} onclick={(e) => onclick(e, p.id)}><Icon name={p.icon} size={20} strokeWidth={2.2} />{p.label}</a>
		{/each}
		<span class="mark" class:second={section === 'notes'}></span>
	</nav>
	<button aria-label="Search" onclick={openSearch}><Icon name="lens" size={24} strokeWidth={2.2} /></button>
</div>

<style>
	.bottom {
		position: absolute;
		inset: auto 0 0;
		z-index: 4;
		padding: 10px 12px calc(10px + var(--safe-bottom));
		display: flex;
		align-items: center;
		gap: 8px;
		/* the page goes away under it, instead of being cut */
		background: linear-gradient(transparent, color-mix(in srgb, var(--surface) 92%, transparent) 55%, var(--surface));
	}
	nav,
	button {
		background: var(--elevated);
		border: 1px solid var(--line);
		box-shadow: var(--shadow-bar);
	}
	nav {
		position: relative;
		flex: 1;
		min-width: 0;
		height: 56px;
		padding: 3px;
		border-radius: 28px;
		display: grid;
		grid-template-columns: 1fr 1fr;
	}
	/* where one is: it goes from a place to the other */
	.mark {
		position: absolute;
		inset: 3px 50% 3px 3px;
		border-radius: 24px;
		background: var(--neutral-container);
		transition: transform 0.2s ease;
	}
	.second {
		transform: translateX(100%);
	}
	a {
		z-index: 1;
		border-radius: 24px;
		color: var(--muted);
		text-decoration: none;
		font-size: 12px;
		line-height: 16px;
		font-weight: 500;
		display: flex;
		flex-direction: column;
		align-items: center;
		justify-content: center;
	}
	a[aria-current] {
		color: var(--text);
		font-weight: 700;
	}
	button {
		width: 56px;
		height: 56px;
		padding: 0;
		border-radius: 50%;
		color: var(--text);
		display: grid;
		place-items: center;
		flex: none;
	}
</style>
