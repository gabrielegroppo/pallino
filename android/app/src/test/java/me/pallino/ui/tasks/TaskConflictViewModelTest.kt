package me.pallino.ui.tasks

import androidx.lifecycle.ViewModelStore
import me.pallino.data.FakeTaskConflictRepository
import me.pallino.data.SpaceId
import me.pallino.data.TaskId
import me.pallino.data.tasks.ConflictKind
import me.pallino.data.tasks.TaskConflict
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TaskConflictViewModelTest {
    private val models = ViewModelStore()
    private val report = TaskConflict(TaskId("report"), ConflictKind.Deadline, "Report", SpaceId("s"), "Anna")
    private val renamed = report.copy(kind = ConflictKind.Title)
    private val bread = TaskConflict(TaskId("bread"), ConflictKind.Deleted, "Bread", SpaceId("s"), "Anna")

    @Before fun setMain() { Dispatchers.setMain(StandardTestDispatcher()) }
    @After fun cleanUp() { models.clear(); Dispatchers.resetMain() }

    private fun TestScope.model(repository: FakeTaskConflictRepository): TaskConflictViewModel {
        val model = TaskConflictViewModel(repository, backgroundScope)
        models.put("conflicts", model)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.uiState.collect {} }
        runCurrent()
        return model
    }
    private fun TestScope.on(model: TaskConflictViewModel, action: TaskConflictAction): TaskConflictUiState {
        model.onAction(action)
        runCurrent()
        return model.uiState.value
    }

    @Test fun asksOneAtATime() = runTest {
        val repository = FakeTaskConflictRepository(listOf(report, bread))
        val model = model(repository)
        assertEquals(report, model.uiState.value.current)
        assertEquals(bread, on(model, TaskConflictAction.Settled(report, mine = true)).current)
        assertNull(on(model, TaskConflictAction.Settled(bread, mine = false)).current)
        assertEquals(listOf(report to true, bread to false), repository.settled)
    }

    @Test fun putOffNoneIsAskedUntilANewOneOrUntilTheUserAsks() = runTest {
        val repository = FakeTaskConflictRepository(listOf(report, renamed))
        val model = model(repository)
        val later = on(model, TaskConflictAction.PutOff)
        assertNull(later.current)
        // they wait in the task's page and in Profile
        assertEquals(report, later.of(TaskId("report")))
        assertNull(later.of(TaskId("bread")))
        repository.conflicts.value += bread
        runCurrent()
        assertEquals(bread to false, model.uiState.value.let { it.current to it.wanted })
        on(model, TaskConflictAction.PutOff)
        val asked = on(model, TaskConflictAction.Asked(TaskId("bread")))
        assertEquals(bread to true, asked.current to asked.wanted)
        assertEquals(report, on(model, TaskConflictAction.Asked()).current)
        assertFalse(on(model, TaskConflictAction.PutOff).wanted)
    }

    @Test fun nothingToAskWithoutConflicts() = runTest {
        assertEquals(TaskConflictUiState(), model(FakeTaskConflictRepository()).uiState.value)
    }
}
