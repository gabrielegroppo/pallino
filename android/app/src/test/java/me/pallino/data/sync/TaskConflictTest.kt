package me.pallino.data.sync

import androidx.test.core.app.ApplicationProvider
import me.pallino.data.ME
import me.pallino.data.Note
import me.pallino.data.NoteId
import me.pallino.data.Recurrence
import me.pallino.data.RepeatUnit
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
import me.pallino.data.remote.CloudHttp
import me.pallino.data.remote.EventStream
import me.pallino.data.remote.HttpTransport
import me.pallino.data.spaces.SyncSpacesResult
import me.pallino.data.spaces.local.RoomSpaceSyncStore
import me.pallino.data.spaces.remote.HttpSpacesApi
import me.pallino.data.spaces.remote.SseSpaceEvents
import me.pallino.data.sync.local.RoomContentSyncStore
import me.pallino.data.sync.remote.CloudCapabilitiesRepository
import me.pallino.data.sync.remote.CloudContentSyncRepository
import me.pallino.data.sync.remote.HttpCapabilitiesApi
import me.pallino.data.sync.remote.HttpSyncApi
import me.pallino.data.tasks.ConflictKind
import me.pallino.data.tasks.TaskConflict
import me.pallino.data.tasks.TaskPart
import me.pallino.data.tasks.local.RoomTaskConflictRepository
import me.pallino.data.tasks.local.TASK_CONFLICTS
import me.pallino.data.transfer.local.RoomTransferRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/**
 * What becomes of a task (and of a note's header) changed here and on the account, by the same rules as the web's
 * taskConflicts.test.ts: joined field by field, asked when two people changed the same one. The account is a
 * [ContentServer], Anna's changes are put there as she would have made them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TaskConflictTest {
    private val clock = MovingClock(Instant.parse("2027-01-04T10:00:00Z"))
    private val server = ContentServer(clock)
    private val db = PallinoDatabase.inMemory(ApplicationProvider.getApplicationContext())
    private val data = RoomStore(db, clock, Dispatchers.Unconfined).also { it.prepare() }
    private val spaces = RoomSpaceSyncStore(data, clock)
    /** After the account has answered, before this phone has read it. */
    private var onAnswer: (() -> Unit)? = null
    private val http = CloudHttp(HttpTransport { request -> server.send(request).also { if (request.url.endsWith("/v1/sync")) onAnswer?.also { onAnswer = null }?.invoke() } }, Dispatchers.Unconfined)
    private val far = Instant.parse("2028-01-01T00:00:00Z")
    private val session = VaultCloudSession(HttpCloudApi(http),
        MemoryVault(SavedSession("https://example.test", CloudProfile("a@example.test", "Ada", "Test", "id"), "token", far, "refresh", far)), clock)
    private val sync = CloudContentSyncRepository(session, HttpSyncApi(http), HttpSpacesApi(http), spaces, RoomContentSyncStore(data, spaces),
        SseSpaceEvents(session, EventStream { error("not used") }, Dispatchers.Unconfined), CloudCapabilitiesRepository(session, HttpCapabilitiesApi(http)), clock)
    private val conflicts = RoomTaskConflictRepository(data)

    private val anna = "6f0c0000-0000-4000-8000-00000000a11a"
    private val id = TaskId("6f0c0000-0000-4000-8000-0000000000a1")
    private val space get() = server.spaces.keys.first()
    private val report = buildJsonObject {
        put("schema", 1); put("title", "Report"); put("deadline", "2027-01-10"); put("prio", 3); put("tags", JsonArray(listOf(JsonPrimitive("work"))))
    }

    @Before fun report() = runBlocking {
        synced()
        server.addMember(space, anna, "Anna")
        server.putTask(id.value, space, report, by = anna)
        synced()
    }

    @After fun close() = db.close()

    private suspend fun synced() = assertEquals(SyncSpacesResult.Synced, sync.sync())
    private suspend fun here() = data.edit { task(id) }
    private suspend fun change(change: Task.() -> Task) { data.edit { updateTask(task(id)!!.change()) } }
    private suspend fun asked(): List<TaskConflict> = conflicts.observeConflicts().first()
    private suspend fun kept() = data.meta(TASK_CONFLICTS)[TASK_CONFLICTS]
    private fun there() = server.task(id.value)
    private fun JsonObject.data(key: String) = (getValue("data").jsonObject[key] as? JsonPrimitive)?.content
    private fun later() = clock.advance(Duration.ofMinutes(1))
    private fun day(d: Int) = LocalDate.of(2027, 1, d)

    /** The task on the account with [fields] of its data changed, by Anna when not said. */
    private fun writes(vararg fields: Pair<String, JsonElement>, by: String = anna) {
        val now = there()?.getValue("data")?.jsonObject ?: report
        server.putTask(id.value, space, JsonObject(now + fields), by = by)
    }
    private val String.json get() = JsonPrimitive(this)

    @Test fun differentFieldsStayBoth() = runBlocking {
        change { copy(prio = 1, desc = "mine") }
        later()
        writes("title" to "Final report".json, "tags" to JsonArray(listOf("work".json, "urgent".json)))
        synced()
        here()!!.let { assertEquals(listOf("Final report", 1, "mine", listOf("work", "urgent")), listOf(it.title, it.prio, it.desc, it.tags)) }
        there()!!.let { assertEquals(listOf("Final report", "1", "mine"), listOf(it.data("title"), it.data("prio"), it.data("desc"))) }
        assertEquals(emptyList<TaskConflict>(), asked())
        assertEquals(SyncCheck.UpToDate, sync.check())
    }

    @Test fun theSameValueFromBothIsNoConflictAndNothingGoes() = runBlocking {
        change { copy(deadline = day(12)) }
        writes("deadline" to "2027-01-12".json)
        val head = server.revision
        synced()
        assertEquals(emptyList<TaskConflict>(), asked())
        assertEquals(head, server.revision)
        assertEquals(SyncCheck.UpToDate, sync.check())
    }

    @Test fun ofAFieldOfLittleWeightTheLatestStaysWithoutAsking() = runBlocking {
        writes("prio" to JsonPrimitive(2))
        later()
        change { copy(prio = 1) }
        synced()
        assertEquals(1, here()!!.prio)
        assertEquals("1", there()!!.data("prio"))
        change { copy(prio = 2) }
        later()
        writes("prio" to JsonPrimitive(3))
        synced()
        assertEquals(3, here()!!.prio)
        assertEquals(emptyList<TaskConflict>(), asked())
    }

    @Test fun theDeadlineFromTwoPeopleIsAskedAndTheRestGoesAtOnce() = runBlocking {
        change { copy(deadline = day(12), prio = 1) }
        writes("deadline" to "2027-01-08".json)
        later()
        synced()
        // Anna's got there first: it stays, on the account and here, while mine is kept aside
        assertEquals(day(8), here()!!.deadline)
        assertEquals(listOf("2027-01-08", "1"), listOf(there()!!.data("deadline"), there()!!.data("prio")))
        val c = asked().single()
        assertEquals(
            TaskConflict(id, ConflictKind.Deadline, "Report", here()!!.space, "Anna",
                TaskPart.Deadline(day(10), ""), TaskPart.Deadline(day(12), ""), TaskPart.Deadline(day(8), "")),
            c,
        )
        conflicts.settle(c, mine = true)
        assertEquals(day(12), here()!!.deadline)
        assertNull(kept())
        synced()
        assertEquals("2027-01-12", there()!!.data("deadline"))
        assertEquals(emptyList<TaskConflict>(), asked())
    }

    @Test fun theirsChosenThereIsNothingMoreToSend() = runBlocking {
        change { copy(title = "Mine", day = day(5), time = "9:00 AM", who = ME, recurrence = Recurrence(RepeatUnit.Week)) }
        writes("title" to "Hers".json, "due" to "2027-01-06".json, "who" to anna.json,
            "recurrence" to buildJsonObject { put("unit", "Day"); put("interval", 2) })
        synced()
        val all = asked()
        assertEquals(listOf(ConflictKind.Title, ConflictKind.Day, ConflictKind.Repeat, ConflictKind.Who), all.map { it.kind })
        all.first { it.kind == ConflictKind.Who }.let { assertEquals(TaskPart.Who(ME) to TaskPart.Who("Anna"), it.mine to it.theirs) }
        val head = server.revision
        all.forEach { conflicts.settle(it, mine = false) }
        synced()
        here()!!.let { assertEquals(listOf("Hers", day(6), "", "Anna", "Every 2 days"), listOf(it.title, it.day, it.time, it.who, it.recurrence?.label)) }
        assertEquals(head, server.revision)
        assertNull(kept())
    }

    @Test fun mineChosenForEveryFieldGoes() = runBlocking {
        change { copy(title = "Mine", day = day(5), time = "9:00 AM", who = ME, recurrence = Recurrence(RepeatUnit.Week)) }
        writes("title" to "Hers".json, "due" to "2027-01-06".json, "who" to anna.json,
            "recurrence" to buildJsonObject { put("unit", "Day"); put("interval", 2) })
        synced()
        asked().forEach { conflicts.settle(it, mine = true) }
        synced()
        here()!!.let { assertEquals(listOf("Mine", day(5), "9:00 AM", ME, RepeatUnit.Week), listOf(it.title, it.day, it.time, it.who, it.recurrence?.unit)) }
        assertEquals(listOf("Mine", server.membership(space)), listOf(there()!!.data("title"), there()!!.data("who")))
        assertNull(kept())
    }

    @Test fun whatWaitsForAnAnswerIsForgottenWithTheAccountAndWithEverything() = runBlocking {
        suspend fun conflict(title: String) {
            change { copy(title = "$title, mine") }
            writes("title" to title.json)
            synced()
            assertTrue(title in kept()!!)
        }
        conflict("Hers")
        spaces.forAccount("https://other.example.test another")
        assertNull(kept())
        synced()
        conflict("Hers again")
        spaces.forget()
        assertNull(kept())
        synced()
        conflict("Hers at last")
        RoomTransferRepository(data).eraseAll()
        assertNull(kept())
    }

    @Test fun fromAnotherDeviceOfThisAccountTheLatestStaysWithoutAsking() = runBlocking {
        writes("title" to "There".json, by = server.membership(space))
        later()
        change { copy(title = "Here") }
        synced()
        assertEquals("Here", here()!!.title)
        assertEquals("Here", there()!!.data("title"))
        change { copy(title = "Here again") }
        later()
        writes("title" to "There, later".json, by = server.membership(space))
        synced()
        assertEquals("There, later", here()!!.title)
        assertEquals(emptyList<TaskConflict>(), asked())
    }

    @Test fun changedAgainBeforeTheAnswerIsNoConflictWithOneself() = runBlocking {
        change { copy(title = "First") }
        onAnswer = { runBlocking { later(); change { copy(title = "Second") } } }
        synced()
        assertEquals("Second", here()!!.title)
        assertEquals("Second", there()!!.data("title"))
        assertEquals(emptyList<TaskConflict>(), asked())
    }

    @Test fun aConflictFollowsWhatTheOtherWritesNext() = runBlocking {
        change { copy(title = "Mine") }
        writes("title" to "Hers".json)
        synced()
        writes("title" to "Hers, better".json)
        synced()
        asked().single().let { assertEquals(TaskPart.Title("Mine") to TaskPart.Title("Hers, better"), it.mine to it.theirs) }
        // Anna puts what this phone had put: settled
        writes("title" to "Mine".json)
        synced()
        assertNull(kept())
    }

    @Test fun aConflictEndsWhenTheValueIsWrittenHere() = runBlocking {
        change { copy(title = "Mine") }
        writes("title" to "Hers".json)
        synced()
        change { copy(title = "Something else") }
        assertEquals(emptyList<TaskConflict>(), asked())
        writes("prio" to JsonPrimitive(1))
        synced()
        assertEquals("Something else", here()!!.title)
        assertNull(kept())
    }

    @Test fun fromAStateNotKnownNothingIsJoinedAndTheLaterStays() = runBlocking {
        later()
        change { copy(title = "Mine") }
        data.editWithSync { _, dao -> dao.upsertTaskSync(dao.taskSync(listOf(id.value)).map { it.copy(raw = null) }) }
        writes("title" to "Hers".json, "prio" to JsonPrimitive(1))
        later()
        change { copy(title = "Mine, later") }
        synced()
        assertFalse("if_unchanged" in server.syncs.last { it["tasks"] != null }.toString())
        assertEquals(listOf("Mine, later", "3"), listOf(there()!!.data("title"), there()!!.data("prio")))
        assertEquals(emptyList<TaskConflict>(), asked())
    }

    @Test fun deletedHereAndChangedByTheOtherItIsBackAndTheUserSays() = runBlocking {
        data.edit { deleteTask(id) }
        writes("title" to "Hers".json)
        later()
        synced()
        assertEquals("Hers", here()!!.title)
        val c = asked().single()
        assertEquals(Triple(ConflictKind.Deleted, "Hers", "Anna"), Triple(c.kind, c.title, c.by))
        conflicts.settle(c, mine = true)
        assertNull(here())
        assertNull(kept())
        synced()
        assertNull(there())
    }

    @Test fun deletedHereAndNothingOfItChangedItGoes() = runBlocking {
        data.edit { deleteTask(id) }
        writes()
        synced()
        assertNull(here())
        assertNull(there())
        assertEquals(emptyList<TaskConflict>(), asked())
    }

    @Test fun deletedHereAndChangedOnAnotherDeviceOfThisAccountTheLatestStays() = runBlocking {
        data.edit { deleteTask(id) }
        later()
        writes("title" to "There, later".json, by = server.membership(space))
        synced()
        assertEquals("There, later", here()!!.title)
        later()
        writes("title" to "There".json, by = server.membership(space))
        later()
        data.edit { deleteTask(id) }
        synced()
        assertNull(here())
        assertNull(there())
        assertEquals(emptyList<TaskConflict>(), asked())
    }

    @Test fun changedHereAndDeletedByTheOtherItWaitsInTheTrash() = runBlocking {
        change { copy(title = "Mine") }
        server.deleteTask(id.value)
        synced()
        assertNull(here())
        val c = asked().single()
        assertEquals(Triple(ConflictKind.Gone, "Mine", ""), Triple(c.kind, c.title, c.by))
        conflicts.settle(c, mine = true)
        assertEquals("Mine", here()!!.title)
        assertNull(kept())
        synced()
        assertEquals("Mine", there()!!.data("title"))
        assertEquals("Mine", here()!!.title)
    }

    @Test fun leftDeletedItStaysInTheTrash() = runBlocking {
        change { copy(title = "Mine") }
        server.deleteTask(id.value)
        synced()
        conflicts.settle(asked().single(), mine = false)
        synced()
        assertNull(here())
        assertNull(there())
        assertTrue(data.edit { trash.any { e -> e.tasks.any { it.title == "Mine" } } })
        assertNull(kept())
    }

    @Test fun whereOnlyThisAccountIsTheLatestStaysWithoutAsking() = runBlocking {
        data.edit { addSpace("Alone", 2) }
        val own = data.edit { addTask(Task(TaskId.new(), spaces.first { it.name == "Alone" }.id, "Kept")) }
        val gone = data.edit { addTask(Task(TaskId.new(), own.space, "Gone")) }
        synced()
        data.edit { updateTask(task(gone.id)!!.copy(title = "Gone, changed")) }
        later()
        server.deleteTask(own.id.value)
        server.deleteTask(gone.id.value)
        later()
        data.edit { updateTask(task(own.id)!!.copy(title = "Kept, changed")) }
        synced()
        assertEquals("Kept, changed", (server.task(own.id.value)!!).data("title"))
        assertNull(server.task(gone.id.value))
        assertNull(data.edit { task(gone.id) })
        assertEquals(emptyList<TaskConflict>(), asked())
    }

    @Test fun aNotePinnedHereAndTaggedThereIsBoth() = runBlocking {
        val note = data.edit { addNote(Note(NoteId.new(), spaces.first().id, "Trip", "Rome")) }
        later()
        synced()
        data.edit { updateNote(note(note.id)!!.copy(pinned = true)) }
        later()
        val was = server.note(note.id.value)!!.getValue("data").jsonObject
        server.putHeader(note.id.value, JsonObject(was + ("tags" to JsonArray(listOf("travel".json)))))
        synced()
        data.edit { note(note.id)!! }.let { assertEquals(listOf(true, listOf("travel"), "Rome"), listOf(it.pinned, it.tags, it.body)) }
        val header = server.note(note.id.value)!!.getValue("data").jsonObject
        assertEquals(listOf("true", "[\"travel\"]"), listOf(header.getValue("pinned").toString(), header.getValue("tags").toString()))
        assertEquals(SyncCheck.UpToDate, sync.check())
    }
}
