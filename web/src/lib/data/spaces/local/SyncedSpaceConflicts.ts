import { combine, type Flow } from '$lib/data/Flow';
import { LiveQuery } from '$lib/data/local/LiveQuery';
import type { LocalStore } from '$lib/data/local/LocalStore';
import { SPACE_CONFLICTS } from '$lib/data/sync/local/syncKeys';
import { readSpaceConflicts, type StoredSpaceConflict } from '$lib/data/sync/local/spaceConflicts';
import type { Space } from '../Space';
import type { SpaceConflict, SpaceConflictRepository } from '../SpaceConflict';
import type { SpaceRepository } from '../SpaceRepository';

/** The two spaces of [c] here, if both still have the names they had. */
function stillThere(c: StoredSpaceConflict, spaces: Space[]): SpaceConflict[] {
	const find = (id: string | undefined, name: string) => spaces.find((s) => (id == null || s.id === id) && s.name === name);
	const [kept, renamed] = [find(c.keptId, c.kept), find(c.renamedId, c.renamed)];
	return kept && renamed && kept !== renamed ? [{ kept: kept.id, keptName: kept.name, renamed: renamed.id, renamedName: renamed.name }] : [];
}

/** The ones the sync left (SqliteSyncStore, SPACE_CONFLICTS). A merge is a deletion that moves the content: the sync sends it as one. */
export class SyncedSpaceConflicts implements SpaceConflictRepository {
	private readonly open: Flow<SpaceConflict[]>;

	constructor(
		store: LocalStore,
		private readonly spaces: SpaceRepository,
		/** The sync's store forgets the conflict (SqliteSyncStore.spaceSettled). */
		private readonly settled: (renamed: string) => Promise<void>
	) {
		const stored = new LiveQuery(store.db, ['meta'], async () => {
			const { rows } = await store.db.query('SELECT value FROM meta WHERE `key` = ?', [SPACE_CONFLICTS]);
			return readSpaceConflicts(rows[0]?.[0] as string | undefined);
		});
		this.open = combine(stored, spaces.observeSpaces(), (all, now) => all.flatMap((c) => stillThere(c, now)));
	}

	observe(): Flow<SpaceConflict[]> {
		return this.open;
	}

	keepBoth(c: SpaceConflict): Promise<void> {
		return this.settled(c.renamedName);
	}

	async merge(c: SpaceConflict): Promise<boolean> {
		const merged = (await this.spaces.delete(c.renamed, c.kept)) != null;
		await this.settled(c.renamedName);
		return merged;
	}
}
