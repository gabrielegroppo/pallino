import type { AttachmentRepository } from '$lib/data/attachments/AttachmentRepository';
import { BrowserAttachmentRepository } from '$lib/data/attachments/local/BrowserAttachmentRepository';
import { database, type Database } from '$lib/data/local/Database';
import { LocalStore } from '$lib/data/local/LocalStore';
import type { NoteRepository } from '$lib/data/notes/NoteRepository';
import { SqliteNoteRepository } from '$lib/data/notes/local/SqliteNoteRepository';
import type { ProjectRepository } from '$lib/data/projects/ProjectRepository';
import { SqliteProjectRepository } from '$lib/data/projects/local/SqliteProjectRepository';
import type { SettingsRepository } from '$lib/data/settings/SettingsRepository';
import { SqliteSettingsRepository } from '$lib/data/settings/local/SqliteSettingsRepository';
import type { SpaceRepository } from '$lib/data/spaces/SpaceRepository';
import { SqliteSpaceRepository, spaceStatements } from '$lib/data/spaces/local/SqliteSpaceRepository';
import type { TaskRepository } from '$lib/data/tasks/TaskRepository';
import type { SpaceConflictRepository } from '$lib/data/spaces/SpaceConflict';
import { SyncedSpaceConflicts } from '$lib/data/spaces/local/SyncedSpaceConflicts';
import type { TaskConflictRepository } from '$lib/data/tasks/TaskConflict';
import { SqliteTaskRepository } from '$lib/data/tasks/local/SqliteTaskRepository';
import { SyncedTaskConflicts } from '$lib/data/tasks/local/SyncedTaskConflicts';
import { dayClock, systemClock, type Clock } from '$lib/data/time/Clock';
import type { AutoBackupRepository } from '$lib/data/transfer/AutoBackups';
import type { TransferRepository } from '$lib/data/transfer/TransferRepository';
import { BrowserAutoBackups } from '$lib/data/transfer/local/BrowserAutoBackups';
import { SqliteTransferRepository } from '$lib/data/transfer/local/SqliteTransferRepository';
import type { TrashRepository } from '$lib/data/trash/TrashRepository';
import { SqliteTrashRepository } from '$lib/data/trash/local/SqliteTrashRepository';
import { newSpaceId } from '$lib/data/ids';
import type { OpenResult } from '$lib/data/local/protocol';
import { parseIsoDate } from '$lib/logic/time';
import { cloudContainer, type CloudContainer } from './CloudContainer';
import { keepDailyBackup } from './dailyBackup';

/**
 * One instance of each repository, the clock and the database, wired once (PallinoApp/AppContainer on Android).
 * ViewModels get what they need from here; nobody else builds a repository.
 */
export interface AppContainer {
	db: Database;
	clock: Clock;
	tasks: TaskRepository;
	/** What two people did to the same task, for this one to settle. */
	conflicts: TaskConflictRepository;
	spaceConflicts: SpaceConflictRepository;
	notes: NoteRepository;
	spaces: SpaceRepository;
	projects: ProjectRepository;
	settings: SettingsRepository;
	trash: TrashRepository;
	transfer: TransferRepository;
	/** The full backups this browser makes by itself, one a day. */
	autoBackups: AutoBackupRepository;
	/** The pictures added to the notes in this browser. */
	attachments: AttachmentRepository;
	/** Pallino Cloud: the account, the sync, sharing, the versions of notes. */
	cloud: CloudContainer;
	/** Where the data is kept, once the database is open. */
	ready: Promise<OpenResult>;
}

/** A fixed day for the demo and the tests: `?today=2026-11-04`, kept for the tab. */
function clockFromUrl(): Clock {
	try {
		const param = new URL(location.href).searchParams.get('today');
		if (param) sessionStorage.setItem('pallino.today', param);
		const day = parseIsoDate(param ?? sessionStorage.getItem('pallino.today'));
		if (day != null) return dayClock(day);
	} catch {
		// no storage (a private window): the real day
	}
	return systemClock;
}

/**
 * What this browser kept outside the database for features that are gone, and nothing could take away any more: the keys
 * for AI in the cloud above all.
 */
function forgetRemoved() {
	try {
		for (const key of ['pallino.aiKey', 'pallino.aiKey.mistral', 'pallino.pomodoro', 'pallino.pomodoro.announced']) localStorage.removeItem(key);
	} catch {
		// storage off: nothing was kept
	}
}

let container: AppContainer | null = null;

export function app(): AppContainer {
	if (container) return container;
	const db = database();
	const clock = clockFromUrl();
	const store = new LocalStore(db, clock);
	const projects = new SqliteProjectRepository(store);
	const spaces = new SqliteSpaceRepository(store);
	const notes = new SqliteNoteRepository(store, projects);
	const trash = new SqliteTrashRepository(store);
	const ready = (async () => {
		const info = await db.info();
		// a new start: Personal alone, as on the phone
		const { rows } = await db.query('SELECT COUNT(*) FROM spaces');
		if (Number(rows[0][0]) === 0) await db.transaction(spaceStatements({ id: newSpaceId(), name: 'Personal', palette: 1, prompt: '', people: [] }, 0));
		void trash.dropOld();
		// ask the browser to keep the data even when the disk fills up (docs/WEB.md §3)
		if (info.storage === 'opfs-sahpool') void navigator.storage?.persist?.().catch(() => false);
		return info;
	})();
	const settings = new SqliteSettingsRepository(store);
	const attachments = new BrowserAttachmentRepository(store);
	// what no note shows any more, once the app is at rest; one tab does it
	db.onLeader(() => void setTimeout(() => void attachments.forgetUnused().catch(() => 0), 30_000));
	const tasks = new SqliteTaskRepository(store, projects, spaces);
	notes.tasks = tasks;
	forgetRemoved();
	const cloud = cloudContainer(db, settings);
	const transfer = new SqliteTransferRepository(store, notes, projects, attachments);
	const autoBackups = new BrowserAutoBackups(store, transfer);
	// in a window that can't keep data there is nothing to keep a copy of
	void ready.then((info) => info.storage !== 'memory' && keepDailyBackup(db, autoBackups)).catch(() => {});
	container = {
		db,
		clock,
		tasks,
		conflicts: new SyncedTaskConflicts(store, tasks, trash, (task, kind) => cloud.conflictSettled(task, kind)),
		spaceConflicts: new SyncedSpaceConflicts(store, spaces, (renamed) => cloud.spaceSettled(renamed)),
		notes,
		spaces,
		projects,
		settings,
		trash,
		transfer,
		autoBackups,
		attachments,
		cloud,
		ready
	};
	return container;
}
