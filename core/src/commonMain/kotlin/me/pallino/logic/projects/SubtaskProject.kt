package me.pallino.logic.projects

/**
 * The project of a subtask once its parent has gone from project [was] to [now], or to another space: a subtask in its
 * parent's project goes with it, one with a project of its [own] keeps it, as long as it is one it can have ([fits]: a
 * project is only of its own space).
 */
fun <P : Any> projectOfSubtask(own: P?, was: P?, now: P?, fits: (P) -> Boolean): P? =
    (if (own == was) now else own)?.takeIf(fits)
