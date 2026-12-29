package me.pallino.data.ai

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

/** What Rambler asks is the same here and in Pallino Cloud (internal/rambler), which is tried with the same file. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RamblerContractTest {
    private val contract = JSONObject(checkNotNull(javaClass.getResourceAsStream("/rambler.json")).bufferedReader().use { it.readText() })

    private fun strings(array: JSONArray) = (0 until array.length()).map(array::getString)

    @Test fun thePromptIsTheOneOfTheContract() {
        assertEquals(contract.getInt("version"), RamblerProtocol.VERSION)
        assertEquals(strings(contract.getJSONArray("prompt")).joinToString("\n"), RamblerProtocol.SYSTEM)
    }

    @Test fun theTranscriptIsAskedAboutAsInTheContract() {
        val case = contract.getJSONObject("input")
        val spaces = case.getJSONArray("spaces").let { list ->
            (0 until list.length()).map(list::getJSONObject).map { AiSpace(it.getString("name"), strings(it.getJSONArray("people")), strings(it.getJSONArray("projects"))) }
        }
        val request = TaskExtractionRequest(case.getString("text"), LocalDateTime.parse(case.getString("now")), ZoneId.of(case.getString("timezone")), spaces = spaces)
        val (asked, expected) = listOf(RamblerProtocol.input(request).lines(), strings(case.getJSONArray("lines"))).map { lines -> lines.partition { it.startsWith("spaces: ") } }
        assertEquals(expected.second, asked.second)
        // the order of a JSON object's fields says nothing
        fun told(line: String) = JSONArray(line.removePrefix("spaces: ")).let { list ->
            (0 until list.length()).map(list::getJSONObject).map { listOf(it.getString("id"), it.getString("name"), strings(it.getJSONArray("people")), strings(it.getJSONArray("projects"))) }
        }
        assertEquals(told(expected.first.single()), told(asked.first.single()))
    }
}
