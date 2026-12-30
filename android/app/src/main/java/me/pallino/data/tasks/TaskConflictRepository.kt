package me.pallino.data.tasks

import kotlinx.coroutines.flow.Flow

/** The tasks two people changed, each their own way, waiting for the user to say what stays. */
interface TaskConflictRepository {
    /** Those still to settle, the first found first, without the ones the user changed meanwhile: that has settled them. */
    fun observeConflicts(): Flow<List<TaskConflict>>

    /**
     * Settles [conflict]: with what was done here ([mine]: the value; the task deleted; the task back, as it was changed
     * here), or with what the other did.
     */
    suspend fun settle(conflict: TaskConflict, mine: Boolean)
}
