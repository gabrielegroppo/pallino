@file:OptIn(ExperimentalJsExport::class)

import me.pallino.logic.backup.AutoBackups
import me.pallino.logic.backup.BackupZip

/** JS boundary of [AutoBackups] and [BackupZip]: names of files, days as "2026-10-27". */

@JsExport
fun autoBackupName(day: String): String = AutoBackups.nameOf(day)

@JsExport
fun autoBackupDay(name: String): String? = AutoBackups.dayOf(name)

@JsExport
fun autoBackupDue(on: Boolean, hasUser: Boolean, hasOwnData: Boolean, made: Array<String>, today: String): Boolean =
    AutoBackups.due(on, hasUser, hasOwnData, made.asList(), today)

@JsExport
fun autoBackupList(files: Array<String>): Array<String> = AutoBackups.list(files.asList()).toTypedArray()

@JsExport
fun autoBackupOld(files: Array<String>): Array<String> = AutoBackups.old(files.asList()).toTypedArray()

@JsExport
fun backupEntry(): String = BackupZip.ENTRY

@JsExport
fun backupPicture(entry: String): String? = BackupZip.pictureOf(entry)

@JsExport
fun backupPictureEntry(file: String): String = BackupZip.entryOf(file)

@JsExport
fun mostPictureBytes(): Int = BackupZip.MAX_PICTURE_BYTES
