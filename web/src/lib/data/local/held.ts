import type { NoteId, TaskId } from '$lib/data/ids';
import type { Database } from './Database';
import { LiveQuery } from './LiveQuery';

/*
 * What can't leave its space: in a space somebody else shares, a note or a task this account didn't make stays, and only
 * its owner moves it (sync.creators; on Android DataDao.noteHeld and tasksHeld). The account would undo the move.
 */

const BY_ANOTHER = "r.by_another AND s.role = 'member' AND s.deleted_at IS NULL";

export async function noteHeld(db: Database, id: NoteId): Promise<boolean> {
	const { rows } = await db.query(
		`SELECT 1 FROM notes n JOIN note_sync r ON r.note_id = n.id JOIN space_sync s ON s.space_id = n.space_id WHERE n.id = ? AND ${BY_ANOTHER}`,
		[id]
	);
	return rows.length > 0;
}

/** Those of [ids] that stay. */
export async function tasksHeld(db: Database, ids: TaskId[]): Promise<Set<TaskId>> {
	if (ids.length === 0) return new Set();
	const { rows } = await db.query(
		`SELECT t.id FROM tasks t JOIN task_sync r ON r.task_id = t.id JOIN space_sync s ON s.space_id = t.space_id
		 WHERE t.id IN (SELECT value FROM json_each(?)) AND ${BY_ANOTHER}`,
		[JSON.stringify(ids)]
	);
	return new Set(rows.map((r) => String(r[0]) as TaskId));
}

/** Whether a note, or a task, can go to another space, as it changes. Made for one screen: it stops with it. */
export const noteCanMove = (db: Database, id: NoteId) => new LiveQuery(db, ['notes', 'note_sync', 'space_sync'], async () => !(await noteHeld(db, id)), undefined, false);
export const taskCanMove = (db: Database, id: TaskId) => new LiveQuery(db, ['tasks', 'task_sync', 'space_sync'], async () => (await tasksHeld(db, [id])).size === 0, undefined, false);
