<script lang="ts">
	import type { Snippet } from 'svelte';
	import { afterNavigate } from '$app/navigation';
	import Icon from '$lib/ui/components/Icon.svelte';
	import Wordmark from '$lib/ui/components/Wordmark.svelte';
	import { shell } from '$lib/ui/context';
	import { placeHref } from '$lib/ui/navigation';
	import { phone } from '$lib/ui/phone.svelte';
	import SpaceIcon from '$lib/ui/spaces/SpaceIcon.svelte';
	import PathHeader, { type Crumb } from './PathHeader.svelte';

	/**
	 * A page that isn't a list (Profile, the spaces, the trash): the path to it, and what it has, as wide as it is read. On
	 * a phone, as on Android (PageTitle.kt), the way back and its name; [brand]: Pallino's, in place of it. [before]: the page
	 * the way back leads to, when it isn't the one before it on the path.
	 */
	let {
		title,
		crumbs,
		said = '',
		brand = false,
		before,
		actions,
		children
	}: { title: string; crumbs: Crumb[]; said?: string; brand?: boolean; before?: string; actions?: Snippet; children: Snippet } = $props();
	const { vm } = shell();

	const space = $derived(crumbs.at(-1)?.space);
	/** The page before it on the path: from the first one, the tasks as they were left. */
	const up = $derived(before ?? crumbs.at(-2)?.href ?? placeHref('tasks', vm.place));
	let from = '';
	afterNavigate((n) => (from = n.from ? n.from.url.pathname + n.from.url.search : ''));

	/** The way back is the browser's when it leads there: no page is twice in it. */
	function back(e: MouseEvent) {
		if (from !== up || e.ctrlKey || e.metaKey || e.shiftKey) return;
		e.preventDefault();
		history.back();
	}
</script>

<svelte:head><title>{title} · Pallino</title></svelte:head>

<div class="scroll" data-page-scroll>
	<div class="content">
		{#if phone.current}
			<header>
				<a class="back" href={up} aria-label="Back" onclick={back}><Icon name="back" size={20} strokeWidth={2.2} /></a>
				{#if brand}
					<img src="/icons/logo.svg" alt="" width="40" height="40" />
					<h1 class="brand"><Wordmark height={32} dot="#cbae8b" /></h1>
				{:else}
					{#if space}<span class="mark"><SpaceIcon {space} size={26} /></span>{/if}
					<h1>{title}</h1>
				{/if}
				{#if said}<p>{said}</p>{/if}
				{@render actions?.()}
			</header>
		{:else}
			<PathHeader {crumbs} {said} {actions} />
		{/if}
		{@render children()}
	</div>
</div>

<style>
	.scroll {
		flex: 1;
		min-height: 0;
		overflow-y: auto;
		scrollbar-width: thin;
	}
	.content {
		max-width: calc(760px + var(--workspace-gutter) * 2);
		margin-inline: auto;
		padding: 18px var(--workspace-gutter) 56px;
		display: flex;
		flex-direction: column;
		gap: 22px;
	}
	/* with what is under it, as far as the parts of the page are */
	header {
		min-height: 52px;
		margin-inline: -4px;
		display: flex;
		align-items: center;
		gap: 8px;
	}
	.back {
		position: relative;
		width: 40px;
		height: 40px;
		margin: 4px;
		border-radius: 50%;
		background: var(--chip);
		display: grid;
		place-items: center;
		flex: none;
	}
	/* larger to touch than to see */
	.back::after {
		content: '';
		position: absolute;
		inset: -4px;
	}
	.mark {
		display: grid;
		flex: none;
	}
	h1 {
		flex: 1;
		min-width: 0;
		margin: 0;
		font-size: 26px;
		line-height: 32px;
		font-weight: 700;
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}
	.brand {
		display: flex;
		align-items: center;
		color: #2e2014;
	}
	:global(:root[data-theme='dark']) .brand {
		color: #fff;
	}
	p {
		margin: 0 4px 0 0;
		color: var(--muted);
		font-size: 14px;
		white-space: nowrap;
	}
	@media (max-width: 860px) {
		.scroll {
			scrollbar-width: none;
		}
		.content {
			gap: 16px;
			padding: calc(8px + var(--safe-top)) 16px calc(32px + var(--safe-bottom));
		}
	}
</style>
