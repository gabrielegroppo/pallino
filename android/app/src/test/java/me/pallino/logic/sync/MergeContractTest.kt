package me.pallino.logic.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Two changes of the same record from the same state, as core/contracts/merge.json has them for the web too. */
class MergeContractTest {
    private val contract = Json.parseToJsonElement(checkNotNull(javaClass.getResourceAsStream("/merge.json")).bufferedReader().use { it.readText() }).jsonObject

    private fun cases(key: String) = contract.getValue(key).jsonArray.map { it.jsonObject }.also { check(it.isNotEmpty()) }
    private fun JsonObject.version(key: String) = getValue(key).jsonObject
    private fun JsonObject.text(key: String, default: String = "") = this[key]?.jsonPrimitive?.content ?: default
    private fun JsonObject.int(key: String, default: Int = 0) = this[key]?.jsonPrimitive?.int ?: default
    private fun JsonObject.flag(key: String) = this[key]?.jsonPrimitive?.boolean ?: false
    private fun JsonObject.list(key: String) = this[key]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()

    private fun task(o: JsonObject) = TaskVersion(
        o.text("space"), o.text("project"), o.text("note"), o.text("parent"), o.text("title"), o.text("desc"), o.text("due"), o.text("time"),
        o.text("deadline"), o.text("deadlineTime"), o.text("repeat"), o.int("anchorDay"), o.text("who"), o.int("prio", 4), o.int("minutes"),
        o.text("location"), o.list("tags"), o.list("reminders"), o.flag("done"), o.flag("started"), o.text("habit"), o.text("source"),
    )
    private fun note(o: JsonObject) = NoteVersion(o.text("space"), o.text("project"), o.text("type", "note"), o.flag("pinned"), o.flag("archived"), o.list("tags"))

    @Test fun theSameTaskAsOnTheWeb() {
        for (c in cases("task")) {
            val name = c.text("name")
            val merged = mergeTask(task(c.version("base")), task(c.version("mine")), task(c.version("theirs")), c.flag("later"), c.flag("ask"))
            assertTrue(name, task(c.version("expected")) == merged.task)
            assertEquals(name, c.list("asked"), merged.asked.map { it.key })
            assertEquals(name, c.flag("differs"), merged.differs)
        }
    }

    @Test fun theSameNoteAsOnTheWeb() {
        for (c in cases("note")) {
            val merged = mergeNote(note(c.version("base")), note(c.version("mine")), note(c.version("theirs")), c.flag("later"))
            assertTrue(c.text("name"), note(c.version("expected")) == merged.note)
            assertEquals(c.text("name"), c.flag("differs"), merged.differs)
        }
    }

    @Test fun theSameSayOnWhatWasDeleted() {
        for (c in cases("deleted")) assertEquals(c.text("name"), c.flag("expected"), changedSince(task(c.version("base")), task(c.version("theirs"))))
    }
}
