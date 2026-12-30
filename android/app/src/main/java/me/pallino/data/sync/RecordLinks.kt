package me.pallino.data.sync

/** Where the account has a record: its space, project, note and parent, by their ids there; empty for none, or not known. */
internal data class RecordLinks(val space: String = "", val project: String = "", val note: String = "", val parent: String = "") {
    /** As task_sync keeps them in one column (base_links). */
    fun ofTask(): String = "$space $project $note $parent"

    /** As note_sync does. */
    fun ofNote(): String = "$space $project"

    companion object {
        /** The links of a base_links column; none known when there is nothing in it. */
        fun read(text: String?): RecordLinks {
            val ids = text.orEmpty().split(' ')
            fun at(i: Int) = ids.getOrElse(i) { "" }
            return RecordLinks(at(0), at(1), at(2), at(3))
        }
    }
}
