@file:OptIn(ExperimentalJsExport::class)

import me.pallino.logic.sync.NoteVersion
import me.pallino.logic.sync.TaskVersion

/**
 * JS boundary of the rules that join two changes of a task or a note: plain objects with the fields of [TaskVersion]
 * and [NoteVersion], in and out; lists are arrays.
 */

private fun Any?.strings(): List<String> = unsafeCast<Array<String>>().asList()

private fun taskVersion(o: dynamic) = TaskVersion(
    space = o.space, project = o.project, note = o.note, parent = o.parent, title = o.title, desc = o.desc,
    due = o.due, time = o.time, deadline = o.deadline, deadlineTime = o.deadlineTime, repeat = o.repeat,
    anchorDay = o.anchorDay, who = o.who, prio = o.prio, minutes = o.minutes, location = o.location,
    tags = (o.tags as Any?).strings(), reminders = (o.reminders as Any?).strings(), done = o.done, started = o.started,
    habit = o.habit, source = o.source,
)

private fun noteVersion(o: dynamic) = NoteVersion(
    space = o.space, project = o.project, type = o.type, pinned = o.pinned, archived = o.archived, tags = (o.tags as Any?).strings(),
)

/** { task, asked, differs }: asked has the names of the fields on the wire. */
@JsExport
fun mergeTask(base: dynamic, mine: dynamic, theirs: dynamic, later: Boolean, ask: Boolean): dynamic {
    val merged = me.pallino.logic.sync.mergeTask(taskVersion(base), taskVersion(mine), taskVersion(theirs), later, ask)
    val t = merged.task
    val task: dynamic = js("({})")
    task.space = t.space
    task.project = t.project
    task.note = t.note
    task.parent = t.parent
    task.title = t.title
    task.desc = t.desc
    task.due = t.due
    task.time = t.time
    task.deadline = t.deadline
    task.deadlineTime = t.deadlineTime
    task.repeat = t.repeat
    task.anchorDay = t.anchorDay
    task.who = t.who
    task.prio = t.prio
    task.minutes = t.minutes
    task.location = t.location
    task.tags = t.tags.toTypedArray()
    task.reminders = t.reminders.toTypedArray()
    task.done = t.done
    task.started = t.started
    task.habit = t.habit
    task.source = t.source
    val out: dynamic = js("({})")
    out.task = task
    out.asked = merged.asked.map { it.key }.toTypedArray()
    out.differs = merged.differs
    return out
}

@JsExport
fun changedSince(base: dynamic, theirs: dynamic): Boolean = me.pallino.logic.sync.changedSince(taskVersion(base), taskVersion(theirs))

/** { note, differs }. */
@JsExport
fun mergeNote(base: dynamic, mine: dynamic, theirs: dynamic, later: Boolean): dynamic {
    val merged = me.pallino.logic.sync.mergeNote(noteVersion(base), noteVersion(mine), noteVersion(theirs), later)
    val n = merged.note
    val note: dynamic = js("({})")
    note.space = n.space
    note.project = n.project
    note.type = n.type
    note.pinned = n.pinned
    note.archived = n.archived
    note.tags = n.tags.toTypedArray()
    val out: dynamic = js("({})")
    out.note = note
    out.differs = merged.differs
    return out
}
