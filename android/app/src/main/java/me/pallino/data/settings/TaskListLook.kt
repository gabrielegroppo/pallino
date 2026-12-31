package me.pallino.data.settings

/** How the list of every task tells one task, and one section, from the next; chosen in Profile. [key] is how it is saved. */
enum class TaskListLook(val key: String) {
    /** Each task is on a card of its own. */
    Cards("cards"),
    /** Each section, such as Today, is on a background of its own. */
    Sections("sections"),
    /** Each task is on its card, and an outline goes around each section. */
    Both("both");

    companion object {
        val Default = Both

        /** The one saved as [key]; never chosen, or one unknown here, the usual one. */
        fun read(key: String?): TaskListLook = entries.firstOrNull { it.key == key } ?: Default
    }
}
