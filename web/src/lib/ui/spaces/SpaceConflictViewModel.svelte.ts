import type { SpaceConflict, SpaceConflictRepository } from '$lib/data/spaces/SpaceConflict';
import type { SpaceRepository } from '$lib/data/spaces/SpaceRepository';
import { combine, type Flow } from '$lib/data/Flow';
import type { SharedSpace } from '$lib/data/sync/local/SqliteSyncStore';

export interface SpaceConflictUiState {
	conflict: SpaceConflict;
	/** What a merge would do to the projects of the renamed one. */
	moves: { project: string; joins: string | null }[];
	/** Who else is in the one kept: they would see what moves there. */
	others: string[];
}

/** Asks, one at a time, what to do with the spaces the sync found with one name (SpaceConflictViewModel.kt). */
export class SpaceConflictViewModel {
	private next = $state.raw<SpaceConflictUiState | null>(null);
	/** Put off (Esc, a click outside): asked again the next time Pallino opens. */
	private later = $state(false);
	busy = $state(false);
	current = $derived(this.later ? null : this.next);
	private readonly stop: () => void;

	constructor(
		private readonly conflicts: SpaceConflictRepository,
		private readonly spaces: SpaceRepository,
		sharing: Flow<SharedSpace[]>,
		private readonly toast: (message: string) => void
	) {
		let asked = 0;
		// who is in a space may be known, or change, after the question has come up
		this.stop = combine(conflicts.observe(), sharing, ([next], all) => ({ next, shared: all.find((s) => s.spaceId === next?.kept) })).subscribe(async ({ next, shared }) => {
			const mine = ++asked;
			const moves = next ? await spaces.movePlan(next.renamed, next.kept) : [];
			const others = shared ? shared.members.filter((m) => m.id !== shared.membershipId).map((m) => m.name) : [];
			if (mine === asked) this.next = next ? { conflict: next, moves, others } : null;
		});
	}

	dispose() {
		this.stop();
	}

	/** The dialog says so however it closes: only with a question in it was it put off, and not once answered. */
	putOff() {
		if (this.current) this.later = true;
	}

	/** Answers the one shown: [merge] them, or keep both as they are. */
	async answer(merge: boolean) {
		const c = this.current?.conflict;
		if (!c || this.busy) return;
		this.busy = true;
		try {
			if (!merge) await this.conflicts.keepBoth(c);
			else this.toast((await this.conflicts.merge(c)) ? `Merged into “${c.keptName}”` : 'Those spaces couldn’t be merged');
		} finally {
			this.busy = false;
		}
	}
}
