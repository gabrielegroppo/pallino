<script lang="ts">
	import type { Release } from '$lib/logic/core/TaskCore';
	import { parseIsoDate, yearDateLabel } from '$lib/logic/time';
	import Dialog from '$lib/ui/components/Dialog.svelte';
	import Icon from '$lib/ui/components/Icon.svelte';
	import Mascot from '$lib/ui/components/Mascot.svelte';
	import { phone } from '$lib/ui/phone.svelte';
	import { PART_ICONS } from './parts';

	/**
	 * What's new in this version ([current], for the one that isn't out yet), a part of the app at a time, each with its
	 * icon; the versions before are under it, closed (WhatsNewPage.kt). A page on a phone, a window on a computer.
	 */
	let { open, releases, current, onclose }: { open: boolean; releases: Release[]; current: string; onclose: () => void } = $props();
	const [newest, ...earlier] = $derived(releases);
</script>

{#snippet part(n: Release['news'][number], i: number)}
	<section style:--i={i}>
		<span class="tile"><Icon name={PART_ICONS[n.part] ?? 'sparkle'} size={23} /></span>
		<div>
			<h3>{n.part}</h3>
			<ul>
				{#each n.lines as line (line)}<li>{line}</li>{/each}
			</ul>
		</div>
	</section>
{/snippet}

<Dialog {open} label="What’s new" {onclose} width={560} full={phone.current} paper={phone.current} calm>
	<div class="page">
		<div class="scroll">
			<header>
				<span class="face"><Mascot size={78} /></span>
				<h2>What’s new</h2>
				<p>Pallino {newest?.version ?? current}</p>
			</header>
			{#if newest}
				<div class="parts">{#each newest.news as n, i (n.part)}{@render part(n, i)}{/each}</div>
			{/if}
			{#if earlier.length > 0}
				<div class="before">
					<h3>Before</h3>
					{#each earlier as r (r.version)}
						<details>
							<summary><b>{r.version}</b><span>{r.day ? yearDateLabel(parseIsoDate(r.day)!) : ''}</span><Icon name="chevronDown" size={20} /></summary>
							<div class="parts">{#each r.news as n (n.part)}{@render part(n, 0)}{/each}</div>
						</details>
					{/each}
				</div>
			{/if}
		</div>
		<footer><button onclick={onclose}>Got it</button></footer>
	</div>
</Dialog>

<style>
	.page {
		height: 100%;
		max-height: calc(100vh - 48px);
		display: flex;
		flex-direction: column;
	}
	@media (max-width: 860px) {
		.page {
			max-height: 100%;
		}
	}
	.scroll {
		flex: 1;
		min-height: 0;
		overflow: auto;
		overscroll-behavior: contain;
		padding-bottom: 20px;
	}
	/* the theme's one colour, at the top, as on Android */
	header {
		padding: 32px 24px 20px;
		background: linear-gradient(color-mix(in srgb, var(--glow) 55%, transparent), transparent);
		text-align: center;
	}
	.face {
		width: 92px;
		height: 92px;
		border-radius: 50%;
		/* the icon's night, and its pallini in the colour of the head (Mascot, PallinoMascot.kt) */
		--main: #cbae8b;
		background: #3b2f25;
		display: inline-grid;
		place-items: center;
	}
	h2 {
		margin: 16px 0 0;
		font-size: 32px;
		line-height: 38px;
		font-weight: 700;
	}
	header p {
		margin: 0;
		font-size: 15px;
	}
	.parts {
		padding: 8px 24px;
		display: flex;
		flex-direction: column;
		gap: 26px;
	}
	section {
		display: flex;
		gap: 16px;
		animation: come 0.32s ease-out backwards;
		animation-delay: calc(var(--i) * 70ms);
	}
	@keyframes come {
		from {
			opacity: 0;
			transform: translateY(18px);
		}
	}
	@media (prefers-reduced-motion: reduce) {
		section {
			animation: none;
		}
	}
	section > div {
		flex: 1;
		min-width: 0;
	}
	.tile {
		width: 44px;
		height: 44px;
		border-radius: 14px;
		background: var(--neutral-container);
		display: grid;
		place-items: center;
		flex: none;
	}
	h3 {
		margin: 0;
		font-size: 18px;
		line-height: 44px;
		font-weight: 700;
	}
	ul {
		margin: 0;
		padding: 0;
		list-style: none;
		display: flex;
		flex-direction: column;
		gap: 6px;
	}
	li {
		position: relative;
		padding-left: 16px;
		font-size: 15px;
		line-height: 22px;
	}
	li::before {
		content: '';
		position: absolute;
		left: 0;
		top: 8px;
		width: 6px;
		height: 6px;
		border-radius: 50%;
		background: var(--glow);
	}
	.before {
		padding: 28px 24px 0;
	}
	.before > h3 {
		color: var(--muted);
		font-size: 14px;
		line-height: 20px;
		font-weight: 500;
	}
	.before .parts {
		padding: 8px 0 16px;
		gap: 20px;
	}
	summary {
		min-height: 52px;
		display: flex;
		align-items: center;
		gap: 10px;
		cursor: pointer;
		list-style: none;
	}
	summary::-webkit-details-marker {
		display: none;
	}
	summary b {
		font-size: 16px;
		font-weight: 500;
	}
	summary span {
		flex: 1;
		color: var(--muted);
		font-size: 14px;
	}
	summary :global(svg) {
		color: var(--muted);
		transition: transform 0.15s ease;
	}
	details[open] summary :global(svg) {
		transform: rotate(180deg);
	}
	footer {
		padding: 12px 24px;
		border-top: 1px solid var(--line);
	}
	footer button {
		width: 100%;
		height: 52px;
		border: 0;
		border-radius: 999px;
		background: var(--accent);
		color: var(--on-accent);
		font-size: 16px;
		font-weight: 700;
	}
</style>
