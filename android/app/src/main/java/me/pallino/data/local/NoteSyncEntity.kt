package me.pallino.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * In meta: "1" once the account says who made its notes and tasks, and [NoteSyncEntity.byAnother] is known for what came
 * before it did. Without it, what an answer doesn't say is no answer.
 */
internal const val SYNC_CREATORS = "sync_creators"

/**
 * What this phone knows of a note on its Pallino Cloud account (version 13). The id on the account is the note's own:
 * there is no remote id. A note has two parts there, decided apart: its header (space, project, kind, pin, archive,
 * tags) and its text (title and body).
 *
 * [baseRevision] is the note's revision this phone last had, [textBaseRevision] its text's; 0 for what the account
 * never had. [updatedAt] and [textUpdatedAt] are when each part last changed here, or as received. [pending] and
 * [textPending]: a change the account hasn't got yet. [deletedAt]: deleted here, kept so that the account hears of
 * it (the row outlives the note). [raw]: the header's `data` as last received, so that what this app doesn't know of it
 * goes back unchanged, as it was at [baseRevision]. [error]: why the account refused the note as it is (an `invalid` outcome's reason); it isn't
 * sent again until it changes. [textBase] (version 18): while the text waits to go, the one it was changed from, which
 * is the account's at [textBaseRevision]; with it, a text that comes meanwhile is joined to this one. Null: not known.
 *
 * [baseLinks] (version 19): where the account had it at [baseRevision], its space and project by their ids there with a
 * space between (nothing for no project). With [raw] it is the header a change here was made from, which joins it to one
 * made elsewhere; null (a row from before) when [raw] can't be trusted to be that.
 *
 * [byAnother] (version 20): the account says somebody else made it, or that nobody knows who did: in a space that is
 * somebody else's it can't leave. False while the account hasn't said (and for what was made here): the account decides.
 */
@Entity(tableName = "note_sync")
data class NoteSyncEntity(
    @PrimaryKey @ColumnInfo(name = "note_id") val noteId: String,
    @ColumnInfo(name = "base_revision") val baseRevision: Long = 0,
    @ColumnInfo(name = "text_base_revision") val textBaseRevision: Long = 0,
    @ColumnInfo(name = "updated_at") val updatedAt: String,
    @ColumnInfo(name = "text_updated_at") val textUpdatedAt: String,
    @ColumnInfo(name = "deleted_at") val deletedAt: String? = null,
    val pending: Boolean = true,
    @ColumnInfo(name = "text_pending") val textPending: Boolean = true,
    val raw: String? = null,
    val error: String? = null,
    @ColumnInfo(name = "text_base") val textBase: String? = null,
    @ColumnInfo(name = "base_links") val baseLinks: String? = null,
    @ColumnInfo(name = "by_another", defaultValue = "0") val byAnother: Boolean = false,
) {
    /** The account has had it: deleting it here has to be told. */
    val onAccount: Boolean get() = baseRevision > 0
}
