package me.pallino.logic.news

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.pallino.data.news.News
import org.junit.Assert.assertEquals
import org.junit.Test

/** How `whats-new.md` is read, as core/contracts/whats-new.json has it for the web too. */
class WhatsNewContractTest {
    @Test fun theSameNewsAsOnTheWeb() {
        val text = checkNotNull(javaClass.getResourceAsStream("/whats-new.json")).bufferedReader().use { it.readText() }
        val cases = Json.parseToJsonElement(text).jsonObject.getValue("cases").jsonArray.map { it.jsonObject }
        check(cases.isNotEmpty())
        for (c in cases) {
            val name = c.getValue("name").jsonPrimitive.content
            val expected = c.getValue("releases").jsonArray.map { it.jsonObject }
            val read = readReleases(c.getValue("text").jsonArray.joinToString("\n") { it.jsonPrimitive.content })
            assertEquals(name, expected.map { r ->
                val news = r.getValue("news").jsonArray.map { it.jsonObject }
                    .map { n -> News(n.getValue("part").jsonPrimitive.content, n.getValue("lines").jsonArray.map { it.jsonPrimitive.content }) }
                WrittenRelease(r.getValue("version").jsonPrimitive.contentOrNull, r.getValue("day").jsonPrimitive.contentOrNull, news)
            }, read)
            assertEquals(name, expected.map { it.getValue("mark").jsonPrimitive.content }, read.map { newsMark(it.news) })
        }
    }
}
