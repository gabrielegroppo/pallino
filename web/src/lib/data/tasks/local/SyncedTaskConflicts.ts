import { combine, first, mapped, type Flow } from '$lib/data/Flow';
import type { SpaceId, TaskId } from '$lib/data/ids';
import { LiveQuery } from '$lib/data/local/LiveQuery';
import type { LocalStore } from '$lib/data/local/LocalStore';
import { TASK_CONFLICTS } from '$lib/data/sync/local/syncKeys';
import { readConflicts, type StoredConflict } from '$lib/data/sync/local/taskConflicts';
import type { TrashRepository } from '$lib/data/trash/TrashRepository';
import { conflictPart, samePart, type TaskConflict, type TaskConflictRepository } from '../TaskConflict';
import type { TaskRepository } from '../TaskRepository';

/** The conflicts the sync left (SqliteSyncStore, TASK_CONFLICTS), settled with the changes the person could make by hand. */
export class SyncedTaskConflicts implements TaskConflictRepository {
	private readonly stored: Flow<StoredConflict[]>;
	private readonly open: Flow<StoredConflict[]>;

	constructor(
		store: LocalStore,
		private readonly tasks: TaskRepository,
		private readonly trash: TrashRepository,
		/** The sync's store forgets the conflict (SqliteSyncStore.settled). */
		private readonly settled: (task: string, kind: string) => Promise<void>
	) {
		this.stored = new LiveQuery(store.db, ['meta'], async () => {
			const { rows } = await store.db.query('SELECT value FROM meta WHERE `key` = ?', [TASK_CONFLICTS]);
			return readConflicts(rows[0]?.[0] as string | undefined);
		});
		this.open = combine(combine(this.stored, tasks.observeTasks(), (all, now) => ({ all, now })), trash.observeTrash(), ({ all, now }, entries) => {
			if (all.length === 0) return all;
			const byId = new Map(now.map((t) => [t.id as string, t]));
			// one whose value was changed here since is settled already: the sync hasn't said so yet
			return all.filter((c) => {
				const t = byId.get(c.task);
				if (c.kind === 'gone') return !t && entries.some((e) => e.id === c.trash);
				return t != null && samePart(conflictPart(t, c.kind), c.theirs);
			});
		});
	}

	observe(): Flow<TaskConflict[]> {
		return mapped(this.open, (all) => all.map((c) => ({ ...c, task: c.task as TaskId, space: c.space as SpaceId })));
	}

	async settle(c: TaskConflict, mine: boolean): Promise<void> {
		if (mine) await this.keepMine(c);
		await this.settled(c.task, c.kind);
	}

	private async keepMine(c: TaskConflict) {
		if (c.kind === 'gone') {
			const entry = (await first(this.stored)).find((x) => x.task === c.task && x.kind === 'gone')?.trash;
			if (entry != null) await this.trash.restore(entry);
			return;
		}
		if (c.kind === 'deleted') return void (await this.tasks.deleteKeepingSubtasks(c.task));
		const t = (await first(this.tasks.observeTasks())).find((x) => x.id === c.task);
		if (t) await this.tasks.update({ ...t, ...c.mine });
	}
}
