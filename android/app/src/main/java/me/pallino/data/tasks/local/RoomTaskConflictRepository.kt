package me.pallino.data.tasks.local

import me.pallino.data.DataEditor
import me.pallino.data.local.RoomStore
import me.pallino.data.tasks.ConflictKind
import me.pallino.data.tasks.TaskConflict
import me.pallino.data.tasks.TaskConflictRepository
import me.pallino.data.tasks.part
import me.pallino.data.tasks.with
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * [TaskConflictRepository] on the [RoomStore]: the conflicts the sync left (TaskSyncRows), settled with the changes the
 * user could make by hand, which go to the account as those do.
 */
class RoomTaskConflictRepository(private val data: RoomStore) : TaskConflictRepository {
    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeConflicts(): Flow<List<TaskConflict>> = data.observeMeta(TASK_CONFLICTS).map(::readTaskConflicts).distinctUntilChanged()
        .flatMapLatest { all -> if (all.isEmpty()) flowOf(emptyList()) else data.observe { all.filter { open(it) }.map { it.conflict } } }
        .distinctUntilChanged()

    /** Whether [kept] is still as the sync left it. */
    private fun DataEditor.open(kept: KeptConflict): Boolean {
        val c = kept.conflict
        val task = task(c.task)
        return if (c.kind == ConflictKind.Gone) task == null && trash.any { it.id == kept.trash } else task != null && task.part(c.kind) == c.theirs
    }

    override suspend fun settle(conflict: TaskConflict, mine: Boolean) = data.editWithSync { editor, dao ->
        val all = readTaskConflicts(dao.meta(TASK_CONFLICTS))
        val kept = all.firstOrNull { it.isOf(conflict.task.value, conflict.kind) }
        if (mine) when (conflict.kind) {
            ConflictKind.Gone -> editor.restore(kept?.trash)
            ConflictKind.Deleted -> editor.deleteKeepingSubtasks(conflict.task)
            else -> conflict.mine?.let { part -> editor.task(conflict.task)?.let { editor.updateTask(it.with(part)) } }
        }
        saveTaskConflicts(dao, all.filterNot { it == kept })
    }
}
