package me.pallino.data.sync.local

import java.time.Instant
import java.time.temporal.ChronoUnit

/** The code of an outcome whose write asked for what it was made from ([me.pallino.data.sync.TaskWrite.ifUnchanged]), and found something else. */
internal const val CONFLICT = "conflict"

/** Whether [mine] is after [theirs], as the account compares its instants: to the microsecond. */
internal fun isLater(mine: String, theirs: String): Boolean = micros(mine) > micros(theirs)

private fun micros(at: String): Instant = runCatching { Instant.parse(at).truncatedTo(ChronoUnit.MICROS) }.getOrDefault(Instant.EPOCH)
