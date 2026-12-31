<script lang="ts">
	import type { NoteHeader } from '$lib/data/notes/Note';
	import type { Project } from '$lib/data/projects/Project';
	import type { Space } from '$lib/data/spaces/Space';
	import type { Seg } from '$lib/logic/notes/markdownInline';
	import { writtenOn } from '$lib/logic/pool/labels';
	import { projectSlug } from '$lib/logic/tasks/TaskLanguage';
	import type { LocalDate } from '$lib/logic/time';
	import Icon from '$lib/ui/components/Icon.svelte';
	import { noteHref } from '$lib/ui/navigation';
	import SpaceIcon from '$lib/ui/spaces/SpaceIcon.svelte';
	import { spaceStyle } from '$lib/ui/theme/palettes';
	import { noteCard } from './noteLines';

	/** A note on a phone's page (PoolNoteCard.kt): how it begins, as it is written, then where it is and when it was last written. */
	let {
		note,
		space,
		project,
		day,
		today
	}: {
		note: NoteHeader;
		space: Space | null | undefined;
		/** The one to say: none where the page says it, and then the space is said. */
		project: Project | null;
		/** The day it was last written. */
		day: LocalDate | null;
		today: LocalDate;
	} = $props();

	const card = $derived(noteCard(note));
</script>

{#snippet words(segs: Seg[])}
	<!-- a link is only words here: the whole card is one -->
	{#each segs as s, i (i)}{#if s.code}<code>{s.text}</code>{:else}<span class:b={s.bold} class:i={s.italic} class:u={s.link}>{s.text}</span>{/if}{/each}
{/snippet}

<a class="card" href={noteHref(note.id)} style={space ? spaceStyle(space) : undefined} data-note={note.id}>
	{#if card.head}<span class="title">{card.head}</span>{/if}
	{#each card.blocks as b (b.line)}
		{#if b.kind === 'Code'}
			<span class="code">{b.raw}</span>
		{:else if b.kind === 'Quote'}
			<span class="quote"><span class="text">{#each b.lines ?? [] as l, i (i)}{#if i > 0}<br />{/if}{@render words(l)}{/each}</span></span>
		{:else if b.kind === 'Todo' || b.kind === 'Task' || b.kind === 'Bullet' || b.kind === 'Numbered'}
			<span class="item" style:--level={b.kind === 'Task' ? 0 : b.level}>
				{#if b.kind === 'Todo'}<span class="todo" class:done={b.done}>{#if b.done}<Icon name="check" size={11} strokeWidth={3.4} />{/if}</span>
				{:else if b.kind === 'Task'}<Icon name="taskCircle" size={16} />
				{:else}<span>{b.kind === 'Bullet' ? '•' : b.marker}</span>{/if}
				<span class="text">{#if b.kind === 'Task'}{b.raw}{:else}{@render words(b.segs)}{/if}</span>
			</span>
		{:else}
			<span class="text" class:heading={b.kind[0] === 'H'}>{#if b.kind === 'Image' && !b.segs.some((s) => s.text.trim())}Picture{:else}{@render words(b.segs)}{/if}</span>
		{/if}
	{/each}
	<span class="foot">
		{#if space}
			<span class="mark" role="img" aria-label={space.name}><SpaceIcon {space} size={13} /></span>
			<span class="place" aria-hidden={project == null}>{project ? `#${projectSlug(project.name)}` : space.name}</span>
		{/if}
		{#if day != null}<span class="day">{writtenOn(day, today)}</span>{/if}
	</span>
</a>

<style>
	.card {
		padding: 13px 13px 11px;
		border-radius: 16px;
		background: var(--chip);
		color: var(--muted);
		font-size: 14px;
		line-height: 20px;
		text-decoration: none;
		display: flex;
		flex-direction: column;
		gap: 5px;
	}
	.card:active {
		background: var(--neutral-container);
	}
	.title,
	.text,
	.code {
		display: -webkit-box;
		-webkit-box-orient: vertical;
		-webkit-line-clamp: 4;
		line-clamp: 4;
		overflow: hidden;
		overflow-wrap: anywhere;
		white-space: pre-line;
	}
	.title {
		-webkit-line-clamp: 5;
		line-clamp: 5;
		font-size: 16px;
		line-height: 22px;
		font-weight: 700;
		color: var(--text);
	}
	.heading {
		font-weight: 700;
		color: var(--text);
	}
	.b {
		font-weight: 700;
	}
	.i {
		font-style: italic;
	}
	.u {
		text-decoration: underline;
		text-underline-offset: 2px;
	}
	code,
	.code {
		font-family: var(--code-font);
		font-variant-ligatures: none;
	}
	code {
		font-size: 0.9em;
	}
	.code {
		padding: 5px 8px;
		border-radius: 8px;
		background: var(--neutral-container);
		white-space: pre-wrap;
	}
	.quote {
		padding-left: 8px;
		border-left: 2px solid var(--handle);
	}
	.item {
		padding-left: calc(var(--level) * 12px);
		display: flex;
		align-items: flex-start;
		gap: 7px;
	}
	.item > :global(.ico) {
		margin-top: 2px;
		flex: none;
	}
	.todo {
		width: 15px;
		height: 15px;
		margin-top: 2.5px;
		border: 1.7px solid var(--muted);
		border-radius: 4px;
		display: grid;
		place-items: center;
		flex: none;
	}
	.todo.done {
		background: var(--muted);
		color: var(--chip);
	}
	.foot {
		padding-top: 5px;
		font-size: 13px;
		line-height: 18px;
		display: flex;
		align-items: center;
		gap: 6px;
	}
	.mark {
		display: grid;
		flex: none;
	}
	.place {
		min-width: 0;
		font-weight: 500;
		color: var(--ink);
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}
	.day {
		margin-left: auto;
		padding-left: 2px;
		white-space: nowrap;
		flex: none;
	}
</style>
