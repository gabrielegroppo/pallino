package me.pallino.data.sync

import androidx.test.core.app.ApplicationProvider
import me.pallino.data.Note
import me.pallino.data.NoteId
import me.pallino.data.SpaceId
import me.pallino.data.Task
import me.pallino.data.TaskId
import me.pallino.data.account.CloudProfile
import me.pallino.data.account.MemoryVault
import me.pallino.data.account.MovingClock
import me.pallino.data.account.local.SavedSession
import me.pallino.data.account.remote.HttpCloudApi
import me.pallino.data.account.remote.VaultCloudSession
import me.pallino.data.local.PallinoDatabase
import me.pallino.data.local.RoomStore
import me.pallino.data.notes.local.RoomNoteRepository
import me.pallino.data.remote.CloudHttp
import me.pallino.data.remote.EventStream
import me.pallino.data.spaces.SyncSpacesResult
import me.pallino.data.spaces.local.RoomSpaceSyncStore
import me.pallino.data.spaces.remote.HttpSpacesApi
import me.pallino.data.spaces.remote.SseSpaceEvents
import me.pallino.data.sync.local.RoomContentSyncStore
import me.pallino.data.sync.remote.CloudCapabilitiesRepository
import me.pallino.data.sync.remote.CloudContentSyncRepository
import me.pallino.data.sync.remote.HttpCapabilitiesApi
import me.pallino.data.sync.remote.HttpSyncApi
import me.pallino.data.tasks.local.RoomTaskRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant

/**
 * What can leave a space shared by somebody else: what this account made, nothing else. Out of a space of its own, anything.
 * The engine and the repositories with Room in memory, against a server that says who made what ([ContentServer.creators]).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CreatorsSyncTest {
    private val clock = MovingClock(Instant.parse("2026-11-17T10:00:00Z"))
    private val server = ContentServer(clock)
    private val opened = mutableListOf<PallinoDatabase>()
    private val far = Instant.parse("2027-06-01T00:00:00Z")
    private val signedIn = SavedSession("https://example.test", CloudProfile("a@example.test", "Ada", "Test", "id"), "token", far, "refresh", far)

    private inner class Phone(val db: PallinoDatabase = PallinoDatabase.inMemory(ApplicationProvider.getApplicationContext()).also { opened += it }) {
        val data = RoomStore(db, clock, Dispatchers.Unconfined).also { it.prepare() }
        val notes = RoomNoteRepository(data)
        val tasks = RoomTaskRepository(data)
        private val spaces = RoomSpaceSyncStore(data, clock)
        val store = RoomContentSyncStore(data, spaces)
        private val http = CloudHttp(server, Dispatchers.Unconfined)
        private val session = VaultCloudSession(HttpCloudApi(http), MemoryVault(signedIn), clock)
        val sync = CloudContentSyncRepository(session, HttpSyncApi(http), HttpSpacesApi(http), spaces, store,
            SseSpaceEvents(session, EventStream { error("not used") }, Dispatchers.Unconfined), CloudCapabilitiesRepository(session, HttpCapabilitiesApi(http)), clock)
        /** In step, with what was just written old enough to go. */
        suspend fun synced() {
            clock.advance(Duration.ofMinutes(1))
            assertEquals(SyncSpacesResult.Synced, sync.sync())
        }
        suspend fun space(name: String): SpaceId = data.edit { spaces.first { it.name == name }.id }
        suspend fun canMove(task: String) = tasks.observeCanMove(TaskId(task)).first()
        suspend fun noteCanMove(note: String) = notes.observeCanMove(NoteId(note)).first()
        suspend fun task(id: String) = tasks.getTask(TaskId(id))!!
    }

    @After fun close() = opened.forEach { it.close() }

    private fun data(title: String) = buildJsonObject { put("schema", 1); put("title", title) }
    private fun JsonObject.space() = getValue("space_id").jsonPrimitive.content
    private fun sinceZero() = server.syncs.count { it.getValue("since").jsonPrimitive.long == 0L }

    /** Anna's space with this account in it, a space of its own, and in each a note and a task Anna made. */
    private fun world() {
        server.putSpace(HOUSE, "House", owner = ANNA to "Anna")
        server.putSpace(MINE, "Mine")
        server.members[MINE] = listOf(ANNA_MINE to "Anna")
        server.putNote(NOTE, HOUSE, "Anna's", "text")
        server.putTask(TASK, HOUSE, data("Anna's"), by = ANNA)
        server.putNote(NOTE_MINE, MINE, "Anna's, in mine", "text")
        server.putTask(TASK_MINE, MINE, data("Anna's, in mine"), by = ANNA_MINE)
        listOf(NOTE, TASK).forEach { server.makers[it] = ANNA }
        listOf(NOTE_MINE, TASK_MINE).forEach { server.makers[it] = ANNA_MINE }
    }

    @Test fun whatSomebodyElseMadeStaysInTheirSpaceAndLeavesOnlyMine() = runBlocking {
        world()
        val phone = Phone()
        phone.synced()
        val (house, mine) = phone.space("House") to phone.space("Mine")
        assertFalse(phone.canMove(TASK))
        assertFalse(phone.noteCanMove(NOTE))
        // the rest of the change is kept: only the move isn't made
        phone.tasks.update(phone.task(TASK).copy(title = "Changed", space = mine))
        assertEquals("Changed" to house, phone.task(TASK).let { it.title to it.space })
        assertNull(phone.notes.moveToSpace(NoteId(NOTE), mine))
        assertEquals(house, phone.notes.getNote(NoteId(NOTE))!!.space)
        val own = phone.tasks.add(Task(TaskId.new(), mine, "Under this"))
        assertFalse(phone.tasks.setParent(TaskId(TASK), own.id))
        // the owner of a space takes anything out of it
        assertTrue(phone.canMove(TASK_MINE))
        assertTrue(phone.noteCanMove(NOTE_MINE))
        phone.tasks.update(phone.task(TASK_MINE).copy(space = house))
        assertNotNull(phone.notes.moveToSpace(NoteId(NOTE_MINE), house))
        phone.synced()
        assertEquals(listOf(HOUSE, HOUSE), listOf(server.task(TASK_MINE)!!.space(), server.note(NOTE_MINE)!!.space()))
        assertEquals("Changed", server.task(TASK)!!.getValue("data").let { (it as JsonObject).getValue("title").jsonPrimitive.content })
        // one whose maker isn't known stays too
        server.putTask(UNKNOWN, HOUSE, data("From before"))
        server.makers[UNKNOWN] = ""
        phone.synced()
        assertFalse(phone.canMove(UNKNOWN))
    }

    @Test fun whatYouMadeGoesAndLeavesWhatOthersPutInIt() = runBlocking {
        world()
        val phone = Phone()
        phone.synced()
        val (house, mine) = phone.space("House") to phone.space("Mine")
        val note = phone.notes.add(Note(NoteId.new(), house, "Ours", "mine"))
        val parent = phone.tasks.add(Task(TaskId.new(), house, "Mine, in the note", noteId = note.id))
        // before the account has it, and after
        assertTrue(phone.canMove(parent.id.value))
        phone.synced()
        assertTrue(phone.canMove(parent.id.value))
        assertTrue(phone.noteCanMove(note.id.value))
        // Anna links a task of hers to the note, and puts one under this account's
        server.putTask(TASK, HOUSE, data("Anna's"), note = note.id.value, by = ANNA)
        server.putTask(SUB, HOUSE, data("Anna's subtask"), parent = parent.id.value, by = ANNA)
        server.makers[SUB] = ANNA
        phone.synced()
        val changed = phone.notes.moveToSpace(note.id, mine)!!
        assertEquals(setOf(parent.id.value, TASK, SUB), changed.map { it.id.value }.toSet())
        assertEquals(mine to note.id, phone.task(parent.id.value).let { it.space to it.noteId })
        assertEquals(house to null, phone.task(TASK).let { it.space to it.noteId })
        assertEquals(house to null, phone.task(SUB).let { it.space to it.parentId })
        phone.synced()
        assertEquals(listOf(MINE, MINE, HOUSE, HOUSE), listOf(server.note(note.id.value)!!, server.task(parent.id.value)!!, server.task(TASK)!!, server.task(SUB)!!).map { it.space() })
        // a task moved on its own leaves such a subtask the same way
        val other = phone.tasks.add(Task(TaskId.new(), house, "Mine, alone"))
        phone.synced()
        server.putTask(SUB, HOUSE, data("Anna's subtask"), parent = other.id.value, by = ANNA)
        phone.synced()
        assertEquals(other.id, phone.task(SUB).parentId)
        phone.tasks.update(phone.task(other.id.value).copy(space = mine))
        assertEquals(mine, phone.task(other.id.value).space)
        assertEquals(house to null, phone.task(SUB).let { it.space to it.parentId })
    }

    @Test fun whoMadeWhatWasAlreadyHereIsAskedOnceWhenTheServerStartsSayingIt() = runBlocking {
        world()
        server.creators = false
        val phone = Phone()
        phone.synced()
        phone.synced()
        assertTrue(phone.canMove(TASK))
        assertEquals(1, sinceZero())
        // the server is updated; the app asks what it can do when it next starts
        server.creators = true
        val again = Phone(phone.db)
        val cursor = again.store.cursor()
        assertEquals(SyncCheck.Due, again.sync.check())
        again.synced()
        assertFalse(again.canMove(TASK))
        assertFalse(again.noteCanMove(NOTE))
        assertTrue(again.canMove(TASK_MINE))
        assertEquals(cursor, again.store.cursor())
        assertEquals("text", again.notes.getNote(NoteId(NOTE))!!.body)
        assertEquals(2, sinceZero())
        assertEquals(SyncCheck.UpToDate, again.sync.check())
        again.synced()
        assertEquals(2, sinceZero())
    }

    @Test fun aMoveTheAccountRefusesIsUndoneHere() = runBlocking {
        world()
        server.creators = false
        val phone = Phone()
        phone.synced()
        // updated while the app is open, which doesn't know yet
        server.creators = true
        val mine = phone.space("Mine")
        phone.tasks.update(phone.task(TASK).copy(space = mine))
        assertNotNull(phone.notes.moveToSpace(NoteId(NOTE), mine))
        phone.synced()
        val house = phone.space("House")
        assertEquals(house, phone.task(TASK).space)
        assertEquals(house, phone.notes.getNote(NoteId(NOTE))!!.space)
        assertEquals(HOUSE, server.task(TASK)!!.space())
        val syncs = server.syncs.size
        phone.synced()
        assertEquals("nothing is left to send", syncs + 1, server.syncs.size)
    }

    private companion object {
        const val HOUSE = "aaaaaaaa-0000-4000-8000-000000000001"
        const val MINE = "aaaaaaaa-0000-4000-8000-000000000002"
        const val ANNA = "bbbbbbbb-0000-4000-8000-000000000001"
        const val ANNA_MINE = "bbbbbbbb-0000-4000-8000-000000000002"
        const val NOTE = "cccccccc-0000-4000-8000-000000000001"
        const val NOTE_MINE = "cccccccc-0000-4000-8000-000000000002"
        const val TASK = "dddddddd-0000-4000-8000-000000000001"
        const val TASK_MINE = "dddddddd-0000-4000-8000-000000000002"
        const val SUB = "dddddddd-0000-4000-8000-000000000003"
        const val UNKNOWN = "dddddddd-0000-4000-8000-000000000004"
    }
}
