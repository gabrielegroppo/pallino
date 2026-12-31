import type { Release } from '$lib/logic/core/TaskCore';
import { loadTaskCore } from '$lib/logic/core/sharedCore';

/** Where this browser keeps the mark of the last news seen. */
const SEEN = 'pallino.news';

function seen(): string | null {
	try {
		return localStorage.getItem(SEEN);
	} catch {
		return null;
	}
}

/** `whats-new.md`, read by the shared core as Android's is; loaded when it is asked for, as few open it. */
async function readNews(): Promise<Release[]> {
	const [core, text] = await Promise.all([loadTaskCore(), import('../../../../whats-new.md?raw')]);
	return core.releases(text.default);
}

/** What's new (NewsViewModel.kt): the page that opens by itself once after an update, and from where the version is said. */
export class NewsViewModel {
	releases = $state.raw<Release[]>([]);
	isOpen = $state(false);
	/** An update brought something, not read yet: the page opens when it finds a free moment. */
	waiting = $state(false);
	private begun = false;

	constructor(private readonly read: () => Promise<Release[]> = readNews) {}

	/** Pallino starts for someone who used it already in this browser: what an update brought is to be shown, once. */
	async started() {
		if (this.begun) return;
		this.begun = true;
		this.releases = await this.read();
		this.waiting = this.releases.length > 0 && this.releases[0].mark !== seen();
	}

	/** Somebody is new here: there is nothing that is new to them. */
	async welcomed() {
		if (this.begun) return;
		this.begun = true;
		this.releases = await this.read();
		this.keepSeen();
	}

	async show() {
		if (this.releases.length === 0) this.releases = await this.read();
		this.isOpen = this.releases.length > 0;
	}

	close() {
		this.isOpen = false;
		this.keepSeen();
	}

	private keepSeen() {
		this.waiting = false;
		if (this.releases.length === 0) return;
		try {
			localStorage.setItem(SEEN, this.releases[0].mark);
		} catch {
			// a private window: nothing stays in it
		}
	}
}
