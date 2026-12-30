package me.pallino.data.tasks.local

import me.pallino.data.Recurrence
import me.pallino.data.RepeatUnit
import me.pallino.data.SpaceId
import me.pallino.data.TaskId
import me.pallino.data.local.DataDao
import me.pallino.data.local.MetaEntity
import me.pallino.data.orNullLogged
import me.pallino.data.tasks.ConflictKind
import me.pallino.data.tasks.TaskConflict
import me.pallino.data.tasks.TaskPart
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate

/** Where the conflicts still to settle wait, as JSON in the meta table: they outlive the process that found them. */
internal const val TASK_CONFLICTS = "task_conflicts"

/** A conflict as it is kept: with the trash entry the task changed here went to, when the other deleted it. */
internal data class KeptConflict(val conflict: TaskConflict, val trash: Long? = null) {
    fun isOf(task: String, kind: ConflictKind) = conflict.task.value == task && conflict.kind == kind
}

/** The parts as the words they are made of, in order: [ConflictRow.kind] says what they are. */
@Serializable
private data class ConflictRow(
    val task: String,
    val kind: String,
    val title: String,
    val space: String,
    val by: String = "",
    val base: List<String> = emptyList(),
    val mine: List<String> = emptyList(),
    val theirs: List<String> = emptyList(),
    val trash: Long? = null,
)

private fun words(part: TaskPart?): List<String> = when (part) {
    null -> emptyList()
    is TaskPart.Title -> listOf(part.title)
    is TaskPart.Day -> listOf(part.day?.toString().orEmpty(), part.time)
    is TaskPart.Deadline -> listOf(part.day?.toString().orEmpty(), part.time)
    is TaskPart.Repeat -> part.rule?.let { listOf(it.unit.name, it.interval.toString(), it.fromCompletion.toString()) }.orEmpty()
    is TaskPart.Who -> listOf(part.who)
}

private fun part(kind: ConflictKind, words: List<String>): TaskPart? {
    fun day() = words[0].takeIf { it.isNotEmpty() }?.let(LocalDate::parse)
    return when (kind) {
        ConflictKind.Title -> TaskPart.Title(words[0])
        ConflictKind.Day -> TaskPart.Day(day(), words[1])
        ConflictKind.Deadline -> TaskPart.Deadline(day(), words[1])
        ConflictKind.Repeat -> TaskPart.Repeat(if (words.isEmpty()) null else Recurrence(RepeatUnit.valueOf(words[0]), words[1].toInt(), words[2].toBoolean()))
        ConflictKind.Who -> TaskPart.Who(words[0])
        ConflictKind.Deleted, ConflictKind.Gone -> null
    }
}

/** Tolerant: one that can't be read is as if it weren't there (the task has the account's value). */
internal fun readTaskConflicts(value: String?): List<KeptConflict> =
    value?.let { runCatching { Json.decodeFromString<List<ConflictRow>>(it) }.orNullLogged("reading the task conflicts") }.orEmpty().mapNotNull { r ->
        val kind = ConflictKind.of(r.kind) ?: return@mapNotNull null
        runCatching {
            KeptConflict(TaskConflict(TaskId(r.task), kind, r.title, SpaceId(r.space), r.by, part(kind, r.base), part(kind, r.mine), part(kind, r.theirs)), r.trash)
        }.orNullLogged("reading a task conflict")
    }

internal fun saveTaskConflicts(dao: DataDao, all: List<KeptConflict>) {
    if (all.isEmpty()) {
        dao.deleteMeta(TASK_CONFLICTS)
        return
    }
    val rows = all.map { (c, trash) ->
        ConflictRow(c.task.value, c.kind.key, c.title, c.space.value, c.by, words(c.base), words(c.mine), words(c.theirs), trash)
    }
    dao.upsertMeta(MetaEntity(TASK_CONFLICTS, Json.encodeToString(rows)))
}
