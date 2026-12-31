import type { ProjectId, SpaceId } from '$lib/data/ids';
import type { DayParts } from '$lib/data/settings/AppSettings';
import type { HabitProgress, NewTask, Recurrence, Reminder, Task } from '$lib/data/tasks/Task';
import type { TaskMark } from '$lib/logic/tasks/TaskLanguage';
import type { LocalDate, LocalDateTime } from '$lib/logic/time';

/*
 * What the shared Kotlin/JS core (the `:core` module of this repository, imported as $core) does for the web: it reads
 * what is written on Add, it has the rules of repeats, streaks, reminders and deadlines, those on a note's text (two
 * versions joined, numbered lists) and on two changes of the same record, how Pallino Cloud is doing, the QR codes, the
 * files of a backup and the news of a version. Only plain values cross this boundary: no Kotlin object reaches Svelte
 * state, the SQLite worker or a sync message.
 */

/** A task's text as Add reads it: what it says, where each part is, and the same text with one part written anew. */
export interface ParsedTask {
	/** The text without what was read: the task's title ("Untitled task" when nothing is left). */
	readonly title: string;
	readonly durationMinutes: number | null;
	readonly recurrence: Recurrence | null;
	readonly dateSet: boolean;
	readonly dateWord: string | null;
	/** The time written ("domani sera alle 8" is 20:00), or else the part of the day's, as "20:00" or "5pm". */
	readonly time: string | null;
	readonly dateVal: string;
	readonly prio: number | null;
	readonly prioVal: string;
	/** The word after &, as typed; the store turns it into a project of the space. */
	readonly projectToken: string | null;
	/** The first #tags written, three at most. */
	readonly tags: string[];
	/** Every #tag written, past the first three too. */
	readonly tagsWritten: string[];
	readonly tagVal: string;
	readonly who: string | null;
	readonly whoVal: string;
	readonly deadlineSet: boolean;
	readonly deadlineWord: string | null;
	readonly deadlineVal: string;
	/** The deadline's time as it is read ("17:00", "5pm"), or null: none, or a deadline for the whole day. */
	readonly deadlineAt: string | null;
	readonly reminders: Reminder[];
	/** Feedback chips shown under the field, in the design's order. */
	readonly chips: string[];
	/** Each stretch read, with what it is, without the spaces around it: Add colours them as they are typed. */
	readonly marks: { mark: TaskMark; start: number; end: number }[];
	withDate(word: string | null): string;
	withTime(time: string | null): string;
	withoutDate(): string;
	withPrio(priority: number | null): string;
	withDuration(minutes: number | null): string;
	withProject(slug: string | null): string;
	withDeadline(day: string | null, time?: string | null): string;
	withReminder(token: string | null): string;
	withRepeat(phrase: string | null): string;
	withTag(tag: string): string;
	withoutTag(tag: string): string;
	withPerson(mention: string | null): string;
	/** The task the text describes, in [space]; the store gives it an id, its project and its person. */
	toTask(space: SpaceId): NewTask;
}

/** One occurrence of a repeating task completed: its next day, its statistics, and what happens to its subtasks. */
export interface OccurrencePlan {
	day: LocalDate;
	anchorDay: number;
	habit: HabitProgress;
	resetChild(day: LocalDate | null, recurring: boolean, reopen: (date: LocalDate | null) => void): void;
}

export interface RecurrenceCore {
	/** Strictly after [completed] for a fixed schedule; missed dates are skipped without creating tasks. */
	next(rule: Recurrence, scheduled: LocalDate, completed: LocalDate): LocalDate;
	/** No streak while the current occurrence is overdue; its best and total are never lost. */
	currentStreak(t: Pick<Task, 'habit' | 'day' | 'done'>, today: LocalDate): number;
	complete(rule: Recurrence, scheduled: LocalDate, today: LocalDate, previous: HabitProgress): OccurrencePlan;
}

export interface ReminderCore {
	/** When [t]'s reminders go off, each local minute once, in order; none for a task done or someone else's. */
	times(t: Pick<Task, 'day' | 'time' | 'who' | 'done' | 'reminders'>, lead: number | null): LocalDateTime[];
	/** Whether [t]'s deadline has gone by at [now]: from the minute after its time, or the day after a whole day. */
	deadlinePassed(t: Pick<Task, 'deadline' | 'deadlineTime'>, now: LocalDateTime): boolean;
}

/** [from]..[to] of a text replaced by [insert]. */
export interface TextPatch {
	from: number;
	to: number;
	insert: string;
}

export interface NumberedItem {
	/** The indent and the quote marks before the number: the same for the items of one list. */
	lead: string;
	number: number;
	/** Where the number is in the line. */
	from: number;
	to: number;
	delim: string;
}

/** The number of line [line] to be changed, at its place in the line. */
export interface NumberChange extends TextPatch {
	line: number;
}

export interface NoteTextCore {
	merge(base: string, mine: string, theirs: string): string;
	changes(current: string, next: string): TextPatch[];
	numberedItem(text: string): NumberedItem | null;
	numberedList(line: (i: number) => string, count: number, at: number): number[] | null;
	renumbered(line: (i: number) => string, items: number[], start: number): NumberChange[];
}

export interface QrCode {
	/** Modules a side (17 + 4 × version), without the quiet zone of four that a reader needs around it. */
	size: number;
	/** 1 to 40. */
	version: number;
	/** Whether the module at column [x], row [y] is dark. */
	dark(x: number, y: number): boolean;
}

export interface QrCore {
	maxBytes(): number;
	code(text: string, mask: number | null): QrCode;
}

/**
 * What of a task travels, the same way for each of the versions compared: "" and 0 for what isn't there, days as ISO
 * dates, [repeat] without its [anchorDay], [who] as it is seen here. The links are the account's ids; an empty [space]
 * says they aren't known (only of the version the two changes were made from).
 */
export interface TaskVersion {
	space: string;
	project: string;
	note: string;
	parent: string;
	title: string;
	desc: string;
	due: string;
	time: string;
	deadline: string;
	deadlineTime: string;
	repeat: string;
	anchorDay: number;
	who: string;
	prio: number;
	minutes: number;
	location: string;
	tags: string[];
	reminders: string[];
	done: boolean;
	started: boolean;
	habit: string;
	source: string;
}

/** What of a note isn't its text, as a [TaskVersion]. */
export interface NoteVersion {
	space: string;
	project: string;
	type: string;
	pinned: boolean;
	archived: boolean;
	tags: string[];
}

/** What a person is asked about when two changed it: a day with its time, a deadline with its own. */
export type AskedField = 'title' | 'due' | 'deadline' | 'recurrence' | 'who';

/** The rules that join two changes of a record (mergeCore): only the sync uses them. */
export interface MergeCore {
	/** Two texts of a note as one, each its title on the first line and its body. */
	words(base: string, mine: string, theirs: string): string;
	/**
	 * [mine] and [theirs], both from [base], as one: [later] when mine is the later of the two, [ask] when theirs is
	 * another person's. [asked]: the fields where theirs stays until the person says; [differs]: the result isn't theirs.
	 */
	task(base: TaskVersion, mine: TaskVersion, theirs: TaskVersion, later: boolean, ask: boolean): { task: TaskVersion; asked: AskedField[]; differs: boolean };
	/** Whether [theirs] says something [base] didn't, for who deleted [base]. */
	changedSince(base: TaskVersion, theirs: TaskVersion): boolean;
	note(base: NoteVersion, mine: NoteVersion, theirs: NoteVersion, later: boolean): { note: NoteVersion; differs: boolean };
}

/**
 * How Pallino Cloud is doing, which the ring around the user's initials says: no account here; no network; a network, yet
 * the server doesn't answer or refuses, or the session has ended; in step.
 */
export type CloudLink = 'off' | 'offline' | 'trouble' | 'online';

/** The files of a backup: the automatic ones, one a day, and the zip of one with pictures. Days are ISO ("2026-10-27"). */
export interface BackupCore {
	nameOf(day: string): string;
	/** The day an automatic backup was made, null for the name of another file. */
	dayOf(name: string): string | null;
	/** Whether one is to be made [today], with the files [made] so far. */
	due(on: boolean, hasUser: boolean, hasOwnData: boolean, made: string[], today: string): boolean;
	/** The automatic backups among [files], newest first. */
	list(files: string[]): string[];
	/** Those of [files] that are too many. */
	old(files: string[]): string[];
	/** The name of a backup's JSON in its zip. */
	readonly entry: string;
	/** The name of a picture in a zip, and the picture an entry of one holds: null for any other. */
	entryOf(file: string): string;
	pictureOf(entry: string): string | null;
	readonly maxPictureBytes: number;
}

/** What a version of Pallino brings, as whats-new.md says it: with no [version] it isn't out yet. */
export interface Release {
	version: string | null;
	/** ISO, as "2026-12-27". */
	day: string | null;
	news: { part: string; lines: string[] }[];
	/** The same for as long as it says the same. */
	mark: string;
}

export interface TaskCore {
	readonly backups: BackupCore;
	readonly recurrence: RecurrenceCore;
	readonly reminders: ReminderCore;
	readonly notes: NoteTextCore;
	readonly qr: QrCore;
	parse(text: string, now: LocalDateTime, dayParts?: DayParts): ParsedTask;
	/** [signedIn]: also with a session that has [ended]; [failed]: the last sync did. */
	cloudLink(signedIn: boolean, ended: boolean, network: boolean, failed: boolean): CloudLink;
	/**
	 * The project of a subtask in [own] once its parent has gone from [was] to [now], or to another space, whose projects
	 * [fits] tells.
	 */
	projectOfSubtask(own: ProjectId | null, was: ProjectId | null, now: ProjectId | null, fits: (id: ProjectId) => boolean): ProjectId | null;
	/** The versions of a whats-new.md, newest first. */
	releases(text: string): Release[];
}
