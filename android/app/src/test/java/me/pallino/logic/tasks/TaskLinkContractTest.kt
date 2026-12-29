package me.pallino.logic.tasks

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** The address a task's description leads to, as core/contracts/task-link.json has it for the web too. */
class TaskLinkContractTest {
    @Test fun theSameLinkAsOnTheWeb() {
        val text = checkNotNull(javaClass.getResourceAsStream("/task-link.json")).bufferedReader().use { it.readText() }
        val cases = Json.parseToJsonElement(text).jsonObject.getValue("cases").jsonArray.map { it.jsonObject }
        check(cases.isNotEmpty())
        for (c in cases) {
            fun field(key: String) = c.getValue(key).jsonPrimitive.contentOrNull
            val link = TaskLink.of(field("description").orEmpty())
            assertEquals(field("name"), field("link"), link)
            assertEquals(field("name"), field("shown"), link?.let(TaskLink::shown))
        }
    }
}
