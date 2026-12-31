import { forgetPlaces } from '$lib/ui/notes/notePlace';
import { forgetLocks } from '$lib/ui/notes/noteLocks';
import type { AppContainer } from '$lib/app/AppContainer';
import { DEFAULT_SETTINGS, type AppSettings } from '$lib/data/settings/AppSettings';
import { pictureBytes } from '$lib/ui/notes/pictures';
import { profilePhoto } from '$lib/ui/you/profilePhoto.svelte';
import type { AutoBackupRepository } from '$lib/data/transfer/AutoBackups';
import type { SavedFile } from '$lib/data/transfer/NoteBundle';
import type { ImportSummary } from '$lib/data/transfer/TransferRepository';
import type { Space } from '$lib/data/spaces/Space';
import { isoDate, type LocalDate } from '$lib/logic/time';
import type { NoteFormat } from '$lib/data/transfer/NoteFiles';

export interface StorageInfo {
	where: string;
	persisted: boolean | null;
	usage: number | null;
	leader: boolean;
	sqlite: string;
}

export interface ProfileUiState {
	settings: AppSettings;
	spaces: Space[];
	storage: StorageInfo | null;
}

/** Profile & settings (ui/profile/ProfileViewModel.kt): who you are, preferences, data in and out. */
export class ProfileViewModel {
	uiState = $state.raw<ProfileUiState>({ settings: DEFAULT_SETTINGS, spaces: [], storage: null });
	private readonly stops: (() => void)[] = [];

	constructor(private readonly app: AppContainer) {
		const set = (patch: Partial<ProfileUiState>) => (this.uiState = { ...this.uiState, ...patch });
		this.stops.push(
			app.settings.observeSettings().subscribe((settings) => set({ settings })),
			app.spaces.observeSpaces().subscribe((spaces) => set({ spaces }))
		);
		void this.loadStorage();
	}

	dispose() {
		this.stops.forEach((s) => s());
	}

	private async loadStorage() {
		const info = await this.app.ready;
		const persisted = (await navigator.storage?.persisted?.().catch(() => null)) ?? null;
		const estimate = await navigator.storage?.estimate?.().catch(() => null);
		this.uiState = {
			...this.uiState,
			storage: {
				where: info.storage === 'opfs-sahpool' ? "This browser's private storage (OPFS)" : 'Memory only: gone when the window closes',
				persisted,
				usage: estimate?.usage ?? null,
				leader: this.app.db.isLeader,
				sqlite: info.sqlite
			}
		};
	}

	async askPersistence() {
		await navigator.storage?.persist?.().catch(() => false);
		await this.loadStorage();
	}

	update(change: (s: AppSettings) => AppSettings) {
		return this.app.settings.update(change);
	}

	/** Everything, with the pictures: those not here are asked of the account. */
	backup(): Promise<SavedFile> {
		return this.app.transfer.backupFile((space, file) => pictureBytes(this.app, space, file));
	}

	/** The backup in [file] added to what is here, as the phone's Import. */
	async importBackup(file: File): Promise<ImportSummary> {
		return this.app.transfer.importBackup(new Uint8Array(await file.arrayBuffer()));
	}

	get autoBackups(): AutoBackupRepository {
		return this.app.autoBackups;
	}

	get today(): LocalDate {
		return this.app.clock.today();
	}

	/** Everything here replaced with the automatic backup of [day]; false when it isn't there any more. */
	async restoreAutoBackup(day: LocalDate): Promise<boolean> {
		if (!(await this.app.autoBackups.restore(day))) return false;
		// signed in, the account's comes again and joins it
		void this.app.cloud.syncNow();
		return true;
	}

	async loadDemo(): Promise<ImportSummary> {
		const demo = (await import('../../../../demo/pallino-demo.json?raw')).default;
		return this.app.transfer.importBackup(demo);
	}

	async exportNotes(format: NoteFormat): Promise<{ name: string; bytes: Uint8Array; missing: number }> {
		const saved = await this.app.transfer.exportNotes(format, (space, file) => pictureBytes(this.app, space, file));
		return { name: `pallino-notes-${format}-${isoDate(this.app.clock.today())}.zip`, ...saved };
	}

	async databaseFile(): Promise<Uint8Array> {
		return this.app.db.exportFile();
	}

	/** Everything here goes, and this browser signs out of Pallino Cloud (the account stays), as on the phone. */
	async erase() {
		const signedIn = await new Promise<boolean>((resolve) => {
			let done = false;
			const stop = this.app.cloud.observeAccount().subscribe((a) => {
				if (done) return;
				done = true;
				resolve(a.kind !== 'signedOut');
			});
			queueMicrotask(stop);
		});
		if (signedIn) await this.app.cloud.signOut();
		// where its notes were left, and how they were shown, go with them
		forgetPlaces();
		forgetLocks();
		profilePhoto.remove();
		await this.app.transfer.eraseAll();
		await this.app.attachments.forgetAll();
	}
}
