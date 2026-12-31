<script lang="ts">
	import type { Snippet } from 'svelte';
	import { openIn } from '$lib/logic/pool/Pool';
	import Icon from '$lib/ui/components/Icon.svelte';
	import { shell } from '$lib/ui/context';
	import { placeHref, type Section } from '$lib/ui/navigation';
	import { phone } from '$lib/ui/phone.svelte';
	import { crumbsOf } from '$lib/ui/shell/crumbs';
	import PageHead from '$lib/ui/shell/PageHead.svelte';
	import PathHeader from '$lib/ui/shell/PathHeader.svelte';
	import { spaceStyle } from '$lib/ui/theme/palettes';
	import Face from '$lib/ui/you/Face.svelte';

	/**
	 * What is over a list: where one is, with the search, the [views] and Add; then the [chips] the list follows, with its
	 * filters at the end. On a phone, as on Android: the page's name and what is [said] of it, over the colour of the space
	 * chosen, and the project it is narrowed to is the first chip. The rest is at the bottom (NavBar).
	 */
	let {
		section,
		said,
		views,
		chips,
		chipsLabel,
		filtering,
		onfilters
	}: { section: Section; said: string; views?: Snippet; chips: Snippet; chipsLabel: string; filtering: boolean; onfilters: () => void } = $props();
	const { vm, openAdd, openSearch } = shell();
	const adds = $derived(section === 'notes' ? 'New note' : 'New task');
	const space = $derived(vm.pool.space(vm.place.space) ?? null);
	const tag = $derived(vm.pool.tag(vm.place.tag));
	/** What is to do in the project: a note is not something to do. */
	const open = $derived(tag && section === 'tasks' ? openIn(tag, vm.place.space) : 0);
</script>

{#if phone.current}
	<div class="phone" class:glows={space} style={space ? spaceStyle(space) : undefined}>
		<PageHead name={section === 'notes' ? 'Notes' : 'Tasks'} {space} {said}>
			{#snippet end()}
				{#if section === 'tasks'}
					<a class="you" href="/you" data-cloud={vm.link} aria-label={`You: numbers, spaces and settings${vm.cloud ? ` · ${vm.cloud}` : ''}`}><Face /></a>
				{/if}
			{/snippet}
		</PageHead>
		<div class="tools">
			<div class="scroll-row" role="group" aria-label={chipsLabel}>
				{#if tag}
					<a
						class="pill tag"
						href={placeHref(section, { space: vm.place.space, tag: null })}
						style={spaceStyle(vm.pool.space(tag.spaces.length === 1 ? tag.spaces[0] : null))}
						class:plain={tag.spaces.length !== 1}
						aria-label={`Only #${tag.slug}${section === 'tasks' ? `, ${open} to do` : ''}. Show everything`}>#{tag.slug}{#if open > 0}<small>{open}</small>{/if}<Icon name="close" size={16} strokeWidth={2.4} /></a
					>
				{/if}
				{@render chips()}
			</div>
			<button class="round" class:on={filtering} aria-label={`Filters: ${filtering ? 'on' : 'off'}`} onclick={onfilters}><Icon name="filter" size={20} /></button>
		</div>
	</div>
{:else}
	<div class="top">
		<PathHeader crumbs={crumbsOf(section, vm.place, vm.pool)} {said}>
			{#snippet actions()}
				<button class="search" aria-label="Search" title="Search (/)" aria-keyshortcuts="/ Control+K" onclick={openSearch}><Icon name="search" size={20} /></button>
				{@render views?.()}
				<button class="add" aria-label={adds} title={`${adds} (N)`} aria-keyshortcuts="N" onclick={() => openAdd()}><Icon name="plus" size={18} strokeWidth={2.4} /><span>Add</span></button>
			{/snippet}
		</PathHeader>
		<div class="tools">
			<div class="scroll-row" role="group" aria-label={chipsLabel}>{@render chips()}</div>
			<button class="pill filter" class:on={filtering} aria-label={`Filters: ${filtering ? 'on' : 'off'}`} title="Filters" onclick={onfilters}><Icon name="filters" size={17} /><span>Filters</span></button>
		</div>
	</div>
{/if}

<style>
	.top {
		container: top / inline-size;
		display: flex;
		flex-direction: column;
		gap: 14px;
		padding: 18px max(var(--workspace-gutter), calc((100% - var(--workspace-content)) / 2)) 0;
		flex: none;
	}
	.search {
		width: 40px;
		height: 40px;
		border: 0;
		border-radius: 50%;
		background: none;
		color: var(--text);
		display: grid;
		place-items: center;
		flex: none;
	}
	.search:hover {
		background: var(--chip);
	}
	.add {
		height: 38px;
		padding: 0 17px 0 13px;
		border: 0;
		border-radius: 999px;
		background: var(--accent);
		color: var(--on-accent);
		font-size: 14.5px;
		font-weight: 600;
		display: flex;
		align-items: center;
		gap: 7px;
		flex: none;
	}
	.add:hover {
		filter: brightness(1.12);
	}
	.tools {
		display: flex;
		align-items: center;
		gap: 8px;
	}
	.tools .scroll-row {
		flex: 1;
		min-width: 0;
		gap: 6px;
	}
	.filter.on {
		background: var(--accent);
		color: var(--on-accent);
	}
	@container top (max-width: 460px) {
		.filter {
			width: 40px;
			padding: 0;
			justify-content: center;
		}
		.filter span,
		.add span {
			display: none;
		}
		.add {
			width: 38px;
			padding: 0;
			justify-content: center;
		}
	}

	/* ---- on a phone ---- */
	.phone {
		padding: var(--safe-top) 0 var(--over, 0);
	}
	/* the space chosen is behind the top of the page, and goes away before the list begins */
	.glows {
		background: linear-gradient(var(--tint), var(--surface));
	}
	.you {
		width: 38px;
		height: 38px;
		margin: 7px 5px 3px;
		border-radius: 50%;
		background: var(--neutral-container);
		color: var(--text);
		font-size: 14px;
		font-weight: 700;
		text-decoration: none;
		display: grid;
		place-items: center;
		flex: none;
	}
	.phone .tools {
		padding: 0 14px 4px 0;
		gap: 4px;
	}
	.phone .scroll-row {
		gap: 8px;
		/* a chip's row is as tall as a finger */
		padding: 5px 8px 5px 16px;
	}
	.tag {
		background: var(--tint);
		color: var(--ink);
	}
	.tag.plain {
		background: var(--neutral-container);
		color: var(--text);
	}
	.tag small {
		font-size: 13px;
		opacity: 0.72;
	}
	.round {
		width: 40px;
		height: 40px;
		border: 0;
		border-radius: 50%;
		background: var(--chip);
		color: var(--text);
		display: grid;
		place-items: center;
		flex: none;
	}
	.round.on {
		background: var(--accent);
		color: var(--on-accent);
	}
</style>
