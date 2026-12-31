<script lang="ts" generics="L extends { key: string }">
	import { tick, untrack, type Snippet } from 'svelte';
	import { createVirtualizer, defaultRangeExtractor, type Range } from '@tanstack/svelte-virtual';
	import { measureLater } from './measureLater';

	/** A long list, of which only the lines in sight are drawn. It scrolls by itself. */
	let {
		lines,
		size,
		row,
		empty,
		top,
		stays,
		columns = 1,
		gap = 0,
		label,
		role,
		start = 0,
		onscroll,
		oncontextmenu
	}: {
		lines: L[];
		/** How tall a line is, or about, until it is drawn and measured: the nearer, the less there is to put right. */
		size: (l: L) => number;
		row: Snippet<[L]>;
		/** In place of the lines, when there are none. */
		empty: Snippet;
		/** What is over the lines and goes up with them. */
		top?: Snippet;
		/** The lines that stay at the top while those under them go by: the titles, on a phone. */
		stays?: (l: L) => boolean;
		/** More than one: the lines are cards, each in the shortest column, [gap] px from the others. */
		columns?: number;
		gap?: number;
		label: string;
		role: 'listbox' | 'list';
		/** Where it starts scrolled to. */
		start?: number;
		onscroll?: (top: number) => void;
		oncontextmenu?: (e: MouseEvent) => void;
	} = $props();

	/** The lines drawn above and under those in sight, for the scroll to find them there. */
	const AROUND = 10;
	const FEW_AROUND = 1;

	let scroller = $state<HTMLDivElement | null>(null);
	/** How tall [top] is: the lines start under it. */
	let above = $state(0);
	/** The lines the virtualizer has: they change together, or its rows would be drawn twice, the first time with others' lines. */
	let drawn = $state.raw<L[]>([]);
	/** Where the lines that stay are. */
	let staying: number[] = [];
	const virtualizer = createVirtualizer<HTMLDivElement, HTMLDivElement>({
		count: 0,
		getScrollElement: () => scroller,
		estimateSize: () => 45,
		overscan: FEW_AROUND,
		initialOffset: untrack(() => start),
		// a card stays in the column it was put in once it is measured
		laneAssignmentMode: 'measured',
		rangeExtractor: (range: Range) => {
			const items = defaultRangeExtractor(range);
			const over = stayingAt(range.startIndex);
			return over >= 0 && over < items[0] ? [over, ...items] : items;
		}
	});
	/** The line that stays at the top when the first one in sight is [first], or -1. */
	function stayingAt(first: number): number {
		let at = -1;
		for (const i of staying) {
			if (i > first) break;
			at = i;
		}
		return at;
	}
	const stuck = $derived($virtualizer.range ? stayingAt($virtualizer.range.startIndex) : -1);
	/** Where the line that stays may be: from its place to the next one's, which pushes it away as it comes. */
	const room = $derived.by(() => {
		if (stuck < 0) return '';
		const { measurementsCache: at, options } = $virtualizer;
		const next = staying[staying.indexOf(stuck) + 1];
		const from = (i: number) => (at[i]?.start ?? 0) - options.scrollMargin;
		return `${from(stuck)}px 0 ${next == null ? 0 : height - from(next)}px`;
	});
	/** The room under the lines (CSS): the virtualizer has to know of it, or near the end it would be wrong on what is in sight. */
	const under = $derived.by(() => {
		void [stays, columns];
		return scroller ? parseFloat(getComputedStyle(scroller).paddingBottom) || 0 : 0;
	});
	const height = $derived($virtualizer.getTotalSize() - $virtualizer.options.paddingEnd);
	$effect(() => {
		const [all, of, keep, scrollMargin, lanes, between, paddingEnd] = [lines, size, stays, above, columns, gap, under];
		// asked for every row below one just measured: worked out once per list
		const sizes = new Float64Array(all.length);
		for (let i = 0; i < all.length; i++) sizes[i] = of(all[i]);
		staying = keep ? all.flatMap((l, i) => (keep(l) ? [i] : [])) : [];
		// setOptions updates the virtualizer's store: read without tracking it, or this effect would run again forever
		untrack(() => {
			// another list: what is in sight first, the rows around it once that is painted
			const overscan = sameHere(all) ? AROUND : FEW_AROUND;
			drawn = all;
			$virtualizer.setOptions({ count: all.length, getItemKey: (i) => all[i]?.key ?? i, estimateSize: (i) => sizes[i] ?? 45, overscan, scrollMargin, paddingEnd, lanes, gap: between });
		});
		const later = afterPaint(() => $virtualizer.options.overscan !== AROUND && $virtualizer.setOptions({ overscan: AROUND }));
		return later;
	});

	/** Whether [all] has, about where they are, most of the lines drawn now. */
	function sameHere(all: L[]): boolean {
		const items = $virtualizer.getVirtualItems();
		if (items.length === 0) return false;
		const near = new Set(all.slice(Math.max(0, items[0].index - AROUND), items[items.length - 1].index + AROUND).map((l) => l.key));
		return items.filter((i) => near.has(String(i.key))).length * 2 > items.length;
	}

	/** Does [what] after the next frame is painted; what it returns gives it up. */
	function afterPaint(what: () => void): () => void {
		let timer: ReturnType<typeof setTimeout> | undefined;
		const frame = requestAnimationFrame(() => (timer = setTimeout(what)));
		return () => {
			cancelAnimationFrame(frame);
			clearTimeout(timer);
		};
	}
	$effect(() => {
		const el = scroller;
		if (el && untrack(() => start) > 0) void tick().then(() => el.scrollTo(0, untrack(() => start)));
	});
	// measured together, before they are painted (measureLater)
	const measure = measureLater((node) => $virtualizer.measureElement(node as HTMLDivElement));

	/** Brings line [index] into sight. */
	export function show(index: number) {
		$virtualizer.scrollToIndex(index, { align: 'auto' });
	}

	export function toTop() {
		scroller?.scrollTo(0, 0);
	}
</script>

<!-- svelte-ignore a11y_no_static_element_interactions (the right click is the rows' own menu, also behind their ⋯) -->
<div class="scroller" bind:this={scroller} onscroll={(e) => onscroll?.(e.currentTarget.scrollTop)} {oncontextmenu} data-ready="true" data-page-scroll>
	{#if top}<div bind:offsetHeight={above}>{@render top()}</div>{/if}
	{#if lines.length === 0}{@render empty()}{/if}
	<div class="sizer" {role} aria-label={label} tabindex="-1" style:height={`${height}px`} style:--columns={columns} style:--gap={`${gap}px`}>
		{#each $virtualizer.getVirtualItems() as item (item.key)}
			{@const l = drawn[item.index]}
			{#if l}
				<div
					class="item"
					class:stays={stays?.(l)}
					class:stuck={item.index === stuck}
					data-index={item.index}
					use:measure
					style:--column={columns > 1 ? item.lane : null}
					style:margin={item.index === stuck ? room : null}
					style:transform={item.index === stuck ? null : `translateY(${item.start - $virtualizer.options.scrollMargin}px)`}
				>
					{@render row(l)}
				</div>
			{/if}
		{/each}
	</div>
</div>

<style>
	.scroller {
		flex: 1;
		min-height: 0;
		overflow-y: auto;
		/* read in one look: as long as it can be, in the middle of the page */
		padding: 4px max(var(--workspace-gutter), calc((100% - var(--workspace-content)) / 2)) 48px;
		outline: none;
		scrollbar-width: thin;
	}
	.sizer {
		position: relative;
		display: flow-root;
		outline: none;
	}
	.item {
		--wide: calc((100% - (var(--columns) - 1) * var(--gap)) / var(--columns));
		position: absolute;
		top: 0;
		left: calc(var(--column, 0) * (var(--wide) + var(--gap)));
		width: var(--wide);
	}
	/* the title of the lines in sight is over them, at the top (room) */
	.stays {
		z-index: 1;
	}
	.stuck {
		position: sticky;
	}
	.item :global(h2) {
		margin: 0;
		padding: 18px 10px 6px;
		font-size: 17px;
		line-height: 28px;
		font-weight: 700;
		display: flex;
		align-items: baseline;
		gap: 9px;
	}
	.item :global(h2 small),
	.item :global(h2 span) {
		font-size: 13.5px;
		font-weight: 500;
		color: var(--muted);
	}
	.item :global(h2 span) {
		margin-left: auto;
		font-variant-numeric: tabular-nums;
	}
	@media (max-width: 860px) {
		.scroller {
			/* the bar and the + are over the end of it */
			padding: 0 0 calc(148px + var(--safe-bottom));
			scrollbar-width: none;
		}
		/* where the phone writes the hour: the page is seen there until it goes up */
		.scroller::before {
			content: '';
			position: sticky;
			top: 0;
			z-index: 2;
			display: block;
			height: var(--safe-top);
			margin-bottom: calc(-1 * var(--safe-top));
			background: var(--surface);
		}
		@supports (animation-timeline: scroll()) {
			.scroller::before {
				animation: cover linear both;
				animation-timeline: scroll();
				animation-range: 0 56px;
			}
		}
		@keyframes cover {
			from {
				opacity: 0;
			}
		}
		.stuck {
			top: var(--safe-top);
		}
		.sizer {
			margin-inline: var(--sides, 0);
		}
		.item :global(h2) {
			padding: 16px 16px 6px 24px;
			background: var(--surface);
			line-height: 24px;
			align-items: center;
			gap: 8px;
		}
		.item :global(h2 small) {
			font-size: 14px;
			font-weight: 400;
		}
	}
</style>
