package me.pallino.logic.backup

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** The files of a backup, as core/contracts/backups.json has them for the web too. */
class BackupsContractTest {
    private val contract = checkNotNull(javaClass.getResourceAsStream("/backups.json")).bufferedReader().use { Json.parseToJsonElement(it.readText()).jsonObject }

    private fun cases(of: String) = contract.getValue(of).jsonArray.map { it.jsonObject }.also { check(it.isNotEmpty()) }
    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.contentOrNull
    private fun JsonObject.yes(key: String) = getValue(key).jsonPrimitive.boolean
    private fun JsonObject.texts(key: String) = getValue(key).jsonArray.map { it.jsonPrimitive.content }

    @Test fun theDayOfAnAutomaticBackup() = cases("days").forEach { c ->
        assertEquals(c.text("day"), AutoBackups.dayOf(c.text("file")!!))
        c.text("day")?.let { assertEquals(c.text("file"), AutoBackups.nameOf(it)) }
    }

    @Test fun whenOneIsDue() = cases("due").forEach { c ->
        assertEquals(c.text("name"), c.yes("expected"), AutoBackups.due(c.yes("on"), c.yes("hasUser"), c.yes("hasOwnData"), c.texts("made"), c.text("today")!!))
    }

    @Test fun whichOnesGo() = cases("old").forEach { c -> assertEquals(c.text("name"), c.texts("expected"), AutoBackups.old(c.texts("files"))) }

    @Test fun whichPicturesAZipHas() = cases("entries").forEach { c -> assertEquals(c.text("entry"), c.text("picture"), BackupZip.pictureOf(c.text("entry")!!)) }
}
