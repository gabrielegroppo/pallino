package me.pallino.logic.backup

/**
 * A backup with the pictures its notes show: a zip of its JSON ([ENTRY]) and of the pictures, each in [IMAGES] under its
 * name, which is its hash. A backup whose notes show none is the JSON alone, as every backup was once.
 */
object BackupZip {
    const val ENTRY = "backup.json"
    const val IMAGES = "img"

    /** A picture bigger than this in a zip isn't read. */
    const val MAX_PICTURE_BYTES = 30 * 1024 * 1024

    /** img/<hash>.<ext>, in whatever folder, and nothing else: a name can't climb out of it. */
    private val picture = Regex("(?:.*/)?$IMAGES/([0-9a-f]{64}\\.(?:webp|png|jpe?g|gif))")

    /** The name a picture goes by in a zip. */
    fun entryOf(file: String) = "$IMAGES/$file"

    /** The picture the [entry] of a zip holds ("<hash>.webp"), or null: it isn't one. */
    fun pictureOf(entry: String): String? = picture.matchEntire(entry)?.groupValues?.get(1)
}
