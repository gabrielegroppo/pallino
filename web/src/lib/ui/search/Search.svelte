<script lang="ts">
	import Dialog from '$lib/ui/components/Dialog.svelte';
	import Icon from '$lib/ui/components/Icon.svelte';
	import { shell } from '$lib/ui/context';
	import type { Section } from '$lib/ui/navigation';
	import { phone } from '$lib/ui/phone.svelte';
	import SpaceIcon from '$lib/ui/spaces/SpaceIcon.svelte';
	import { spaceStyle } from '$lib/ui/theme/palettes';
	import Found from './Found.svelte';

	/**
	 * Looking for something: over the page, or on a phone where its bar is, the page seen behind until something is written.
	 * As it is typed, what there is like it; Enter opens the first one. The words of the last time are there, chosen, to be
	 * written over.
	 */
	let { open, section, onclose }: { open: boolean; section: Section | null; onclose: () => void } = $props();
	const { vm, search } = shell();

	let field = $state<HTMLInputElement>();
	const space = $derived(vm.pool.space(vm.place.space));
	const tag = $derived(vm.pool.tag(vm.place.tag));
	const here = $derived([space?.name, tag ? `#${tag.slug}` : null].filter(Boolean).join(' '));

	function focusIn(node: HTMLInputElement) {
		node.focus();
		node.select();
	}
	const results = () => [...document.querySelectorAll<HTMLElement>('[data-found] [data-go]')];

	function onkeydown(e: KeyboardEvent) {
		if (e.isComposing || (e.key !== 'Enter' && e.key !== 'ArrowDown')) return;
		e.preventDefault();
		const first = results()[0];
		if (e.key === 'Enter') first?.click();
		else first?.focus();
	}
</script>

{#snippet where()}
	{#if search.narrow}
		<div class="where" role="group" aria-label="Where">
			<button class="pill" class:tinted={space} style={space ? spaceStyle(space) : undefined} aria-pressed={!search.everywhere} onclick={() => ((search.everywhere = false), field?.focus())}
				>{#if space}<SpaceIcon {space} size={15} />{/if}{here}</button
			>
			<button class="pill" aria-pressed={search.everywhere} onclick={() => ((search.everywhere = true), field?.focus())}>Everywhere</button>
		</div>
	{/if}
{/snippet}

{#snippet found()}
	{#if search.asking}<Found section={section ?? 'tasks'} onback={() => field?.focus()} />{/if}
{/snippet}

<Dialog {open} label="Search" {onclose} width={720} radius={20} full plain={phone.current && !search.asking} high>
	<div class="search">
		{#if phone.current}
			{@render found()}
			<!-- svelte-ignore a11y_click_events_have_key_events, a11y_no_static_element_interactions (Back, Esc and × close it too) -->
			{#if !search.asking}<div class="page" onclick={onclose}></div>{/if}
		{/if}
		<div class="foot">
			{#if phone.current}{@render where()}{/if}
			<div class="line">
				{#if !phone.current}<Icon name="search" size={20} />{/if}
				<!-- svelte-ignore a11y_autofocus (asked for, to write in it) -->
				<input
					bind:this={field}
					bind:value={search.text}
					type="text"
					role="searchbox"
					aria-label="Search"
					placeholder="Tasks, notes, #projects, @people"
					autocomplete="off"
					spellcheck="false"
					enterkeyhint="search"
					autofocus
					use:focusIn
					{onkeydown}
				/>
				{#if phone.current}
					<button class="round" aria-label="Close search" onclick={onclose}><Icon name="close" size={20} /></button>
				{:else if search.text !== ''}
					<button
						class="round"
						aria-label="Clear"
						onclick={() => {
							search.text = '';
							field?.focus();
						}}><Icon name="close" size={19} /></button
					>
				{/if}
				{#if !phone.current}<button class="esc kbd" aria-label="Close" onclick={onclose}>Esc</button>{/if}
			</div>
		</div>
		{#if !phone.current}
			{@render where()}
			{@render found()}
		{/if}
	</div>
</Dialog>

<style>
	.search {
		display: flex;
		flex-direction: column;
		min-height: 0;
		max-height: min(720px, calc(100dvh - 120px));
	}
	.line {
		min-height: 60px;
		padding: 0 10px 0 20px;
		display: flex;
		align-items: center;
		gap: 12px;
		flex: none;
	}
	.line > :global(.ico) {
		color: var(--muted);
		flex: none;
	}
	input {
		flex: 1;
		min-width: 0;
		height: 60px;
		padding: 0;
		border: 0;
		background: none;
		color: var(--text);
		font-size: 18px;
		outline: none;
	}
	input::placeholder {
		color: var(--faint);
	}
	.round {
		width: 40px;
		height: 40px;
		border: 0;
		border-radius: 50%;
		background: none;
		color: var(--muted);
		display: grid;
		place-items: center;
		flex: none;
	}
	.round:hover {
		background: var(--chip);
	}
	.esc {
		height: 28px;
		margin-right: 8px;
		padding: 0 9px;
		background: none;
	}
	.esc:hover {
		color: var(--text);
		background: var(--chip);
	}
	.where {
		padding: 0 20px 12px;
		display: flex;
		gap: 6px;
		flex: none;
	}
	.where .pill {
		gap: 7px;
	}
	.tinted[aria-pressed='true'] {
		background: var(--tint);
		color: var(--ink);
	}
	@media (max-width: 860px) {
		.search {
			position: relative;
			max-height: 100%;
			padding-top: var(--safe-top);
		}
		.page {
			flex: 1;
		}
		/* where the bar is, and as it is (NavBar) */
		.foot {
			position: absolute;
			inset: auto 0 0;
			padding: 10px 12px calc(10px + var(--safe-bottom));
			display: flex;
			flex-direction: column;
			gap: 10px;
			background: linear-gradient(transparent, color-mix(in srgb, var(--surface) 92%, transparent) 55%, var(--surface));
		}
		.line {
			min-height: 56px;
			padding: 0 4px 0 18px;
			gap: 6px;
			border: 1.5px solid var(--outline);
			border-radius: 28px;
			background: var(--elevated);
		}
		input {
			height: 53px;
			font-size: 17px;
		}
		.round {
			width: 48px;
			height: 48px;
			color: var(--text);
		}
		.round:hover {
			background: none;
		}
		.where {
			padding: 0;
			gap: 8px;
		}
	}
</style>
