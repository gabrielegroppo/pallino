package me.pallino.logic.projects

import kotlin.test.Test
import kotlin.test.assertEquals

/** The cases are in contracts/subtask-project.json, which both apps read. */
class SubtaskProjectTest {
    @Test fun neverAProjectItCannotHave() {
        val projects = listOf(null, "a", "b", "c")
        for (own in projects) for (was in projects) for (now in projects) {
            assertEquals(null, projectOfSubtask(own, was, now) { false })
            assertEquals(if (own == was) now else own, projectOfSubtask(own, was, now) { true })
        }
    }
}
