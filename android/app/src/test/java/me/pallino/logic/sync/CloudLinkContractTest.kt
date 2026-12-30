package me.pallino.logic.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** The ring around the user's picture, as core/contracts/cloud-link.json has it for the web too. */
class CloudLinkContractTest {
    @Test fun theSameRingAsOnTheWeb() {
        val text = checkNotNull(javaClass.getResourceAsStream("/cloud-link.json")).bufferedReader().use { it.readText() }
        val cases = Json.parseToJsonElement(text).jsonObject.getValue("cases").jsonArray.map { it.jsonObject }
        check(cases.isNotEmpty())
        for (c in cases) {
            fun field(key: String) = c.getValue(key).jsonPrimitive
            val link = CloudLink.of(field("signedIn").boolean, field("ended").boolean, field("network").boolean, field("failed").boolean)
            assertEquals(field("name").content, field("expected").content, link.name.lowercase())
        }
    }
}
