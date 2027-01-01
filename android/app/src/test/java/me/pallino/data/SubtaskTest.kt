package me.pallino.data

import me.pallino.logic.rankAll
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtaskTest {
    private fun store() = demoStore()

    @Test
    fun subtasksInheritTagsAndProjectOnly() {
        val s = store()
        val parent = s.task(tid(2))!! // Rotaract, Charity dinner, !!!, today 6 PM, #dinner, assigned to Luca, linked to a note
        val sub = s.addSubtask(tid(2), Task(tid(0), sid(0), "Print the menus", day = inDays(3), tags = listOf("print")))!!
        assertEquals(tid(2), sub.parentId)
        assertEquals(listOf("dinner", "print"), sub.tags)
        assertEquals(parent.space, sub.space)
        assertEquals(PROJECT_DINNER, sub.projectId)
        assertEquals(4, sub.prio)
        assertEquals(inDays(3), sub.day)
        // not Luca's: yours, as any task that doesn't say who it is for
        assertEquals(ME, sub.who)
        assertNull(sub.noteId)
    }

    @Test
    fun twoLevelsOnly() {
        val s = store()
        // demo: 2 → 14, 15, 16
        assertEquals(listOf(tid(14), tid(15), tid(16)), s.children(tid(2)).map { it.id })
        assertEquals(listOf(tid(2)), s.ancestors(tid(16)).map { it.id })
        assertEquals(0 to 3, s.progress(tid(2)))
        s.toggleTask(tid(16))
        assertEquals(1 to 3, s.progress(tid(2)))
        // a subtask can't have subtasks
        assertFalse(s.canHaveSubtasks(tid(16)))
        assertNull(s.addSubtask(tid(16), Task(tid(0), sid(0), "Too deep", day = inDays(0))))
        assertTrue(s.children(tid(16)).isEmpty())
    }

    @Test
    fun deeperTreesFromOldDataAreFlattened() {
        val old = demoTasks().map { if (it.id == tid(16)) it.copy(parentId = tid(15)) else it }
        val s = started(MemoryPersistence(tasks = old))
        assertEquals(tid(2), s.task(tid(16))!!.parentId)
        assertTrue(s.tasks.all { t -> t.parentId == null || s.task(t.parentId)?.parentId == null })
    }

    @Test
    fun subtasksAreMadeByAssociation() {
        val s = store()
        val call = s.task(tid(3))!! // Personal, "Call the dentist"
        val passport = s.task(tid(6))!! // Personal, Paperwork, #admin
        assertTrue(s.parentCandidates(call.id).any { it.id == passport.id })
        assertTrue(s.setParent(call.id, passport.id))
        assertEquals(passport.id, s.task(call.id)!!.parentId)
        assertEquals(listOf("admin"), s.task(call.id)!!.tags) // takes the parent's tags
        // two levels only: no subtask under a subtask, no parent for a task that has subtasks
        val gift = s.task(tid(8))!!
        assertFalse(s.setParent(gift.id, call.id))
        assertFalse(s.setParent(passport.id, gift.id))
        assertTrue(s.parentCandidates(passport.id).isEmpty())
        assertFalse(s.subtaskCandidates(passport.id).any { it.id == passport.id })
        // and back to a task of its own
        assertTrue(s.setParent(call.id, null))
        assertNull(s.task(call.id)!!.parentId)
    }

    @Test
    fun aSubtaskTakesItsParentsProject() {
        val s = store()
        // Personal: "Call the dentist" (no project) under "Renew passport" (Paperwork)
        assertTrue(s.setParent(tid(3), tid(6)))
        assertEquals(PROJECT_PAPERWORK, s.task(tid(3))!!.projectId)
        // a parent with no project leaves the subtask's own
        val form = s.addTask(Task(tid(0), sid(1), "Fill in the form", projectId = PROJECT_PAPERWORK))
        assertTrue(s.setParent(form.id, tid(8))) // "Buy a birthday gift for Marta", no project
        assertEquals(PROJECT_PAPERWORK, s.task(form.id)!!.projectId)
        // made top-level again, it keeps it
        assertTrue(s.setParent(tid(3), null))
        assertEquals(PROJECT_PAPERWORK, s.task(tid(3))!!.projectId)
    }

    @Test
    fun subtasksFollowTheirParentToAnotherProject() {
        val s = store()
        // Algorithms midterm (4, Exams) → 11, 12, 13 (Exams); 13 is put in Thesis on its own
        s.updateTask(s.task(tid(13))!!.copy(projectId = PROJECT_THESIS))
        s.updateTask(s.task(tid(4))!!.copy(projectId = PROJECT_THESIS, title = "Study for the midterm"))
        assertEquals(listOf(PROJECT_THESIS, PROJECT_THESIS), listOf(tid(11), tid(12)).map { s.task(it)!!.projectId })
        s.updateTask(s.task(tid(13))!!.copy(projectId = null))
        s.updateTask(s.task(tid(4))!!.copy(projectId = PROJECT_EXAMS))
        assertEquals(listOf(PROJECT_EXAMS, PROJECT_EXAMS, null), listOf(tid(11), tid(12), tid(13)).map { s.task(it)!!.projectId })
        // without a project, the ones that were in it lose it too
        s.updateTask(s.task(tid(4))!!.copy(projectId = null))
        assertEquals(listOf(null, null, null), listOf(tid(11), tid(12), tid(13)).map { s.task(it)!!.projectId })
    }

    @Test
    fun subtasksFollowTheirParentToAnotherSpace() {
        val s = store()
        // Algorithms midterm (4, University, Exams) → 11, 12, 13 (Exams); 13 has a project of its own, and is for Marta
        s.updateTask(s.task(tid(13))!!.copy(projectId = PROJECT_THESIS, who = "Marta Bianchi", noteId = NOTE_THESIS))
        s.updateTask(s.task(tid(4))!!.copy(space = sid(1), projectId = PROJECT_PAPERWORK))
        val moved = listOf(tid(4), tid(11), tid(12), tid(13)).map { s.task(it)!! }
        assertEquals(List(4) { sid(1) }, moved.map { it.space })
        // a project is only of its own space: the parent's new one, or none for the one that had its own
        assertEquals(listOf(PROJECT_PAPERWORK, PROJECT_PAPERWORK, PROJECT_PAPERWORK, null), moved.map { it.projectId })
        assertEquals(List(3) { tid(4) }, moved.drop(1).map { it.parentId })
        // who it is for goes with it, and the note stays where it was
        assertEquals("Marta Bianchi", moved.last().who)
        assertTrue(s.spaces.single { it.id == sid(1) }.people.any { it.name == "Marta Bianchi" })
        assertNull(moved.last().noteId)
    }

    @Test
    fun aParentLeavesTheProjectOfTheSpaceItLeftAndSoDoItsSubtasks() {
        val s = store()
        s.updateTask(s.task(tid(4))!!.copy(space = sid(1)))
        assertEquals(List(4) { sid(1) to null }, listOf(tid(4), tid(11), tid(12), tid(13)).map { s.task(it)!!.let { t -> t.space to t.projectId } })
    }

    @Test
    fun aSubtaskMovedOnItsOwnLeavesItsParent() {
        val s = store()
        s.updateTask(s.task(tid(11))!!.copy(space = sid(1)))
        assertEquals(listOf(sid(1), null, null), s.task(tid(11))!!.let { listOf(it.space, it.parentId, it.projectId) })
        assertEquals(listOf(sid(0), sid(0)), listOf(tid(4), tid(12)).map { s.task(it)!!.space })
        assertEquals(tid(4), s.task(tid(12))!!.parentId)
    }

    @Test
    fun aSubtaskIsOfItsParentsSpace() {
        val s = store()
        val van = s.addTask(Task(tid(0), sid(0), "Rent a van", projectId = PROJECT_THESIS, who = "Anna Neri"))
        // "Buy a birthday gift for Marta" (8) is in Personal, in no project
        assertTrue(s.setParent(van.id, tid(8)))
        val under = s.task(van.id)!!
        assertEquals(listOf(sid(1), null, tid(8), "Anna Neri"), listOf(under.space, under.projectId, under.parentId, under.who))
        // under one with a project, it takes it: "Renew passport" (6, Personal, Paperwork)
        val photo = s.addTask(Task(tid(0), sid(0), "Passport photo", projectId = PROJECT_THESIS))
        assertTrue(s.setParent(photo.id, tid(6)))
        assertEquals(sid(1) to PROJECT_PAPERWORK, s.task(photo.id)!!.let { it.space to it.projectId })
        // and one written under it in another space is of its parent's
        val written = s.addTask(Task(tid(0), sid(0), "Wrapping paper", projectId = PROJECT_THESIS, parentId = tid(8)))
        assertEquals(sid(1) to null, written.space to written.projectId)
    }

    @Test
    fun completeAndDeleteTrees() {
        val s = store()
        s.completeTree(tid(2))
        assertTrue(listOf(tid(2), tid(14), tid(15), tid(16)).all { s.task(it)!!.done })

        s.deleteKeepingSubtasks(tid(4))
        assertNull(s.task(tid(4)))
        assertNull(s.task(tid(11))!!.parentId) // now top-level

        s.deleteTree(tid(2))
        assertNull(s.task(tid(2)))
        assertNull(s.task(tid(14)))
        assertNull(s.task(tid(16)))
    }

    @Test
    fun loopsInTheDataDontHang() {
        val s = store()
        s.updateTask(s.task(tid(2))!!.copy(parentId = tid(16))) // 2 → 16 → 2
        assertTrue(s.descendants(tid(2)).size <= 3)
        assertTrue(s.ancestors(tid(16)).size <= 2)
    }

    @Test
    fun focusShowsTheStepsNotTheContainer() {
        val s = store()
        val ranked = rankAll(s.tasks)
        // 2 and 4 have open subtasks: their subtasks are listed instead, close to the parent's importance
        assertFalse(ranked.any { it.task.id == tid(2) || it.task.id == tid(4) })
        val step = ranked.first { it.task.id == tid(14) }
        assertEquals("Part of “Finalize charity dinner menu”", step.reasons.first())
        assertTrue(step.score >= 55)
        // once all its subtasks are done, the parent comes back
        listOf(tid(14), tid(15), tid(16)).forEach(s::toggleTask)
        assertTrue(rankAll(s.tasks).any { it.task.id == tid(2) })
    }
}

/** Persistence in memory, to start a store from given data. */
class MemoryPersistence(
    var tasks: List<Task>? = null,
    var notes: List<Note>? = null,
    var spaces: List<Space>? = null,
    var projects: List<Project>? = null,
    var places: List<Place>? = null,
) : Persistence {
    private val settings = mutableMapOf<String, String>()
    override fun loadTasks() = tasks
    override fun loadNotes() = notes
    override fun saveTasks(tasks: List<Task>) { this.tasks = tasks }
    override fun saveNotes(notes: List<Note>) { this.notes = notes }
    override fun getSetting(key: String) = settings[key]
    override fun setSetting(key: String, value: String) { settings[key] = value }
    override fun allSettings() = settings.toMap()
    override fun clearSettings() = settings.clear()
    override fun loadSpaces() = spaces
    override fun saveSpaces(spaces: List<Space>) { this.spaces = spaces }
    override fun loadProjects() = projects
    override fun saveProjects(projects: List<Project>) { this.projects = projects }
    override fun loadPlaces() = places
    override fun savePlaces(places: List<Place>) { this.places = places }
}
