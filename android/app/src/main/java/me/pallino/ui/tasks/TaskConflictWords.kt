package me.pallino.ui.tasks

import me.pallino.data.ME
import me.pallino.data.tasks.ConflictKind
import me.pallino.data.tasks.TaskConflict
import me.pallino.data.tasks.TaskPart
import me.pallino.ui.pool.clockLabel
import me.pallino.ui.pool.dayOf
import java.time.LocalDate

/* What a conflict says (the web's conflictWords.ts). */

/** What happened, in one sentence. */
internal fun conflictStory(c: TaskConflict): String {
    val field = when (c.kind) {
        ConflictKind.Deleted -> return "You deleted “${c.title}”, and ${c.by.ifEmpty { "someone else" }} changed it in the meantime. It is back, with their change."
        ConflictKind.Gone -> return "“${c.title}” was deleted by someone else while you were changing it. It is in the trash, as you changed it."
        ConflictKind.Title -> "title"
        ConflictKind.Day -> "date"
        ConflictKind.Deadline -> "deadline"
        ConflictKind.Repeat -> "repetition"
        ConflictKind.Who -> "person"
    }
    return "${c.by.ifEmpty { "Someone else" }} changed the $field of “${c.title}” while you were changing it too."
}

/** The answers: what was done here, then what the other did. */
internal fun conflictAnswers(c: TaskConflict): Pair<String, String> = when (c.kind) {
    ConflictKind.Deleted -> "Delete it anyway" to "Keep it"
    ConflictKind.Gone -> "Put it back" to "Leave it deleted"
    else -> "Keep mine" to if (c.by.isEmpty()) "Use theirs" else "Use ${c.by}’s"
}

/** Whose value it is, next to it. */
internal fun theirName(c: TaskConflict): String = if (c.by.isEmpty()) "Theirs" else "${c.by}’s"

/** How many wait, in Profile. */
internal fun conflictsWaiting(count: Int): String =
    if (count == 1) "A task was changed by two people: choose what stays." else "$count changes made by two people wait for you to choose what stays."

/** A part of a task, as it is read. */
internal fun partLabel(part: TaskPart?, today: LocalDate, hours24: Boolean): String {
    fun at(day: LocalDate?, time: String, none: String): String {
        val words = listOfNotNull(day?.let { dayOf(it, today) }, time.takeIf { it.isNotEmpty() }?.let { clockLabel(it, hours24) })
        return words.joinToString(", ").ifEmpty { none }
    }
    return when (part) {
        null -> ""
        is TaskPart.Title -> part.title.ifEmpty { "Untitled" }
        is TaskPart.Day -> at(part.day, part.time, "No date")
        is TaskPart.Deadline -> at(part.day, part.time, "No deadline")
        is TaskPart.Repeat -> part.rule?.label ?: "Doesn’t repeat"
        is TaskPart.Who -> if (part.who == ME) "Me" else part.who.ifEmpty { "Nobody" }
    }
}
