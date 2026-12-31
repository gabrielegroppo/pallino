package me.pallino.logic.backup

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The other cases are in contracts/backups.json, which both apps read. */
class AutoBackupsTest {
    private fun day(n: Int) = "2026-10-${n.toString().padStart(2, '0')}"

    @Test fun madeEveryDayTheLastSevenStay() {
        var files = emptyList<String>()
        for (n in 1..20) {
            assertTrue(AutoBackups.due(on = true, hasUser = true, hasOwnData = true, made = files, today = day(n)))
            files = files + AutoBackups.nameOf(day(n))
            files = files - AutoBackups.old(files).toSet()
            assertFalse(AutoBackups.due(on = true, hasUser = true, hasOwnData = true, made = files, today = day(n)))
        }
        assertEquals((20 downTo 14).map(::day), AutoBackups.list(files).map { AutoBackups.dayOf(it) })
    }

    @Test fun aPictureKeepsItsName() {
        val file = "0a".repeat(32) + ".webp"
        assertEquals(file, BackupZip.pictureOf(BackupZip.entryOf(file)))
        assertNull(BackupZip.pictureOf(BackupZip.ENTRY))
    }
}
