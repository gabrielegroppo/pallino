package me.pallino.logic.projects

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** A subtask's project after its parent has moved, as core/contracts/subtask-project.json has it for the web too. */
class SubtaskProjectContractTest {
    @Test fun theSameProjectAsOnTheWeb() {
        val text = checkNotNull(javaClass.getResourceAsStream("/subtask-project.json")).bufferedReader().use { it.readText() }
        val cases = Json.parseToJsonElement(text).jsonObject.getValue("cases").jsonArray.map { it.jsonObject }
        check(cases.isNotEmpty())
        for (c in cases) {
            fun project(key: String) = c.getValue(key).jsonPrimitive.contentOrNull
            val fits = c.getValue("fits").jsonArray.map { it.jsonPrimitive.content }
            assertEquals(project("name"), project("expected"), projectOfSubtask(project("own"), project("was"), project("now")) { it in fits })
        }
    }
}
