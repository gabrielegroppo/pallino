package me.pallino.data.tasks

import me.pallino.data.Recurrence
import me.pallino.data.SpaceId
import me.pallino.data.Task
import me.pallino.data.TaskId
import me.pallino.logic.sync.AskedField
import java.time.LocalDate

/** What two people did to a task: a field of it ([asked]), each their own way, or, with none, one changed it and the other deleted it. */
enum class ConflictKind(val asked: AskedField? = null) {
    Title(AskedField.Title),
    Day(AskedField.Day),
    Deadline(AskedField.Deadline),
    Repeat(AskedField.Repeat),
    Who(AskedField.Who),

    /** Deleted here, and changed by the other: it is back, with their change. */
    Deleted,

    /** Changed here, and deleted by the other: it is in the trash, as it was changed. */
    Gone,
    ;

    /** How it is kept: the field's name in DATA.md. */
    val key: String get() = asked?.key ?: name.lowercase()

    companion object {
        fun of(key: String): ConflictKind? = entries.firstOrNull { it.key == key }
        fun of(field: AskedField): ConflictKind = entries.first { it.asked == field }
    }
}

/** What of a task a conflict on one of its fields is about. */
sealed interface TaskPart {
    data class Title(val title: String) : TaskPart
    data class Day(val day: LocalDate?, val time: String) : TaskPart
    data class Deadline(val day: LocalDate?, val time: String) : TaskPart

    /** Without the day of the month it goes back to, which is found again when it is saved. */
    data class Repeat(val rule: Recurrence?) : TaskPart
    data class Who(val who: String) : TaskPart
}

/** What of this task a conflict on [kind] is about; null for a task that went. */
fun Task.part(kind: ConflictKind): TaskPart? = when (kind) {
    ConflictKind.Title -> TaskPart.Title(title)
    ConflictKind.Day -> TaskPart.Day(day, time)
    ConflictKind.Deadline -> TaskPart.Deadline(deadline, deadlineTime)
    ConflictKind.Repeat -> TaskPart.Repeat(recurrence?.copy(anchorDay = null))
    ConflictKind.Who -> TaskPart.Who(who)
    ConflictKind.Deleted, ConflictKind.Gone -> null
}

/** This task with [part] in place of its own. */
fun Task.with(part: TaskPart): Task = when (part) {
    is TaskPart.Title -> copy(title = part.title)
    is TaskPart.Day -> copy(day = part.day, time = part.time)
    is TaskPart.Deadline -> copy(deadline = part.day, deadlineTime = part.time)
    is TaskPart.Repeat -> copy(recurrence = part.rule)
    is TaskPart.Who -> copy(who = part.who)
}

/**
 * What two people did to the same task, each their own way, and only the user can say which stays (cloud/docs/DATA.md,
 * «Due modifiche dello stesso record»). Meanwhile the task has the other's, which got to the account first: nothing
 * waits for the answer. [title] and [space] are the task's; [by] who the other is, empty when it isn't known. Of a
 * field: what both started from ([base]), what was put here ([mine]) and what the other put ([theirs]).
 */
data class TaskConflict(
    val task: TaskId,
    val kind: ConflictKind,
    val title: String,
    val space: SpaceId,
    val by: String = "",
    val base: TaskPart? = null,
    val mine: TaskPart? = null,
    val theirs: TaskPart? = null,
)
