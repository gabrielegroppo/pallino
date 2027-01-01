import type { Flow } from '$lib/data/Flow';
import type { SpaceId } from '$lib/data/ids';

/** Two spaces made apart that the sync found with one name (SpaceNameConflict): the second had to take a number. */
export interface SpaceConflict {
	kept: SpaceId;
	keptName: string;
	renamed: SpaceId;
	renamedName: string;
}

/**
 * What became of the spaces the sync found with one name (SpaceConflictRepository.kt). It keeps them apart and nothing
 * mixes; whoever uses the app then decides.
 */
export interface SpaceConflictRepository {
	/** Those still to decide, without the ones changed meanwhile: a space renamed or deleted has decided. */
	observe(): Flow<SpaceConflict[]>;
	/** They stay two spaces, as they are now. */
	keepBoth(c: SpaceConflict): Promise<void>;
	/**
	 * What is in the renamed space moves to the kept one, and the renamed one goes to the trash. Only for two spaces of this
	 * account: one that another shares with it is theirs. False if it couldn't.
	 */
	merge(c: SpaceConflict): Promise<boolean>;
}
