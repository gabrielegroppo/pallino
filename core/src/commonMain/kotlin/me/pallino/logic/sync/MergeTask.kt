package me.pallino.logic.sync

import me.pallino.data.tasks.capTags
import me.pallino.logic.notes.mergeText

/*
 * Two changes of the same task or note's header made from the same state, one here and one that came meanwhile from the
 * account, joined field by field (cloud/docs/DATA.md, "Due modifiche dello stesso record"). A field only one of them
 * changed takes that change; the same value from both is no conflict. A field both changed, each to something else:
 *
 * - tags, reminders: what each added and took out;
 * - the description: as a note's text ([mergeText]);
 * - title, day, deadline, repeat and who it is for ([AskedField]): the one that got to the account first stays, and the
 *   person is asked, when who wrote it is someone else; between two devices of the same person the later change stays;
 * - anything else: the later change stays, and nobody is asked.
 *
 * Pure: the host reads and writes the records, and says which change is the later and whether to ask.
 */

/**
 * What of a task travels, normalized by the host the same way for each version: "" and 0 for what isn't there, days as
 * ISO dates, [repeat] without its anchor. [who] is as the host shows it ("me", a name), because a membership changes
 * with the space. The links are the account's ids; an empty [space] says they aren't known, which only a base can be.
 * Not a data class: what one brings along in the web's JavaScript weighs more than the rules.
 */
class TaskVersion(
    val space: String = "",
    val project: String = "",
    val note: String = "",
    val parent: String = "",
    val title: String = "",
    val desc: String = "",
    val due: String = "",
    val time: String = "",
    val deadline: String = "",
    val deadlineTime: String = "",
    val repeat: String = "",
    val anchorDay: Int = 0,
    val who: String = "",
    val prio: Int = 4,
    val minutes: Int = 0,
    val location: String = "",
    val tags: List<String> = emptyList(),
    val reminders: List<String> = emptyList(),
    val done: Boolean = false,
    val started: Boolean = false,
    val habit: String = "",
    val source: String = "",
) {
    internal val links get() = listOf(space, project, note, parent)

    /** All the rest; of the tags, those a task has room for. */
    internal val content get() = listOf(
        title, desc, due, time, deadline, deadlineTime, repeat, anchorDay, who, prio, minutes, location, capTags(tags), reminders, done, started, habit, source,
    )

    override fun equals(other: Any?) = other is TaskVersion && links == other.links && content == other.content
    override fun hashCode() = content.hashCode()
}

/** What a person is asked about, with its name on the wire: a day goes with its time, a deadline with its own. */
enum class AskedField(val key: String) { Title("title"), Day("due"), Deadline("deadline"), Repeat("recurrence"), Who("who") }

/** [task] as it becomes; [asked]: where the account's value stayed and mine waits for an answer; [differs]: from the account's, so it has to go. */
class MergedTask(val task: TaskVersion, val asked: List<AskedField>, val differs: Boolean)

/** A field, or several that go together: what only one changed is that; what both did is the later's ([later]: mine). */
private fun <T> joined(base: T, mine: T, theirs: T, later: Boolean): T =
    if (mine == base || (theirs != base && !later)) theirs else mine

/** What each added to a list and took out of it: the account's first, then mine. */
private fun joinedLists(base: List<String>, mine: List<String>, theirs: List<String>, key: (String) -> String = { it }): List<String> {
    if (mine == base || theirs == base) return joined(base, mine, theirs, false)
    fun keys(list: List<String>) = list.map(key)
    val before = keys(base)
    val now = keys(mine)
    val there = keys(theirs)
    return theirs.filter { key(it) in now || key(it) !in before } + mine.filter { key(it) !in there && key(it) !in before }
}

// the ones the account had first: with no room for all, those written here last are left out, as in the app
private fun joinedTags(base: List<String>, mine: List<String>, theirs: List<String>): List<String> =
    capTags(joinedLists(capTags(base), capTags(mine), capTags(theirs)) { it.lowercase() })

/** [mine] and [theirs], both from [base]; [later]: mine is the later of the two; [ask]: theirs is another person's. */
fun mergeTask(base: TaskVersion, mine: TaskVersion, theirs: TaskVersion, later: Boolean, ask: Boolean): MergedTask {
    val asked = ArrayList<AskedField>()
    fun <T> important(field: AskedField, was: T, here: T, there: T): T {
        val both = ask && here != was && there != was && here != there
        if (both) asked += field
        return joined(was, here, there, later && !both)
    }

    // the links are of a space: they come from the side whose space it is, one by one only when both are in the same
    val known = base.space.isNotEmpty()
    val last = if (later) mine else theirs
    val space = if (known) joined(base.space, mine.space, theirs.space, later) else last.space
    val from = if (mine.space == theirs.space) last else if (space == mine.space) mine else theirs
    fun link(was: String, here: String, there: String, chosen: String): String =
        if (known && mine.space == theirs.space) joined(was, here, there, later) else chosen

    val title = important(AskedField.Title, base.title, mine.title, theirs.title)
    var day = important(AskedField.Day, base.due to base.time, mine.due to mine.time, theirs.due to theirs.time)
    val deadline = important(
        AskedField.Deadline, base.deadline to base.deadlineTime, mine.deadline to mine.deadlineTime, theirs.deadline to theirs.deadlineTime,
    )
    val repeat = important(AskedField.Repeat, base.repeat, mine.repeat, theirs.repeat)
    // a task that repeats has a day: the one it had where the repeat comes from
    if (repeat.isNotEmpty() && day.first.isEmpty()) {
        day = if (repeat == theirs.repeat && theirs.due.isNotEmpty()) theirs.due to theirs.time else mine.due to mine.time
    }
    // the day of the month a repeat goes back to is that day's: none (the host finds it) for a day of one and a repeat of the other
    fun anchors(v: TaskVersion) = v.repeat == repeat && v.due == day.first
    val anchor = when {
        repeat.isEmpty() -> 0
        anchors(theirs) -> if (anchors(mine)) joined(base.anchorDay, mine.anchorDay, theirs.anchorDay, later) else theirs.anchorDay
        else -> if (anchors(mine)) mine.anchorDay else 0
    }

    val task = TaskVersion(
        space = space,
        project = link(base.project, mine.project, theirs.project, from.project),
        note = link(base.note, mine.note, theirs.note, from.note),
        parent = link(base.parent, mine.parent, theirs.parent, from.parent),
        title = title,
        desc = if (mine.desc == base.desc || theirs.desc == base.desc) joined(base.desc, mine.desc, theirs.desc, later) else mergeText(base.desc, mine.desc, theirs.desc),
        due = day.first,
        time = day.second,
        deadline = deadline.first,
        deadlineTime = deadline.second,
        repeat = repeat,
        anchorDay = anchor,
        who = important(AskedField.Who, base.who, mine.who, theirs.who),
        prio = joined(base.prio, mine.prio, theirs.prio, later),
        minutes = joined(base.minutes, mine.minutes, theirs.minutes, later),
        location = joined(base.location, mine.location, theirs.location, later),
        tags = joinedTags(base.tags, mine.tags, theirs.tags),
        reminders = joinedLists(base.reminders, mine.reminders, theirs.reminders),
        done = joined(base.done, mine.done, theirs.done, later),
        started = joined(base.started, mine.started, theirs.started, later),
        habit = joined(base.habit, mine.habit, theirs.habit, later),
        source = joined(base.source, mine.source, theirs.source, later),
    )
    return MergedTask(task, asked, task != theirs)
}

/**
 * Whether [theirs] says something [base] didn't, for one who deleted [base]. The links the account empties, when what
 * they pointed to goes, are nobody's change.
 */
fun changedSince(base: TaskVersion, theirs: TaskVersion): Boolean {
    val moved = base.space.isNotEmpty() && theirs.links.indices.any { theirs.links[it].isNotEmpty() && theirs.links[it] != base.links[it] }
    return moved || base.content != theirs.content
}

/** What of a note is not its text, normalized as a [TaskVersion]. */
class NoteVersion(
    val space: String = "",
    val project: String = "",
    val type: String = "note",
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val tags: List<String> = emptyList(),
) {
    private val content get() = listOf(space, project, type, pinned, archived, capTags(tags))

    override fun equals(other: Any?) = other is NoteVersion && content == other.content
    override fun hashCode() = content.hashCode()
}

/** [note] as it becomes; [differs]: from the account's, so it has to go. */
class MergedNote(val note: NoteVersion, val differs: Boolean)

/** [mine] and [theirs], both from [base], as [mergeTask] does: nothing of a note's header is asked. */
fun mergeNote(base: NoteVersion, mine: NoteVersion, theirs: NoteVersion, later: Boolean): MergedNote {
    val last = if (later) mine else theirs
    val known = base.space.isNotEmpty()
    val space = if (known) joined(base.space, mine.space, theirs.space, later) else last.space
    val type = joined(base.type, mine.type, theirs.type, later)
    val kept = type != TEMPLATE // a template is neither pinned nor archived
    val note = NoteVersion(
        space = space,
        project = when {
            mine.space != theirs.space -> if (space == mine.space) mine.project else theirs.project
            known -> joined(base.project, mine.project, theirs.project, later)
            else -> last.project
        },
        type = type,
        pinned = kept && joined(base.pinned, mine.pinned, theirs.pinned, later),
        archived = kept && joined(base.archived, mine.archived, theirs.archived, later),
        tags = joinedTags(base.tags, mine.tags, theirs.tags),
    )
    return MergedNote(note, note != theirs)
}

private const val TEMPLATE = "template"
