package me.pallino.data.sync.local

import me.pallino.data.local.DataDao
import me.pallino.data.local.NoteSyncEntity
import me.pallino.data.local.SYNC_CREATORS
import me.pallino.data.local.TaskSyncEntity
import me.pallino.data.sync.RemoteNote
import me.pallino.data.sync.RemoteTask

/**
 * Who made what an answer brings, as the sync rows keep it ([NoteSyncEntity.byAnother]), inside the transaction that
 * applies it. An account that doesn't say leaves what is known as it is.
 */
internal class Makers(dao: DataDao) {
    private val said = dao.meta(SYNC_CREATORS) == "1"
    private val who = if (!said) emptyMap() else dao.spaceSync().filter { it.deletedAt == null }.associate { it.remoteId to SpaceWho.of(it) }

    private fun byAnother(space: String, maker: String?, was: Boolean) = who[space]?.byAnother(maker) ?: was

    /** [row] with who made [r]; a new one when there is none yet. */
    fun row(r: RemoteNote, row: NoteSyncEntity?): NoteSyncEntity =
        (row ?: NoteSyncEntity(r.id, updatedAt = r.updatedAt, textUpdatedAt = r.text?.updatedAt ?: r.updatedAt)).let { it.copy(byAnother = byAnother(r.spaceId, r.createdBy, it.byAnother)) }

    fun row(r: RemoteTask, row: TaskSyncEntity?): TaskSyncEntity =
        (row ?: TaskSyncEntity(r.id, updatedAt = r.updatedAt)).let { it.copy(byAnother = byAnother(r.spaceId, r.createdBy, it.byAnother)) }
}
