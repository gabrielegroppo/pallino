package me.pallino.data.sync.local

import me.pallino.data.DataEditor
import me.pallino.data.Note
import me.pallino.data.NoteId
import me.pallino.data.NoteType
import me.pallino.data.ProjectId
import me.pallino.data.SpaceId
import me.pallino.data.local.DataDao
import me.pallino.data.local.MetaEntity
import me.pallino.data.local.NoteSyncEntity
import me.pallino.data.local.NoteRowsWriter
import me.pallino.data.local.ProjectSyncEntity
import me.pallino.data.local.SYNC_CREATORS
import me.pallino.data.local.SYNC_PROJECT_ICONS
import me.pallino.data.sync.NoteDataCodec
import me.pallino.data.sync.NoteDeletion
import me.pallino.data.sync.NoteHeaderData
import me.pallino.data.sync.PendingNote
import me.pallino.data.sync.PendingTask
import me.pallino.data.sync.RecordLinks
import me.pallino.data.sync.RemoteNote
import me.pallino.data.local.RoomStore
import me.pallino.data.projects.PendingProject
import me.pallino.data.sameProjectName
import me.pallino.data.spaces.LocalSpaces
import me.pallino.data.spaces.local.RoomSpaceSyncStore
import me.pallino.data.sync.ContentSyncStore
import me.pallino.data.sync.RefusedProject
import me.pallino.data.sync.ProjectDeletion
import me.pallino.data.sync.RemoteProject
import me.pallino.data.sync.SyncDelta
import me.pallino.data.sync.SyncOutcome
import me.pallino.data.sync.TaskDataCodec
import me.pallino.logic.notes.bodyOf
import me.pallino.logic.notes.mergeNoteWords
import me.pallino.logic.notes.noteWords
import me.pallino.logic.notes.titleOf
import me.pallino.logic.sync.mergeNote
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.util.UUID

/**
 * [ContentSyncStore] in the Room database: project_sync and the cursor in meta, written in the same transaction as
 * the projects and the spaces (through [spaces], the Room store of the same database) the app's rules change.
 */
internal class RoomContentSyncStore(private val data: RoomStore, private val spaces: RoomSpaceSyncStore) : ContentSyncStore {
    override fun pending() = data.observeProjectsToSync()
    override fun refused() = data.observeRefusedProjects().map { rows -> rows.map { RefusedProject(it.name, it.reason) } }
    override suspend fun account() = data.meta(ACCOUNT)[ACCOUNT]
    override suspend fun cursor() = data.meta(CURSOR)[CURSOR]?.toLong() ?: 0L
    override suspend fun initialized() = data.meta(INITIALIZED)[INITIALIZED] == "1"
    override suspend fun epoch() = data.meta(EPOCH)[EPOCH]
    override suspend fun reset() = data.editWithSync { _, dao ->
        dao.deleteMeta(CURSOR)
        dao.deleteMeta(INITIALIZED)
        dao.deleteMeta(EPOCH)
        dao.sendAllProjectsAgain()
        dao.sendAllSpacesAgain()
        dao.sendAllNotesAgain()
        dao.sendAllTasksAgain()
        // what the account's spaces held of the pictures may be gone too: asked again, uploaded again
        dao.clearBlobSync()
        dao.deleteMeta(PICTURES)
    }
    override suspend fun declarePictures() {
        if (data.meta(PICTURES)[PICTURES] == "1") return
        data.editWithSync { _, dao ->
            // texts sent before they declared their pictures: again, once, so that the account keeps what they show
            dao.sendTextsWithPicturesAgain()
            dao.upsertMeta(MetaEntity(PICTURES, "1"))
        }
    }
    override fun notesPending() = data.observeNotesToSync()
    override fun tasksPending() = data.observeTasksToSync()
    override suspend fun prepareTasks(): List<PendingTask> = data.editWithSync { editor, dao -> TaskSyncRows.prepare(editor, dao) }
    override suspend fun startKinds(kinds: Set<String>, projectIcons: Boolean) {
        val meta = data.meta(KINDS, SYNC_PROJECT_ICONS)
        val known = meta[KINDS]?.split(',')?.filter { it.isNotEmpty() }?.toSet() ?: setOf("project")
        if (known == kinds && (meta[SYNC_PROJECT_ICONS] == "1") == projectIcons) return
        data.editWithSync { _, dao ->
            // a kind new here: the pages already applied left it out, so they come again (what is here stays)
            if (!known.containsAll(kinds)) {
                dao.deleteMeta(CURSOR)
                dao.deleteMeta(INITIALIZED)
            }
            dao.upsertMeta(MetaEntity(KINDS, kinds.sorted().joinToString(",")))
            if (projectIcons) dao.upsertMeta(MetaEntity(SYNC_PROJECT_ICONS, "1")) else dao.deleteMeta(SYNC_PROJECT_ICONS)
        }
    }

    override suspend fun creatorsUnknown(said: Boolean): Boolean = data.syncRows { dao ->
        when {
            // a server that doesn't say, or no longer does: asked again when it does
            !said -> { if (dao.meta(SYNC_CREATORS) != null) dao.deleteMeta(SYNC_CREATORS); false }
            dao.meta(SYNC_CREATORS) == "1" -> false
            // everything is still to come, or nothing here is in a space of somebody else's: from now on it comes with it
            dao.meta(CURSOR) == null || dao.spaceSync().none { it.role == "member" && it.deletedAt == null } -> { dao.upsertMeta(MetaEntity(SYNC_CREATORS, "1")); false }
            else -> true
        }
    }

    override suspend fun takeCreators(account: String, pages: List<SyncDelta>): Unit = data.syncRows { dao ->
        if (dao.meta(ACCOUNT) != account) return@syncRows
        dao.upsertMeta(MetaEntity(SYNC_CREATORS, "1"))
        val makers = Makers(dao)
        pages.forEach { page ->
            val notes = page.notes.map { it.id }.chunked(500).flatMap { dao.noteSync(it) }.associateBy { it.noteId }
            dao.upsertNoteSync(page.notes.mapNotNull { r -> notes[r.id]?.let { row -> makers.row(r, row).takeIf { it != row } } })
            val tasks = page.tasks.map { it.id }.chunked(500).flatMap { dao.taskSync(it) }.associateBy { it.taskId }
            dao.upsertTaskSync(page.tasks.mapNotNull { r -> tasks[r.id]?.let { row -> makers.row(r, row).takeIf { it != row } } })
        }
    }

    override suspend fun prepareNotes(quietSince: Instant): List<PendingNote> = data.editWithSync { editor, dao ->
        // notes from before the sync, or made where it didn't run: their bookkeeping, of unknown age (the account wins)
        val never = dao.notesNeverSynced()
        if (never.isNotEmpty()) {
            val at = dao.notes(never).associate { it.id to (it.updatedAt ?: Instant.EPOCH.toString()) }
            dao.upsertNoteSync(never.map { NoteSyncEntity(it, updatedAt = at[it] ?: Instant.EPOCH.toString(), textUpdatedAt = at[it] ?: Instant.EPOCH.toString()) })
        }
        val pending = dao.pendingNoteSync()
        // an id the account can't take (not a UUID: an old import) gets one, once, with its links
        pending.filter { it.deletedAt == null && !CANONICAL_UUID.matches(it.noteId) }.forEach { row ->
            if (editor.changeNoteId(NoteId(row.noteId), NoteId.new())) dao.deleteNoteSync(listOf(row.noteId))
        }
        val rows = dao.pendingNoteSync()
        val ids = rows.filter { it.deletedAt == null }.map { it.noteId }
        val entities = ids.chunked(500).flatMap { dao.notes(it) }.associateBy { it.id }
        val bodies = ids.chunked(500).flatMap { dao.noteBodies(it) }.associate { it.noteId to it.body }
        val tags = ids.chunked(500).flatMap { dao.noteTags(it) }.groupBy({ it.noteId }, { it.tag })
        val spaceRemote = dao.spaceSync().filter { it.deletedAt == null && it.remoteId != null }.associate { it.spaceId to it.remoteId!! }
        val projectRemote = dao.projectSync().filter { it.remoteId != null && it.deletedAt == null }.associate { it.projectId to it.remoteId!! }
        // the pictures each text shows, declared with it: the account doesn't read Markdown
        val pictures = NotePictureRows.declared(dao, bodies.filterKeys { id -> rows.any { it.noteId == id && (it.textPending || it.textBaseRevision == 0L) } })
        val quiet = quietSince.toString()
        rows.mapNotNull { row ->
            if (row.deletedAt != null) {
                // what the account never had needs no word
                if (!row.onAccount) { dao.deleteNoteSync(listOf(row.noteId)); return@mapNotNull null }
                return@mapNotNull PendingNote(row.noteId, null, null, null, "", "", row.updatedAt, row.textUpdatedAt,
                    row.baseRevision, row.textBaseRevision, row.deletedAt, row.raw, withText = false)
            }
            val note = entities[row.noteId] ?: return@mapNotNull null
            val space = spaceRemote[note.spaceId] ?: return@mapNotNull null
            // being written: it goes once the writing stops (a new one needs its text to go at all)
            if (row.textPending && row.textUpdatedAt > quiet) return@mapNotNull null
            PendingNote(
                row.noteId, space, note.projectId?.let { projectRemote[it] },
                NoteHeaderData(NoteType.of(note.type), note.pinned, note.archived, tags[note.id].orEmpty(), note.createdAt?.let(Instant::parse)),
                note.title, bodies[note.id].orEmpty(), row.updatedAt, row.textUpdatedAt, row.baseRevision, row.textBaseRevision, null, row.raw,
                withText = row.textPending || row.textBaseRevision == 0L, headerKnown = row.pending && headerKnown(row),
                textKnown = row.textPending && row.textBase != null && row.textBaseRevision > 0, blobs = pictures[note.id].orEmpty(),
            )
        }
    }

    /** Whether [row]'s `raw` and links are the header a change here was made from. */
    private fun headerKnown(row: NoteSyncEntity) = row.onAccount && row.baseLinks != null && TaskDataCodec.json(row.raw) != null

    override suspend fun renewNoteId(id: String) = data.editWithSync { editor, dao ->
        if (editor.changeNoteId(NoteId(id), NoteId.new())) dao.deleteNoteSync(listOf(id))
    }
    override suspend fun prepare(): List<PendingProject> = data.editWithSync { editor, dao ->
        val rows = dao.projectSync().associateBy { it.projectId }
        val fresh = editor.projects.filter { rows[it.id.value]?.remoteId == null }.map { p ->
            val old = rows[p.id.value]
            old?.copy(remoteId = UUID.randomUUID().toString()) ?: ProjectSyncEntity(p.id.value, UUID.randomUUID().toString(), Instant.EPOCH.toString(), null)
        }
        dao.upsertProjectSync(fresh)
        val live = editor.projects.associateBy { it.id.value }
        dao.projectSync().filter { it.pending }.map { PendingProject(live[it.projectId], it.projectId, it.remoteId!!, it.updatedAt, it.deletedAt, it.baseRevision) }
    }

    override suspend fun apply(account: String, sentSpaces: LocalSpaces, sent: List<PendingProject>, delta: SyncDelta, initial: Boolean,
        sentNotes: List<PendingNote>, sentTasks: List<PendingTask>): Boolean = data.editWithSync { editor, dao ->
        if (dao.meta("cloud_account") != account) return@editWithSync false
        val remoteSpaces = delta.spaces
        // Create/update parents first, but keep deleted spaces until their moved projects have been applied.
        spaces.applyTo(editor, dao, sentSpaces, remoteSpaces.copy(deleted = emptyList()), remove = false)
        val spaceIds = dao.spaceSync().filter { it.deletedAt == null }.associate { it.remoteId to SpaceId(it.spaceId) }
        val sentById = sent.associateBy { it.remoteId }
        var blocked: Long? = null
        fun unchanged(row: ProjectSyncEntity): Boolean = sentById[row.remoteId]?.let {
            it.updatedAt == row.updatedAt && it.deletedAt == row.deletedAt && it.local == editor.projects.firstOrNull { p -> p.id.value == row.projectId }
        } == true
        fun take(p: RemoteProject, requestedId: String? = null) {
            val all = dao.projectSync()
            val row = all.firstOrNull { it.remoteId == p.id } ?: all.firstOrNull { requestedId != null && it.remoteId == requestedId }
            if (row != null && row.baseRevision > p.revision) return
            val parent = spaceIds[p.spaceId]
            if (parent == null || editor.spaceOf(parent) == null) {
                if (dao.spaceSync().none { it.remoteId == p.spaceId && it.deletedAt != null }) blocked = minOf(blocked ?: p.revision, p.revision)
                return
            }
            if (row?.pending == true && !unchanged(row)) return
            val same = editor.projects.firstOrNull { it.space == parent && sameProjectName(it.name, p.name) }
            val id = row?.projectId?.let(::ProjectId) ?: same?.id ?: ProjectId(p.id)
            val joins = listOfNotNull(same?.id).toSet()
            editor.takeProject(id, parent, p.name, joins, p.icon)
            val obsolete = all.filter { it.projectId != id.value && (it.remoteId == p.id || it.projectId in joins.map { x -> x.value }) }.map { it.projectId }
            dao.deleteProjectSync(obsolete)
            dao.upsertProjectSync(listOf(ProjectSyncEntity(id.value, p.id, p.updatedAt, null, p.revision, false)))
        }
        fun remove(d: ProjectDeletion, requestedId: String? = null) {
            val row = dao.projectSync().firstOrNull { it.remoteId == d.id || (requestedId != null && it.remoteId == requestedId) } ?: return
            if (row.baseRevision > d.revision || (row.pending && !unchanged(row))) return
            editor.deleteProject(ProjectId(row.projectId))
            dao.upsertProjectSync(listOf(row.copy(remoteId = d.id, deletedAt = d.deletedAt, baseRevision = d.revision, pending = false)))
        }
        // Acks settle only sent versions. Pull pages may contain an older version of the same row. Those of notes and
        // tasks are theirs (an `invalid_space` of a note isn't a project waiting for its space)
        delta.outcomes.filter { it.kind == "project" }.forEach { o ->
            when {
                o.project != null -> take(o.project, o.id)
                o.deleted != null -> remove(o.deleted, o.id)
                o.code == "settled" -> {
                    val row = dao.projectSync().firstOrNull { it.remoteId == o.id }
                    if (row != null && unchanged(row) && row.deletedAt != null) dao.upsertProjectSync(listOf(row.copy(pending = false)))
                }
                // refused as it is: not sent again until it changes (RoomPersistence clears the mark then)
                o.code == "invalid" -> {
                    val row = dao.projectSync().firstOrNull { it.remoteId == o.id }
                    if (row != null && unchanged(row)) dao.upsertProjectSync(listOf(row.copy(pending = false, error = o.reason ?: "invalid")))
                }
                o.code == "foreign_id" -> {
                    val row = dao.projectSync().firstOrNull { it.remoteId == o.id }
                    if (row != null && unchanged(row)) {
                        if (row.deletedAt != null) dao.deleteProjectSync(listOf(row.projectId))
                        else dao.upsertProjectSync(listOf(row.copy(remoteId = null, baseRevision = 0)))
                    }
                }
                o.code == "invalid_space" -> {
                    val sentProject = sentById[o.id]
                    val parentRemote = dao.spaceSync().firstOrNull { it.spaceId == sentProject?.local?.space?.value }?.remoteId
                    val row = dao.projectSync().firstOrNull { it.remoteId == o.id }
                    if (row != null && remoteSpaces.deleted.any { it.id == parentRemote } && unchanged(row)) {
                        editor.deleteProject(ProjectId(row.projectId))
                        dao.upsertProjectSync(listOf(row.copy(deletedAt = remoteSpaces.deleted.first { it.id == parentRemote }.deletedAt.toString(), pending = false)))
                    } else blocked = minOf(blocked ?: delta.nextSince, delta.nextSince)
                }
            }
        }
        delta.projects.forEach { take(it) }
        delta.deleted.forEach { remove(it) }
        applyNotes(editor, dao, delta, sentNotes, spaceIds)?.let { blocked = minOf(blocked ?: it, it) }
        // after the notes they may point to
        TaskSyncRows.apply(editor, dao, delta, sentTasks, spaceIds)?.let { blocked = minOf(blocked ?: it, it) }
        if (!delta.more && blocked == null) spaces.applyTo(editor, dao, sentSpaces, remoteSpaces)
        val next = blocked?.let { minOf(delta.nextSince, (it - 1).coerceAtLeast(0)) } ?: delta.nextSince
        dao.upsertMeta(MetaEntity(CURSOR, next.toString()))
        delta.epoch?.let { if (dao.meta(EPOCH) != it) dao.upsertMeta(MetaEntity(EPOCH, it)) }
        if (initial && !delta.more && blocked == null) dao.upsertMeta(MetaEntity(INITIALIZED, "1"))
        blocked == null
    }

    /**
     * The notes of [delta] and the outcomes of [sent], in the open transaction, after the spaces and projects they
     * refer to: what the account has goes here in one save, without being marked to send. What changed here and there
     * since the same state is joined, the header field by field ([mergeNote]) and the text word by word, and goes again
     * when it isn't what the account has; from a state not known here its part (header or text) stays to send as it is.
     * Deleted on the account: to the trash here. Returns the revision before which a note had to wait for its space, or null.
     */
    private fun applyNotes(editor: DataEditor, dao: DataDao, delta: SyncDelta, sent: List<PendingNote>, spaceIds: Map<String?, SpaceId>): Long? {
        val outcomes = delta.outcomes.filter { it.kind == "note" }
        if (delta.notes.isEmpty() && delta.deletedNotes.isEmpty() && outcomes.isEmpty()) return null
        val ids = (delta.notes.map { it.id } + delta.deletedNotes.map { it.id } + outcomes.map { it.id }).distinct()
        val rows = ids.chunked(500).flatMap { dao.noteSync(it) }.associateBy { it.noteId }.toMutableMap()
        val sentById = sent.associateBy { it.id }
        val projectIds = dao.projectSync().filter { it.remoteId != null && it.deletedAt == null }.associate { it.remoteId to ProjectId(it.projectId) }
        // a row at a time, at the cost of the page; through the editor when it has read the notes already
        val byRows = !editor.notesLoaded
        val before = if (byRows) NoteRowsWriter.read(dao, ids) else emptyMap()
        val here: Map<String, Note> = if (byRows) before.mapValues { NoteRowsWriter.model(it.value) } else editor.notes.associateBy { it.id.value }
        val taken = linkedMapOf<String, Note>()
        val written = linkedMapOf<String, NoteSyncEntity>()
        val toTrash = mutableListOf<NoteId>()
        val renew = mutableListOf<String>()
        // the texts the account's are taken of, for the pictures they show
        val came = mutableListOf<Pair<SpaceId, Pair<String, List<me.pallino.data.sync.NoteBlob>>>>()
        val makers = Makers(dao)
        // who made each is known from any answer that has it, whatever becomes of the rest
        (delta.notes + outcomes.mapNotNull { it.note }).forEach { r -> rows[r.id]?.let { row -> makers.row(r, row).takeIf { it != row }?.let { written[r.id] = it } } }
        var blocked: Long? = null
        fun unchanged(row: NoteSyncEntity?) = row != null && sentById[row.noteId]?.let {
            it.updatedAt == row.updatedAt && it.textUpdatedAt == row.textUpdatedAt && it.deletedAt == row.deletedAt
        } == true

        val spaceRemote = dao.spaceSync().filter { it.deletedAt == null && it.remoteId != null }.associate { it.spaceId to it.remoteId!! }
        val projectRemote = projectIds.entries.associate { (remote, id) -> id to remote!! }
        /** [n] here as the account would have it: a space or project not there yet by its own id, which is nobody else's. */
        fun versionHere(n: Note) = NoteDataCodec.version(NoteHeaderData(n.type, n.pinned, n.archived, n.tags), RecordLinks(
            spaceRemote[n.space.value] ?: n.space.value, n.projectId?.let { projectRemote[it] ?: it.value }.orEmpty(),
        ))

        fun take(r: RemoteNote, answer: SyncOutcome?) {
            val outcome = answer != null
            val row = written[r.id] ?: rows[r.id]
            // applying is idempotent: what isn't past what is here is old
            if (!outcome && row != null && r.revision <= row.baseRevision && (r.text == null || r.textRevision <= row.textBaseRevision)) return
            val space = spaceIds[r.spaceId]
            if (space == null || editor.spaceOf(space) == null) {
                // its space comes later in the round, or is gone for this account
                if (r.revision <= delta.until && dao.spaceSync().none { it.remoteId == r.spaceId && it.deletedAt != null }) blocked = minOf(blocked ?: r.revision, r.revision)
                return
            }
            val acknowledged = outcome && unchanged(row)
            // deleted here, and the deletion not sent yet: it goes, and the account decides
            if (row?.deletedAt != null && row.pending && !acknowledged) return
            // the account kept (or set aside) what went; in a conflict it is still here to join
            val settled = acknowledged && answer?.code != CONFLICT
            val text = r.text
            // a conflict with no text is the header's alone: the text that went is the account's now
            val textHere = row != null && row.textPending && !(acknowledged && (settled || text == null))
            val old = taken[r.id] ?: here[r.id]
            // a note this phone hasn't got comes only with its text
            if (old == null && text == null) return
            val header = NoteDataCodec.read(r.data)
            val links = RecordLinks(r.spaceId, r.projectId.orEmpty())
            // the header changed here and on the account since the same one: both in one. Sent, and changed again here
            // before the answer, it was changed from what went
            val went = sentById[r.id]?.takeIf { outcome }
            val from = when {
                row == null || !row.pending || settled || old == null -> null
                went?.header != null && answer?.code == "settled" -> NoteDataCodec.version(went.header, RecordLinks(went.spaceId.orEmpty(), went.projectId.orEmpty()))
                headerKnown(row) -> NoteDataCodec.version(NoteDataCodec.read(TaskDataCodec.json(row.raw)!!), RecordLinks.read(row.baseLinks))
                else -> null
            }
            val mine = old?.takeIf { from != null }?.let(::versionHere)
            val joinedHeader = if (from != null && mine != null) mergeNote(from, mine, NoteDataCodec.version(header, links), isLater(row!!.updatedAt, r.updatedAt)) else null
            // from a header not known: it stays this phone's, and goes as one that hasn't seen the account's
            val headerHere = row != null && row.pending && !settled && joinedHeader == null
            val headerWaits = headerHere || joinedHeader?.differs == true
            // whose header it is when it isn't both's
            val kept = old?.takeIf { headerHere }
            val place = joinedHeader?.note
            val theirs = text?.let { noteWords(it.title, it.body) }
            // changed here and on the account since the same text: both in one, which goes on from the account's. Also
            // when the account set this phone's aside, the older of the two
            val both = if (old != null && theirs != null && row?.textPending == true) row.textBase?.let { mergeNoteWords(it, noteWords(old.title, old.body), theirs) } else null
            val joined = both?.takeIf { it != theirs }
            // the text stays this phone's when none came, or when it changed here from one not known any more: it goes as
            // written without having seen the account's, which keeps the one that loses among the note's versions
            val keepText = old != null && joined == null && (text == null || (textHere && both == null && noteWords(old.title, old.body) != theirs))
            val waits = joined != null || (keepText && textHere)
            val note = Note(
                NoteId(r.id),
                if (kept != null || (place != null && place.space == mine?.space)) old!!.space else space,
                if (joined != null) titleOf(joined) else if (keepText) old!!.title else text!!.title,
                if (joined != null) bodyOf(joined) else if (keepText) old!!.body else text!!.body,
                place?.pinned ?: kept?.pinned ?: header.pinned,
                place?.tags ?: kept?.tags ?: header.tags,
                if (kept != null || (place != null && place.project == mine?.project)) old!!.projectId else r.projectId?.let { projectIds[it] },
                place?.let { NoteType.of(it.type) } ?: kept?.type ?: header.type,
                place?.archived ?: kept?.archived ?: header.archived,
                old?.createdAt ?: header.createdAt,
            )
            taken[r.id] = note
            if (!keepText && text != null) came += space to (text.body to text.blobs)
            // with no text in its outcome, the one sent is the account's now
            val sentText = went?.takeIf { text == null && it.withText }
            written[r.id] = makers.row(r, row).copy(
                // a header that hasn't seen the account's new one: the later of the two stays
                baseRevision = if (headerHere && !outcome) row!!.baseRevision else maxOf(row?.baseRevision ?: 0, r.revision),
                textBaseRevision = if ((text != null && !keepText) || sentText != null) r.textRevision else row?.textBaseRevision ?: 0,
                textBase = when {
                    !waits -> null
                    joined != null -> theirs
                    sentText != null -> noteWords(sentText.title, sentText.body)
                    else -> row?.textBase
                },
                updatedAt = if (headerWaits) row!!.updatedAt else r.updatedAt,
                textUpdatedAt = if (waits) row!!.textUpdatedAt else text?.updatedAt ?: row?.textUpdatedAt ?: r.updatedAt,
                deletedAt = null, pending = headerWaits, textPending = waits, raw = r.data.toString(), error = null,
                baseLinks = if (headerHere) null else links.ofNote(),
            )
        }

        fun remove(d: NoteDeletion, answer: SyncOutcome?) {
            val outcome = answer != null
            val row = written[d.id] ?: rows[d.id]
            if (!outcome && row != null && d.revision <= row.baseRevision && row.deletedAt != null) return
            val acknowledged = outcome && unchanged(row)
            // changed here since: what this phone sends decides
            if (row != null && (row.pending || row.textPending) && !acknowledged && row.deletedAt == null) return
            // deleted while this phone changed it, and it wasn't for the account to say which was later: a note changed
            // after goes back whole, from its deletion
            if (row != null && answer?.code == CONFLICT && row.deletedAt == null &&
                ((row.pending && isLater(row.updatedAt, d.deletedAt)) || (row.textPending && isLater(row.textUpdatedAt, d.deletedAt)))) {
                written[d.id] = row.copy(baseRevision = d.revision, textBaseRevision = 0, textBase = null, baseLinks = null, pending = true, textPending = true)
                return
            }
            if (here[d.id] != null || taken[d.id] != null) toTrash += NoteId(d.id)
            taken.remove(d.id)
            written[d.id] = (row ?: NoteSyncEntity(d.id, updatedAt = d.deletedAt, textUpdatedAt = d.deletedAt)).copy(
                deletedAt = d.deletedAt, baseRevision = d.revision, pending = false, textPending = false, error = null, textBase = null,
            )
        }

        outcomes.forEach { o ->
            val row = rows[o.id]
            // pictures its text shows that its space on the account hasn't: to upload again
            if (o.missingBlobs.isNotEmpty()) (spaceIds[o.note?.spaceId] ?: here[o.id]?.space)?.let { NotePictureRows.missing(dao, it, o.missingBlobs) }
            when {
                o.note != null -> take(o.note, o)
                o.noteDeleted != null -> remove(o.noteDeleted, o)
                // a deletion of what the account doesn't have: nothing more to say
                o.code == "settled" -> if (row != null && row.deletedAt != null && unchanged(row)) written[o.id] = row.copy(pending = false)
                o.code == "text_required" -> if (row != null && unchanged(row)) written[o.id] = row.copy(pending = true, textPending = true, textBaseRevision = 0, textBase = null)
                o.code == "id_taken" -> if (row != null && unchanged(row)) renew += o.id
                // refused as it is, or its space isn't this account's any more: kept here, not sent until it changes
                o.code == "invalid" || o.code == "invalid_space" ->
                    if (row != null && unchanged(row)) written[o.id] = row.copy(pending = false, textPending = false, error = o.reason ?: o.code)
            }
        }
        delta.notes.forEach { take(it, null) }
        delta.deletedNotes.forEach { remove(it, null) }

        // the app's rules, then the bookkeeping over what their save marked
        if (byRows) NoteRowsWriter.write(dao, taken.values, before, java.time.Instant.now().toString()) else editor.takeNotes(taken.values.toList())
        if (toTrash.isNotEmpty()) editor.deleteNotes(toTrash)
        renew.forEach { id -> if (editor.changeNoteId(NoteId(id), NoteId.new())) { written.remove(id); dao.deleteNoteSync(listOf(id)) } }
        if (written.isNotEmpty()) dao.upsertNoteSync(written.values.toList())
        NotePictureRows.came(dao, came.filter { (_, t) -> t.second.isNotEmpty() || "img/" in t.first }, java.time.Instant.now().toString())
        return blocked
    }

    companion object {
        /** In meta: the revision reached, whether the first sync finished, the history they belong to. */
        const val CURSOR = "sync_revision"
        const val INITIALIZED = "sync_initialized"
        const val EPOCH = "sync_epoch"
        /** "1" once the texts with pictures sent before they declared them have gone again (see [declarePictures]). */
        const val PICTURES = "sync_pictures"
        /** The contents kept in step ("note,project,task"), so that a kind new to this phone starts from the beginning. */
        const val KINDS = "sync_kinds"
        private val CANONICAL_UUID = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
        /** The account ("server|id") the ids in space_sync and project_sync are of (RoomSpaceSyncStore sets it). */
        const val ACCOUNT = "cloud_account"
    }
}
