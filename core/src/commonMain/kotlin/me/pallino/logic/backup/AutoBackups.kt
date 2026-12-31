package me.pallino.logic.backup

/**
 * The automatic backup: a full one a day, as Pallino opens, kept where the app is; the newest [KEEP] stay. The name of a
 * file has the day it was made. When it is made, and which ones go, is the same everywhere; writing them is each app's.
 */
object AutoBackups {
    const val KEEP = 7
    private const val PREFIX = "pallino-auto-"
    private val name = Regex("$PREFIX(\\d{4}-\\d{2}-\\d{2})\\.json")

    /** The file of [day] (ISO, "2026-10-27"). */
    fun nameOf(day: String) = "$PREFIX$day.json"

    /** The day the file [name] was made, or null: it isn't an automatic backup. */
    fun dayOf(name: String): String? = this.name.matchEntire(name)?.groupValues?.get(1)

    /**
     * Whether one is to be made [today], with the files [made] so far: it is [on], and there is somebody and something of
     * theirs. With nothing to keep (a new start, or after Erase data) none is made, so empty days don't push the good ones out.
     */
    fun due(on: Boolean, hasUser: Boolean, hasOwnData: Boolean, made: List<String>, today: String): Boolean =
        on && hasUser && hasOwnData && nameOf(today) !in made

    /** The automatic backups among [files], newest first. */
    fun list(files: List<String>): List<String> = files.filter { dayOf(it) != null }.sortedDescending()

    /** Those of [files] past the newest [KEEP]. */
    fun old(files: List<String>): List<String> = list(files).drop(KEEP)
}
