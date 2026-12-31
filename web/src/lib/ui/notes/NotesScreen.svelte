<script lang="ts">
	import { tick, untrack, type Snippet } from 'svelte';
	import { goto } from '$app/navigation';
	import type { NoteId } from '$lib/data/ids';
	import { NO_NOTE_FILTERS, tagLabel } from '$lib/logic/notes/NoteFilters';
	import { notesSaid, noteWhenLabel } from '$lib/logic/pool/labels';
	import { placeHref, noteHref } from '$lib/ui/navigation';
	import Icon from '$lib/ui/components/Icon.svelte';
	import VirtualLines from '$lib/ui/components/VirtualLines.svelte';
	import { shell } from '$lib/ui/context';
	import { phone } from '$lib/ui/phone.svelte';
	import ListTop from '$lib/ui/pool/ListTop.svelte';
	import { spaceStyle } from '$lib/ui/theme/palettes';
	import NoteCard from './NoteCard.svelte';
	import NoteRow from './NoteRow.svelte';

	/** Notes: what was written, the last first. An open note ([id]) takes its place, the whole page. */
	let { id, children }: { id: NoteId | null; children: Snippet } = $props();
	const { vm, notesList, openAdd } = shell();
	const list = notesList();

	const place = $derived(vm.place);
	const projects = $derived(vm.pool.tagsIn(place).filter((t) => t.key === place.tag || list.projects.has(t.key)));

	let filtersOpen = $state(false);
	// loaded the first time it opens, then kept
	let FiltersPanel = $state<typeof import('./NoteFiltersPanel.svelte').default | null>(null);
	$effect(() => {
		if (filtersOpen && !FiltersPanel) void import('./NoteFiltersPanel.svelte').then((m) => (FiltersPanel = m.default));
	});

	/** How tall the lines are; on a phone, about as much as a card. */
	const size = $derived.by(() => {
		const [title, note] = phone.current ? [0, 170] : [53, 60];
		return (l: { kind: 'title' | 'note' }) => (l.kind === 'title' ? title : note);
	});
	/** The page's width, and on a phone the columns of cards that fit in it: none is narrower than 140. */
	let width = $state(0);
	const GAP = 10;
	const columns = $derived(phone.current ? Math.max(1, Math.floor((width - 24 + GAP) / (140 + GAP))) : 1);
	/** Cards keep the column they are put in: other notes, or in another order, are another list. */
	const cards = $derived(phone.current ? list.lines.map((l) => l.key).join() : '');

	// another place, another list: from its top
	let drawn = $state<ReturnType<typeof VirtualLines>>();
	let before = untrack(() => place);
	$effect(() => {
		if (place === before) return;
		if (place.space !== before.space || place.tag !== before.tag) drawn?.toTop();
		before = place;
	});

	// a note left goes back to its row, where the keyboard goes on from
	let left: string | null = null;
	$effect(() => {
		const from = left;
		left = id;
		if (id != null || from == null || phone.current) return;
		// the list is made again, its rows drawn a moment after it
		void tick().then(async () => {
			const row = () => document.querySelector<HTMLElement>(`[data-note="${CSS.escape(from)}"]`);
			for (let i = 0; i < 10 && !row(); i++) await new Promise((r) => requestAnimationFrame(r));
			if (document.activeElement == null || document.activeElement === document.body) {
				row()?.focus({ preventScroll: true });
			}
		});
	});

	/** The arrows go through the notes; Enter opens the one they are on, as any link. */
	function onkeydown(e: KeyboardEvent) {
		const el = e.target as HTMLElement;
		if (id != null || e.defaultPrevented || e.ctrlKey || e.metaKey || e.altKey || document.querySelector('dialog[open]')) return;
		if (el.isContentEditable || ['INPUT', 'TEXTAREA', 'SELECT'].includes(el.tagName) || el.closest('[data-note-page], [role="toolbar"]')) return;
		const step = { j: 1, ArrowDown: 1, k: -1, ArrowUp: -1 }[e.key];
		if (!step) return;
		const notes = list.lines.flatMap((l, i) => (l.kind === 'note' ? [{ key: l.key, i }] : []));
		if (notes.length === 0) return;
		e.preventDefault();
		const at = notes.findIndex((n) => n.key === (el.closest<HTMLElement>('[data-note]')?.dataset.note));
		const next = notes[Math.min(notes.length - 1, Math.max(0, at < 0 ? 0 : at + step))];
		drawn?.show(next.i);
		requestAnimationFrame(() => document.querySelector<HTMLElement>(`[data-note="${CSS.escape(next.key)}"]`)?.focus({ preventScroll: true }));
	}
</script>

<svelte:head>{#if id == null}<title>Notes · Pallino</title>{/if}</svelte:head>
<svelte:window {onkeydown} />

{#snippet empty()}
	{#if list.loaded}
		<div class="nothing-here">
			{#if list.filtering}
				<p>No note is like that here.</p>
				<button class="pill" onclick={() => (list.filters = NO_NOTE_FILTERS)}>Take the filters off</button>
			{:else}
				<p>Nothing here yet.{#if phone.current}{' + starts a note.'}{/if}</p>
				{#if !phone.current}<button class="pill" onclick={() => openAdd()}>Start a note</button>{/if}
			{/if}
		</div>
	{/if}
{/snippet}

{#snippet top()}
	<ListTop
		section="notes"
		said={notesSaid(phone.current ? list.shown.length : list.here.length)}
		chipsLabel="Notes"
		filtering={list.filtering}
		onfilters={() => (filtersOpen = true)}
	>
		{#snippet chips()}
			{#if list.filters.tag != null}
				<button class="pill" aria-pressed="true" onclick={() => (list.filters = { ...list.filters, tag: null })}>{tagLabel(list.filters.tag)}</button>
			{/if}
			<!-- on a phone the one chosen has a chip of its own, and the others wait for it to go -->
			{#each phone.current && place.tag != null ? [] : projects as t (t.key)}
				{@const on = t.key === place.tag}
				{@const space = phone.current && t.spaces.length === 1 ? vm.pool.space(t.spaces[0]) : null}
				<a
					class="pill"
					class:on
					class:ink={space}
					style={space ? spaceStyle(space) : undefined}
					aria-current={on ? 'true' : undefined}
					href={placeHref('notes', { space: place.space, tag: on ? null : t.key })}>#{t.slug}</a
				>
			{/each}
		{/snippet}
	</ListTop>
{/snippet}

<div class="page" bind:clientWidth={width}>
	{#if id == null}
		<div class="column">
			{#if !phone.current}{@render top()}{/if}
			{#key cards}
				<VirtualLines
					bind:this={drawn}
					lines={list.lines}
					{size}
					top={phone.current ? top : undefined}
					{columns}
					gap={phone.current ? GAP : 0}
					label="Notes"
					role="list"
					start={list.scroll}
					onscroll={(top) => (list.scroll = top)}
					{empty}
				>
					{#snippet row(l)}
						{#if l.kind === 'title'}
							<h2>{noteWhenLabel(l.when, vm.today)}<span aria-label={notesSaid(l.count)}>{l.count}</span></h2>
						{:else}
							{@const { note, project } = l.listed}
							<div role="listitem">
								{#if phone.current}
									<NoteCard {note} space={vm.pool.space(note.space)} project={place.tag == null ? project : null} day={list.writtenOn(note)} today={vm.today} />
								{:else}
									<NoteRow {note} space={vm.pool.space(note.space)} project={place.tag == null ? project : null} />
								{/if}
							</div>
						{/if}
					{/snippet}
				</VirtualLines>
			{/key}
		</div>
	{:else}
		<div class="note" data-note-page>{@render children()}</div>
	{/if}
</div>

{#if FiltersPanel}<FiltersPanel open={filtersOpen} {list} onclose={() => (filtersOpen = false)} />{/if}

<style>
	.page {
		flex: 1;
		min-height: 0;
		display: flex;
	}
	.column {
		flex: 1;
		min-width: 0;
		display: flex;
		flex-direction: column;
	}
	a.ink {
		color: var(--ink);
	}
	@media (max-width: 860px) {
		.column {
			--sides: 12px;
			--over: 10px;
		}
		a.on {
			font-weight: 500;
		}
	}
	.note {
		flex: 1;
		min-width: 0;
		min-height: 0;
		display: flex;
		flex-direction: column;
	}
	a.on {
		background: var(--accent);
		color: var(--on-accent);
		font-weight: 600;
	}
</style>
