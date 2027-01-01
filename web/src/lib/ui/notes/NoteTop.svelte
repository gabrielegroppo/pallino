<script lang="ts">
	import type { ProjectId, SpaceId } from '$lib/data/ids';
	import type { Project } from '$lib/data/projects/Project';
	import type { Space } from '$lib/data/spaces/Space';
	import { projectSlug } from '$lib/logic/tasks/TaskLanguage';
	import ContextMenu, { type ContextMenuState, type MenuEntry } from '$lib/ui/components/ContextMenu.svelte';
	import Icon from '$lib/ui/components/Icon.svelte';
	import { phone } from '$lib/ui/phone.svelte';
	import SmallMenu, { type SmallChoice } from '$lib/ui/pool/SmallMenu.svelte';
	import { CANT_MOVE } from '$lib/ui/spaces/sharedSpaces';
	import SpaceIcon from '$lib/ui/spaces/SpaceIcon.svelte';
	import { spaceStyle } from '$lib/ui/theme/palettes';

	/**
	 * What is over a note (NoteTop.kt): the way back, its space and the project it is in, its open tasks, its lock and its
	 * menu. On a phone the space and the project are one button, as on Android.
	 */
	let {
		space,
		spaces,
		canMove,
		projects,
		project,
		locked,
		openTasks,
		menu,
		onback,
		onspace,
		onproject,
		onnewproject,
		onlock,
		ontasks
	}: {
		space: Space | null;
		/** Every one, to move it to another. */
		spaces: Space[];
		/** Whether it can go to another: somebody else's note, in a space they share, stays there. */
		canMove: boolean;
		/** Those of its space. */
		projects: Project[];
		project: Project | null;
		locked: boolean;
		openTasks: number;
		menu: () => MenuEntry[];
		onback: () => void;
		onspace: (id: SpaceId) => void;
		onproject: (id: ProjectId | null) => void;
		onnewproject: () => void;
		onlock: () => void;
		ontasks?: () => void;
	} = $props();

	let picking = $state<{ what: 'space' | 'project'; anchor: HTMLElement; keys: boolean } | null>(null);
	const pick = (what: 'space' | 'project') => (e: MouseEvent) =>
		(picking = picking?.what === what ? null : { what, anchor: e.currentTarget as HTMLElement, keys: e.detail === 0 });
	let more = $state.raw<ContextMenuState | null>(null);
	const name = $derived(project ? `#${projectSlug(project.name)}` : null);

	const spaceChoices = $derived(
		(canMove ? spaces : spaces.filter((s) => s.id === space?.id)).map(
			(to): SmallChoice => ({
				label: to.name,
				space: to,
				on: to.id === space?.id,
				onpick: () => {
					picking = null;
					if (to.id !== space?.id) onspace(to.id);
				}
			})
		)
	);
	const projectChoices = $derived<SmallChoice[]>([
		...[null, ...projects].map((p) => ({
			label: p ? `#${projectSlug(p.name)}` : 'No project',
			on: p?.id === project?.id,
			quiet: p == null,
			onpick: () => {
				picking = null;
				if (p?.id !== project?.id) onproject(p?.id ?? null);
			}
		})),
		{
			label: 'New project',
			icon: 'plus',
			quiet: true,
			onpick: () => {
				picking = null;
				onnewproject();
			}
		}
	]);
	const choices = $derived(
		picking?.what === 'space' ? spaceChoices : phone.current && spaces.length > 1 ? [...spaceChoices, { ...projectChoices[0], apart: true }, ...projectChoices.slice(1)] : projectChoices
	);
</script>

<header style={space ? spaceStyle(space) : undefined}>
	<button class="round" aria-label="Back to the notes" title="Back (Esc)" onclick={onback}><Icon name="back" size={21} /></button>
	{#if phone.current}
		<button
			class="where one"
			aria-label={`Project: ${name ?? 'none'}${space ? `, in ${space.name}` : ''}`}
			aria-haspopup="menu"
			aria-expanded={picking != null}
			onclick={pick('project')}
		>
			{#if space}<SpaceIcon {space} size={16} />{/if}
			<span class="name" class:of={name}>{name ?? space?.name ?? 'No project'}</span>
			<Icon name="chevronDown" size={18} strokeWidth={2.4} />
		</button>
	{:else}
		<!-- where it is, as the path of the other pages: each part changes on its own -->
		<div class="path">
			{#if space}
				{#if spaces.length > 1}
					<button class="where in" aria-label={`Space: ${space.name}`} title="Space" aria-haspopup="menu" aria-expanded={picking?.what === 'space'} onclick={pick('space')}>
						<SpaceIcon {space} size={16} /><span class="name">{space.name}</span>
					</button>
				{:else}
					<span class="where in"><SpaceIcon {space} size={16} /><span class="name">{space.name}</span></span>
				{/if}
				<span class="sep" aria-hidden="true">/</span>
			{/if}
			<button
				class="where"
				aria-label={`Project: ${name ?? 'none'}${space ? `, in ${space.name}` : ''}`}
				title="Project"
				aria-haspopup="menu"
				aria-expanded={picking?.what === 'project'}
				onclick={pick('project')}
			>
				<span class="name project" class:none={!name}>{name ?? 'No project'}</span>
				<Icon name="chevronDown" size={16} />
			</button>
		</div>
	{/if}
	{#if ontasks}
		<button class="tasks" aria-label={`Linked tasks: ${openTasks} open`} title="Linked tasks" onclick={ontasks}><Icon name="taskCircle" size={19} />{openTasks}</button>
	{/if}
	<button class="round" class:on={locked} aria-pressed={locked} aria-label="Locked" title={locked ? 'Locked: only read (E to write)' : 'Lock it: only read'} onclick={onlock}>
		<Icon name={locked ? 'lock' : 'unlock'} size={19} />
	</button>
	<button
		class="round"
		aria-label="More"
		title="More"
		aria-haspopup="menu"
		aria-expanded={more != null}
		onclick={(e) => {
			const r = e.currentTarget.getBoundingClientRect();
			more = { x: r.right, y: r.bottom + 6, label: 'More', items: menu() };
		}}><Icon name="more" size={20} /></button
	>
</header>

{#if picking}
	{#key picking.what}
		<SmallMenu anchor={picking.anchor} label={picking.what === 'space' ? 'Space' : 'Project'} keys={picking.keys} {choices} note={!canMove && choices.some((c) => c.space) ? CANT_MOVE : undefined} onclose={() => (picking = null)} />
	{/key}
{/if}
<ContextMenu menu={more} onclose={() => (more = null)} />

<style>
	header {
		display: flex;
		align-items: center;
		gap: 4px;
		/* as wide as the lists' header, in the middle */
		padding: 14px max(14px, calc((100% - 860px) / 2)) 4px;
		flex: none;
	}
	button {
		border: 0;
		background: none;
		color: inherit;
		flex: none;
	}
	.round {
		width: 40px;
		height: 40px;
		border-radius: 50%;
		color: var(--muted);
		display: grid;
		place-items: center;
	}
	button:hover {
		background: var(--chip);
	}
	.round:hover {
		color: var(--text);
	}
	.round.on {
		background: var(--tint);
		color: var(--ink);
	}
	.path {
		flex: 0 1 auto;
		margin-right: auto;
		min-width: 0;
		display: flex;
		align-items: center;
	}
	.where {
		flex: 0 1 auto;
		min-width: 0;
		height: 40px;
		padding: 0 8px;
		border-radius: 10px;
		color: var(--muted);
		font-size: 15px;
		display: flex;
		align-items: center;
		gap: 7px;
	}
	.where > :global(svg) {
		flex: none;
	}
	/* the project stays whole as long as it can */
	.in {
		flex-shrink: 4;
	}
	.name {
		min-width: 0;
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}
	.sep {
		color: var(--faint);
	}
	.project {
		color: var(--ink);
		font-weight: 600;
	}
	.none {
		color: var(--muted);
		font-weight: 500;
	}
	.tasks {
		height: 40px;
		padding: 0 10px;
		border-radius: 14px;
		color: var(--ink);
		font-size: 14.5px;
		font-weight: 600;
		display: flex;
		align-items: center;
		gap: 5px;
	}
	@media (max-width: 860px) {
		header {
			gap: 0;
			padding: calc(8px + var(--safe-top)) 12px 0;
		}
		/* larger to touch than to see */
		.round {
			position: relative;
			margin: 4px;
			background: var(--chip);
			color: var(--text);
		}
		.round::after {
			content: '';
			position: absolute;
			inset: -4px;
		}
		.round.on {
			background: var(--accent);
			color: var(--on-accent);
		}
		.where,
		.where:hover,
		.tasks:hover {
			background: none;
		}
		.one {
			flex: 0 1 auto;
			height: 48px;
			margin-right: auto;
			padding: 0 4px;
			gap: 6px;
			font-weight: 500;
		}
		.one .name {
			color: var(--ink);
		}
		.one .of {
			padding: 5px 12px;
			border-radius: 999px;
			background: var(--tint);
		}
		.tasks {
			height: 48px;
			font-size: 15px;
			gap: 4px;
		}
	}
	/* the smallest phones: the project's name in place of its space's shape, whose colour it has */
	@media (max-width: 350px) {
		header {
			padding-inline: 6px;
		}
		.one:has(.of) > :global(:first-child:not(.name)) {
			display: none;
		}
		.one .of {
			padding-inline: 9px;
		}
	}
</style>
