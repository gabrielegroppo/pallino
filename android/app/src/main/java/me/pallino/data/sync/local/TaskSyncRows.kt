package me.pallino.data.sync.local

import me.pallino.data.DataEditor
import me.pallino.data.NoteId
import me.pallino.data.ProjectId
import me.pallino.data.SpaceId
import me.pallino.data.Task
import me.pallino.data.TaskId
import me.pallino.data.local.DataDao
import me.pallino.data.local.TaskRowsWriter
import me.pallino.data.local.TaskSyncEntity
import me.pallino.data.sync.PendingTask
import me.pallino.data.sync.RecordLinks
import me.pallino.data.sync.RemoteTask
import me.pallino.data.sync.SyncDelta
import me.pallino.data.sync.SyncOutcome
import me.pallino.data.sync.TaskDataCodec
import me.pallino.data.sync.TaskDeletion
import me.pallino.data.tasks.ConflictKind
import me.pallino.data.tasks.TaskConflict
import me.pallino.data.tasks.local.KeptConflict
import me.pallino.data.tasks.local.TASK_CONFLICTS
import me.pallino.data.tasks.local.readTaskConflicts
import me.pallino.data.tasks.local.saveTaskConflicts
import me.pallino.data.tasks.part
import me.pallino.logic.sync.changedSince
import me.pallino.logic.sync.mergeTask
import kotlinx.serialization.json.JsonObject
import java.time.Instant

/**
 * The tasks' part of [RoomContentSyncStore], inside its transactions: what goes ([prepare]) and what comes ([apply]),
 * with task_sync as the bookkeeping. A task is one unit on the account, so there is one base and one mark per task, as
 * note_sync has for a note's header; one changed here and there since the same state is joined here, field by field
 * ([mergeTask]), and what two people did to the same thing is kept for the user to settle ([rememberConflicts]).
 */
internal object TaskSyncRows {
    private val CANONICAL_UUID = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")

    /** Whether [row]'s `raw` is the task a change here was made from. */
    private fun known(row: TaskSyncEntity) = row.onAccount && TaskDataCodec.json(row.raw) != null

    /** Whether the note of [row] isn't on the account yet, and goes once it can (not refused, not deleted). */
    private fun coming(pending: Boolean, onAccount: Boolean, deleted: Boolean, error: String?) = pending && !onAccount && !deleted && error == null

    /** See [me.pallino.data.sync.ContentSyncStore.prepareTasks]. */
    fun prepare(editor: DataEditor, dao: DataDao): List<PendingTask> {
        // an id the account can't take (not a UUID: the demo's, an old import's) gets one, once, with its subtasks
        val odd = (dao.tasksNeverSynced() + dao.pendingTaskSync().filter { it.deletedAt == null }.map { it.taskId })
            .filter { !CANONICAL_UUID.matches(it) }.distinct()
        odd.forEach { id -> if (editor.changeTaskId(TaskId(id), TaskId.new())) dao.deleteTaskSync(listOf(id)) }
        // tasks from before the sync, or made where it didn't run: their bookkeeping, of unknown age when it isn't known
        val never = dao.tasksNeverSynced()
        if (never.isNotEmpty()) {
            val at = never.chunked(500).flatMap { dao.tasks(it) }.associate { it.id to it.updatedAt }
            dao.upsertTaskSync(never.map { TaskSyncEntity(it, updatedAt = at[it] ?: Instant.EPOCH.toString()) })
        }
        val rows = dao.pendingTaskSync()
        val tasks = TaskRowsWriter.read(dao, rows.filter { it.deletedAt == null }.map { it.taskId }).mapValues { TaskRowsWriter.model(it.value) }
        val spaces = dao.spaceSync().filter { it.deletedAt == null && it.remoteId != null }.associateBy { it.spaceId }
        val projectRemote = dao.projectSync().filter { it.remoteId != null && it.deletedAt == null }.associate { it.projectId to it.remoteId!! }
        val notes = tasks.values.mapNotNull { it.noteId?.value }.distinct().chunked(500).flatMap { dao.noteSync(it) }.associateBy { it.noteId }
        val parents = tasks.values.mapNotNull { it.parentId?.value }.distinct().chunked(500).flatMap { dao.taskSync(it) }.associateBy { it.taskId }
        val pending = rows.mapNotNull { row ->
            if (row.deletedAt != null) {
                // what the account never had needs no word
                if (!row.onAccount) { dao.deleteTaskSync(listOf(row.taskId)); return@mapNotNull null }
                return@mapNotNull PendingTask(row.taskId, null, null, null, null, null, row.updatedAt, row.baseRevision, row.deletedAt, known(row))
            }
            val task = tasks[row.taskId] ?: return@mapNotNull null
            // its space isn't on the account yet: it goes after it
            val space = spaces[task.space.value] ?: return@mapNotNull null
            val raw = TaskDataCodec.json(row.raw)
            // `who` as it came while nobody here changed it; "me" waits for this account's membership in the space
            val who = raw?.takeIf { row.who != null && row.who == task.who }?.let(TaskDataCodec::who) ?: SpaceWho.of(space).wire(task.who) ?: return@mapNotNull null
            val note = task.noteId?.value?.let(notes::get)
            val parent = task.parentId?.value?.let(parents::get)
            PendingTask(
                task.id.value, space.remoteId, task.projectId?.let { projectRemote[it.value] }, task.noteId?.value, task.parentId?.value,
                TaskDataCodec.write(task, who, raw), row.updatedAt, row.baseRevision, null, known(row),
                waitsForNote = note?.takeIf { coming(it.pending || it.textPending, it.onAccount, it.deletedAt != null, it.error) }?.noteId,
                waitsForParent = parent?.takeIf { coming(it.pending, it.onAccount, it.deletedAt != null, it.error) }?.taskId,
            )
        }
        // tasks without a parent first, then subtasks: the account saves a link to what it hasn't got empty
        return pending.sortedBy { it.parentId != null }
    }

    /**
     * The tasks of [delta] and the outcomes of [sent], in the open transaction, after the spaces, projects and notes they
     * point to: what the account has goes here in one write per page (a row at a time, or through the editor when it has
     * read the tasks already), without being marked to send. What changed here and there is joined, and goes again when it
     * isn't what the account has; from a state not known here it stays as it is, and the later of the two will. Deleted on
     * the account: to the trash here. Returns the revision before which a task had to wait for its space, or null.
     */
    fun apply(editor: DataEditor, dao: DataDao, delta: SyncDelta, sent: List<PendingTask>, spaceIds: Map<String?, SpaceId>): Long? {
        val outcomes = delta.outcomes.filter { it.kind == "task" }
        if (delta.tasks.isEmpty() && delta.deletedTasks.isEmpty() && outcomes.isEmpty()) return null
        val ids = (delta.tasks.map { it.id } + delta.deletedTasks.map { it.id } + outcomes.map { it.id }).distinct()
        val rows = ids.chunked(500).flatMap { dao.taskSync(it) }.associateBy { it.taskId }
        val sentById = sent.associateBy { it.id }
        val projectIds = dao.projectSync().filter { it.remoteId != null && it.deletedAt == null }.associate { it.remoteId to ProjectId(it.projectId) }
        val who = dao.spaceSync().filter { it.deletedAt == null }.associate { SpaceId(it.spaceId) to SpaceWho.of(it) }
        val incoming = delta.tasks + outcomes.mapNotNull { it.task }
        // a row at a time, at the cost of the page (and of the parents it names); through the editor when it has read the tasks
        val byRows = !editor.tasksLoaded
        val parentIds = incoming.mapNotNull { it.parentId }
        val before = if (byRows) TaskRowsWriter.read(dao, (ids + parentIds).distinct()) else emptyMap()
        val here: Map<String, Task> = if (byRows) before.mapValues { TaskRowsWriter.model(it.value) } else editor.tasks.associateBy { it.id.value }
        // the notes they point to: here (applied before them in this transaction), and on the account
        val noteIds = (incoming.mapNotNull { it.noteId } + here.values.mapNotNull { it.noteId?.value }).distinct()
        val notesHere = noteIds.chunked(500).flatMap { dao.notes(it) }.mapTo(HashSet()) { it.id }
        val notesOnAccount = noteIds.chunked(500).flatMap { dao.noteSync(it) }.filter { it.onAccount && it.deletedAt == null }.mapTo(HashSet()) { it.noteId }
        val parentsOnAccount = here.values.mapNotNull { it.parentId?.value }.distinct().chunked(500).flatMap { dao.taskSync(it) }
            .filter { it.onAccount && it.deletedAt == null }.mapTo(HashSet()) { it.taskId }
        val taken = linkedMapOf<String, Task>()
        val stamps = mutableMapOf<String, String>()
        val written = linkedMapOf<String, TaskSyncEntity>()
        val toTrash = mutableListOf<TaskId>()
        val renew = mutableListOf<String>()
        val found = mutableListOf<TaskConflict>()
        // who last changed each task on the account, when it is another person
        val authors = mutableMapOf<String, String>()
        val spaceRemote = dao.spaceSync().filter { it.deletedAt == null && it.remoteId != null }.associate { it.spaceId to it.remoteId!! }
        val projectRemote = projectIds.entries.associate { (remote, id) -> id to remote!! }
        val nobody = SpaceWho(null, emptyList())
        val makers = Makers(dao)
        // who made each is known from any answer that has it, whatever becomes of the rest
        incoming.forEach { r -> rows[r.id]?.let { row -> makers.row(r, row).takeIf { it != row }?.let { written[r.id] = it } } }
        var blocked: Long? = null
        /** [data] as it was on the account, or went there, at [links]; its person as [seen] here. */
        fun versionOf(data: JsonObject, links: RecordLinks, seen: String) =
            TaskDataCodec.version(TaskDataCodec.read(data, Task(TaskId(""), SpaceId(""), "")).copy(who = seen), links)
        /** [t] here as the account would have it: what isn't there yet by its own id, which is nobody else's. */
        fun versionHere(t: Task) = TaskDataCodec.version(t, RecordLinks(
            spaceRemote[t.space.value] ?: t.space.value, t.projectId?.let { projectRemote[it] ?: it.value }.orEmpty(), t.noteId?.value.orEmpty(), t.parentId?.value.orEmpty(),
        ))
        fun unchanged(row: TaskSyncEntity?) = row != null && sentById[row.taskId]?.let { it.updatedAt == row.updatedAt && it.deletedAt == row.deletedAt } == true

        fun take(r: RemoteTask, answer: SyncOutcome?) {
            val outcome = answer != null
            val row = written[r.id] ?: rows[r.id]
            // applying is idempotent: what isn't past what is here is old
            if (!outcome && row != null && r.revision <= row.baseRevision) return
            val space = spaceIds[r.spaceId]
            if (space == null || editor.spaceOf(space) == null) {
                // its space comes later in the round, or is gone for this account
                if (r.revision <= delta.until && dao.spaceSync().none { it.remoteId == r.spaceId && it.deletedAt != null }) blocked = minOf(blocked ?: r.revision, r.revision)
                return
            }
            val acknowledged = outcome && unchanged(row)
            // the account kept (or set aside) what went; in a conflict it is still here to join
            val waiting = row?.takeIf { it.pending && !(acknowledged && answer?.code != CONFLICT) }
            val members = who[space] ?: nobody
            val whoHere = members.here(TaskDataCodec.who(r.data))
            val links = RecordLinks(r.spaceId, r.projectId.orEmpty(), r.noteId.orEmpty(), r.parentId.orEmpty())
            val theirs = versionOf(r.data, links, whoHere)
            // what a change here was made from: what the account had; or, changed again here before the answer, what went
            val went = sentById[r.id]?.takeIf { answer?.code == "settled" && it.data != null }
            val from = when {
                waiting == null -> null
                went != null -> versionOf(went.data!!, RecordLinks(went.spaceId.orEmpty(), went.projectId.orEmpty(), went.noteId.orEmpty(), went.parentId.orEmpty()),
                    members.here(TaskDataCodec.who(went.data)))
                known(waiting) -> TaskDataCodec.json(waiting.raw)!!.let { versionOf(it, RecordLinks.read(waiting.baseLinks), waiting.who ?: members.here(TaskDataCodec.who(it))) }
                else -> null
            }
            // not known: what this phone sends decides, the later of the two
            if (waiting != null && from == null) return
            val other = members.other(r.updatedBy)
            if (other != null) authors[r.id] = other
            val parentId = r.parentId
            val parentHere = parentId != null && (taken[parentId] ?: here[parentId]) != null
            val noteHere = r.noteId != null && r.noteId in notesHere
            // what it points to comes in the next round, before it (cloud/docs/API.md, «Il giro di pull»)
            if (!outcome && r.revision > delta.until && ((parentId != null && !parentHere) || (r.noteId != null && !noteHere))) return
            val now = makers.row(r, row).copy(
                baseRevision = maxOf(row?.baseRevision ?: 0, r.revision), raw = r.data.toString(), who = whoHere, error = null, baseLinks = links.ofTask(),
            )
            if (waiting?.deletedAt != null) {
                // deleted here: it stays so when nobody changed it since, or when this same account did, before. What
                // another person changed comes back, and the user says
                val later = other == null && isLater(waiting.deletedAt, r.updatedAt)
                if (later || !changedSince(from!!, theirs)) {
                    written[r.id] = now
                    return
                }
                if (other != null) found += TaskConflict(TaskId(r.id), ConflictKind.Deleted, theirs.title, space, other)
            }
            val envelope = Task(
                TaskId(r.id), space, "", projectId = r.projectId?.let { projectIds[it] },
                noteId = r.noteId?.takeIf { noteHere }?.let(::NoteId),
                // two levels: a subtask has no subtasks
                parentId = parentId?.takeIf { parentHere && (taken[it] ?: here[it])?.parentId == null }?.let(::TaskId),
            )
            var task = TaskDataCodec.read(r.data, envelope).copy(who = whoHere)
            // the account empties a link to what it hasn't got: one this phone has and the account doesn't yet stays here
            val old = taken[r.id] ?: here[r.id]
            if (acknowledged && old != null) {
                if (task.noteId == null && old.noteId != null && old.noteId.value !in notesOnAccount && old.noteId.value in notesHere) task = task.copy(noteId = old.noteId)
                if (task.parentId == null && old.parentId != null && old.parentId.value !in parentsOnAccount) task = task.copy(parentId = old.parentId)
            }
            var waits = false
            if (waiting != null && waiting.deletedAt == null && old != null) {
                // changed here and there since the same task: both in one. Where two people changed the same thing the
                // account's stays, and the user says
                val mine = versionHere(old)
                val joined = mergeTask(from!!, mine, theirs, isLater(waiting.updatedAt, r.updatedAt), ask = other != null)
                val v = joined.task
                val base = TaskDataCodec.read(from, old)
                val place = if (v.space == mine.space) old.space else space
                joined.asked.map(ConflictKind::of).mapTo(found) {
                    TaskConflict(TaskId(r.id), it, v.title, place, other.orEmpty(), base.part(it), old.part(it), task.part(it))
                }
                task = TaskDataCodec.read(v, task).copy(
                    space = place, projectId = if (v.project == mine.project) old.projectId else task.projectId,
                    noteId = if (v.note == mine.note) old.noteId else task.noteId, parentId = if (v.parent == mine.parent) old.parentId else task.parentId,
                )
                waits = joined.differs
            }
            val at = if (waits) waiting!!.updatedAt else r.updatedAt
            taken[r.id] = task
            stamps[r.id] = at
            written[r.id] = now.copy(updatedAt = at, deletedAt = null, pending = waits)
        }

        fun remove(d: TaskDeletion, answer: SyncOutcome?) {
            val outcome = answer != null
            val row = written[d.id] ?: rows[d.id]
            if (!outcome && row != null && d.revision <= row.baseRevision && row.deletedAt != null) return
            val acknowledged = outcome && unchanged(row)
            val old = here[d.id]
            if (row != null && old != null && row.pending && row.deletedAt == null && !(acknowledged && answer?.code != CONFLICT)) {
                // it can go back from its deletion
                fun again() { written[d.id] = row.copy(baseRevision = maxOf(row.baseRevision, d.revision)) }
                // deleted from here, and back out of the trash before the answer
                if (outcome && sentById[d.id]?.deletedAt != null) return again()
                // from a state not known: what this phone sends decides
                if (!known(row)) return
                val space = spaceIds[d.spaceId]?.takeIf { d.spaceId != null && editor.spaceOf(it) != null }
                val asks = space != null && who[space]?.shared == true && delta.spaces.deleted.none { it.id == d.spaceId }
                // only this account is there: the later of the two stays. With others, the user says; meanwhile it is in the trash
                if (!asks && isLater(row.updatedAt, d.deletedAt)) return again()
                if (asks) found += TaskConflict(old.id, ConflictKind.Gone, old.title, space)
            }
            if (here[d.id] != null || taken[d.id] != null) toTrash += TaskId(d.id)
            taken.remove(d.id)
            written[d.id] = (row ?: TaskSyncEntity(d.id, updatedAt = d.deletedAt)).copy(
                deletedAt = d.deletedAt, baseRevision = maxOf(row?.baseRevision ?: 0, d.revision), pending = false, error = null,
            )
        }

        outcomes.forEach { o ->
            val row = rows[o.id]
            when {
                o.task != null -> take(o.task, o)
                o.taskDeleted != null -> remove(o.taskDeleted, o)
                // a deletion of what the account doesn't have: nothing more to say
                o.code == "settled" -> if (row != null && row.deletedAt != null && unchanged(row)) written[o.id] = row.copy(pending = false)
                o.code == "id_taken" -> if (row != null && unchanged(row)) renew += o.id
                // refused as it is, or its space isn't this account's any more: kept here, not sent until it changes
                o.code == "invalid" || o.code == "invalid_space" ->
                    if (row != null && unchanged(row)) written[o.id] = row.copy(pending = false, error = o.reason ?: o.code)
            }
        }
        delta.tasks.forEach { take(it, null) }
        delta.deletedTasks.forEach { remove(it, null) }

        // the app's rules, then the bookkeeping over what their save marked
        if (byRows) {
            TaskRowsWriter.write(dao, taken.values, before, editor.today) { stamps[it] }
            editor.knowPeopleOf(taken.values)
        } else editor.takeTasks(taken.values.toList())
        val entries = if (toTrash.isEmpty()) emptyMap() else editor.trashTasks(toTrash)
        rememberConflicts(dao, found.map { KeptConflict(it, entries[it.task].takeIf { _ -> it.kind == ConflictKind.Gone }) }, here, taken, authors)
        renew.forEach { id -> if (editor.changeTaskId(TaskId(id), TaskId.new())) { written.remove(id); dao.deleteTaskSync(listOf(id)) } }
        if (written.isNotEmpty()) dao.upsertTaskSync(written.values.toList())
        return blocked
    }

    /**
     * The conflicts after an answer: those [found] now, and those there were, for the tasks it brought ([before] and
     * [after]). One whose value was changed here meanwhile is settled; the other's newer value takes the place of theirs
     * ([authors] by task), and one that is now what was put here settles it. Nothing is asked of a task that went, or of
     * one gone that is back.
     */
    private fun rememberConflicts(dao: DataDao, found: List<KeptConflict>, before: Map<String, Task>, after: Map<String, Task>, authors: Map<String, String>) {
        val known = readTaskConflicts(dao.meta(TASK_CONFLICTS))
        if (known.isEmpty() && found.isEmpty()) return
        val whole = setOf(ConflictKind.Gone, ConflictKind.Deleted)
        val kept = known.mapNotNull { k ->
            val c = k.conflict
            val id = c.task.value
            if (found.any { it.conflict.task == c.task && (it.conflict.kind == c.kind || it.conflict.kind in whole) }) return@mapNotNull null
            val was = before[id]
            val now = after[id]
            if (was == null || now == null || c.kind in whole) return@mapNotNull k
            if (was.part(c.kind) != c.theirs) return@mapNotNull null
            when (val theirs = now.part(c.kind)) {
                c.theirs -> k.copy(conflict = c.copy(title = now.title))
                c.mine -> null
                else -> k.copy(conflict = c.copy(title = now.title, theirs = theirs, by = authors[id] ?: c.by))
            }
        }
        val all = kept + found
        val there = all.map { it.conflict.task.value }.distinct().chunked(500).flatMap { dao.tasks(it) }.mapTo(HashSet()) { it.id }
        val left = all.filter { (it.conflict.task.value in there) != (it.conflict.kind == ConflictKind.Gone) }
        if (left != known) saveTaskConflicts(dao, left)
    }
}
