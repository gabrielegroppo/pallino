package me.pallino.logic.tasks

/** The address a task's description leads to: a GitHub issue's, a booking's. */
object TaskLink {
    private val START = Regex("""(?<![\p{L}\p{N}])https?://[\p{L}\p{N}\[]""", RegexOption.IGNORE_CASE)
    private const val AFTER = ".,;:!?'\"”’»>*_"
    private const val OPEN = "(["
    private const val CLOSED = ")]"

    /**
     * The first web address in [description], or null. The punctuation of the sentence around it isn't part of it, nor is a
     * bracket that was opened before it. Only http and https: what is opened from a task is a web page.
     */
    fun of(description: String): String? {
        val start = START.find(description)?.range?.first ?: return null
        var end = start
        while (end < description.length && !description[end].isWhitespace() && description[end] !in "<>") end++
        while (end > start) {
            val last = description[end - 1]
            val opened = CLOSED.indexOf(last).takeIf { it >= 0 }?.let { OPEN[it] }
            val stray = opened != null && description.substring(start, end).let { url -> url.count { it == last } > url.count { it == opened } }
            if (last !in AFTER && !stray) break
            end--
        }
        return description.substring(start, end)
    }

    /** [link] as it is shown: without what every address starts with. */
    fun shown(link: String): String = link.substringAfter("://").removePrefix("www.").trimEnd('/')
}
