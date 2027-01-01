package me.pallino.ui.spaces

import androidx.lifecycle.ViewModelStore
import me.pallino.data.FakeProjectRepository
import me.pallino.data.FakeSpaceConflictRepository
import me.pallino.data.Project
import me.pallino.data.ProjectId
import me.pallino.data.SpaceId
import me.pallino.data.sharing.FakeSharingRepository
import me.pallino.data.sharing.SpaceMember
import me.pallino.data.sharing.SpaceRole
import me.pallino.data.sharing.SpaceSharing
import me.pallino.data.spaces.SpaceNameConflict
import me.pallino.logic.spaces.ProjectMove
import me.pallino.ui.common.Messages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SpaceConflictViewModelTest {
    private val models = ViewModelStore()
    private val uni = SpaceNameConflict(SpaceId("a"), "Uni", SpaceId("b"), "Uni 2")
    private val work = SpaceNameConflict(SpaceId("c"), "Work", SpaceId("d"), "Work 2")
    private lateinit var messages: Messages

    @Before fun setMain() { Dispatchers.setMain(StandardTestDispatcher()) }
    @After fun cleanUp() { models.clear(); Dispatchers.resetMain() }

    private fun TestScope.model(repository: FakeSpaceConflictRepository, projects: List<Project> = emptyList(), sharing: FakeSharingRepository? = null): SpaceConflictViewModel {
        messages = Messages(backgroundScope)
        val model = SpaceConflictViewModel(repository, FakeProjectRepository(projects), messages, backgroundScope, sharing)
        models.put("conflicts", model)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.uiState.collect {} }
        runCurrent()
        return model
    }

    @Test fun asksOneAtATime() = runTest {
        val repository = FakeSpaceConflictRepository(listOf(uni, work))
        val model = model(repository)
        assertEquals(uni, model.uiState.value.conflict)
        model.onAction(SpaceConflictAction.KeepBoth(uni))
        runCurrent()
        assertEquals(work, model.uiState.value.conflict)
        assertTrue(repository.merged.isEmpty())
    }

    @Test fun saysWhatAMergeWouldDoToTheProjects() = runTest {
        val kept = Project(ProjectId("kept"), SpaceId("a"), "Thesis")
        val twin = Project(ProjectId("twin"), SpaceId("b"), "THESIS")
        val alone = Project(ProjectId("alone"), SpaceId("b"), "Exams")
        val elsewhere = Project(ProjectId("other"), SpaceId("c"), "Thesis")
        val state = model(FakeSpaceConflictRepository(listOf(uni)), listOf(kept, twin, alone, elsewhere)).uiState.value
        assertEquals(listOf(ProjectMove(twin, kept), ProjectMove(alone, null)), state.moves)
    }

    @Test fun saysWhoElseWouldSeeWhatMoves() = runTest {
        val members = listOf(SpaceMember("m1", "Ada", SpaceRole.Owner), SpaceMember("m2", "Anna", SpaceRole.Member))
        val repository = FakeSpaceConflictRepository(listOf(uni, work))
        // the space kept of the first is shared; of the second, only the one that would go is
        val sharing = FakeSharingRepository().apply {
            spaces.value = listOf("a", "d").associate { SpaceId(it) to SpaceSharing(SpaceRole.Owner, "m1", "ada", members) }
        }
        val model = model(repository, sharing = sharing)
        assertEquals(listOf("Anna"), model.uiState.value.others)
        // somebody else joins while the question is there
        sharing.spaces.value = sharing.spaces.value.mapValues { (_, s) -> s.copy(members = s.members + SpaceMember("m3", "Luca", SpaceRole.Member)) }
        runCurrent()
        assertEquals(listOf("Anna", "Luca"), model.uiState.value.others)
        model.onAction(SpaceConflictAction.KeepBoth(uni))
        runCurrent()
        assertEquals(SpaceConflictUiState(work), model.uiState.value)
    }

    @Test fun aSpaceOfAnotherAccountCannotBeMerged() = runTest {
        val members = listOf(SpaceMember("m1", "Ada", SpaceRole.Owner), SpaceMember("m2", "Anna", SpaceRole.Member))
        val projects = listOf(Project(ProjectId("x"), SpaceId("b"), "Exams"))
        // whichever of the two it is
        for (theirs in listOf("a", "b")) {
            val sharing = FakeSharingRepository().apply { spaces.value = mapOf(SpaceId(theirs) to SpaceSharing(SpaceRole.Member, "m2", "ada", members)) }
            assertEquals(theirs, SpaceConflictUiState(uni, canMerge = false), model(FakeSpaceConflictRepository(listOf(uni)), projects, sharing).uiState.value)
        }
    }

    @Test fun nobodyElseInASpaceOfOnesOwn() = runTest {
        val alone = SpaceSharing(SpaceRole.Owner, "m1", "ada", listOf(SpaceMember("m1", "Ada", SpaceRole.Owner)))
        val sharing = FakeSharingRepository().apply { spaces.value = mapOf(SpaceId("a") to alone) }
        assertEquals(SpaceConflictUiState(uni), model(FakeSpaceConflictRepository(listOf(uni)), sharing = sharing).uiState.value)
    }

    @Test fun nothingToAskWithoutConflicts() = runTest {
        assertNull(model(FakeSpaceConflictRepository()).uiState.value.conflict)
    }

    @Test fun mergingSaysWhereItWent() = runTest {
        val repository = FakeSpaceConflictRepository(listOf(uni))
        val model = model(repository)
        model.onAction(SpaceConflictAction.Merge(uni))
        runCurrent()
        assertEquals(listOf(uni), repository.merged)
        assertNull(model.uiState.value.conflict)
        assertEquals("Merged into “Uni”", messages.current.value?.text)
    }

    @Test fun aMergeThatCouldNotBeDoneIsSaid() = runTest {
        val repository = FakeSpaceConflictRepository(listOf(uni)).apply { canMerge = false }
        val model = model(repository)
        model.onAction(SpaceConflictAction.Merge(uni))
        runCurrent()
        assertEquals("Those spaces couldn't be merged", messages.current.value?.text)
    }
}
