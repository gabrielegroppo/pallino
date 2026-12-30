import type { TaskId } from '$lib/data/ids';
import type { TaskConflict, TaskConflictRepository } from '$lib/data/tasks/TaskConflict';

const keyOf = (c: TaskConflict) => `${c.kind} ${c.task}`;

/** The conflicts to settle, one at a time (ui/tasks/TaskConflictViewModel.kt): one put off waits in its task and in Profile. */
export class TaskConflictViewModel {
	all = $state.raw<TaskConflict[]>([]);
	/** The ones put off, until this page is loaded again. */
	private later = $state.raw<ReadonlySet<string>>(new Set());
	busy = $state(false);
	/** Asked for by who uses the app: shown at once, whatever is open. */
	wanted = $state(false);
	/** The one to show: the first not put off. */
	current = $derived(this.all.find((c) => !this.later.has(keyOf(c))) ?? null);
	private readonly stop: () => void;

	constructor(private readonly conflicts: TaskConflictRepository) {
		this.stop = conflicts.observe().subscribe((all) => (this.all = all));
	}

	dispose() {
		this.stop();
	}

	of(task: TaskId): TaskConflict[] {
		return this.all.filter((c) => c.task === task);
	}

	async settle(c: TaskConflict, mine: boolean) {
		if (this.busy) return;
		this.busy = true;
		try {
			await this.conflicts.settle(c, mine);
		} finally {
			this.busy = false;
		}
	}

	/** Not now: none of those there are is asked again until [ask]. */
	putOff() {
		this.wanted = false;
		this.later = new Set([...this.later, ...this.all.map(keyOf)]);
	}

	/** Asks again: those of [task], or all. */
	ask(task: TaskId | null = null) {
		this.wanted = true;
		const again = new Set(this.all.filter((c) => task == null || c.task === task).map(keyOf));
		this.later = new Set([...this.later].filter((k) => !again.has(k)));
	}
}
