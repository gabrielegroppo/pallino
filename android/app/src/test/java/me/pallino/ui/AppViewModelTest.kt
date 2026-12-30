package me.pallino.ui

import androidx.lifecycle.ViewModelStore
import me.pallino.data.*
import me.pallino.data.settings.AppSettings
import me.pallino.data.account.CloudError
import me.pallino.data.spaces.SyncSpacesResult
import me.pallino.logic.sync.KeepInSync
import me.pallino.ui.common.Messages
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.LocalDateTime
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModelTest {
    private val models = ViewModelStore()
    @Before fun setMain() { Dispatchers.setMain(StandardTestDispatcher()) }
    @After fun cleanUp() { models.clear(); Dispatchers.resetMain() }

    private val noon = LocalDateTime.of(2026, 11, 1, 12, 0)
    private val clock = Clock.fixed(noon.atZone(ZoneId.systemDefault()).toInstant(), ZoneId.systemDefault())

    @Test fun knowsTheUserTheThemeAndWhetherRemindersAreComing() = runTest {
        val tasks = FakeTaskRepository(listOf(Task(tid(1), UNIVERSITY, "Call Luca", reminders = listOf(Reminder.At(noon.plusHours(1))))))
        val settings = FakeSettingsRepository().apply { settings.value = AppSettings(firstName = "Ada", theme = ThemeMode.Dark) }
        val model = AppViewModel(tasks, FakeNoteRepository(), settings, FakeTodayRepository(noon.toLocalDate()), Messages(backgroundScope), clock)
            .also { models.put("app", it) }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.uiState.collect {} }
        runCurrent()
        val state = model.uiState.value
        assertTrue(state.hasUser)
        assertEquals(ThemeMode.Dark, state.theme)
        assertTrue(state.needsNotifications)
        tasks.tasks.value = tasks.tasks.value.map { it.copy(done = true) }
        runCurrent()
        assertFalse(model.uiState.value.needsNotifications)
    }

    @Test fun opensATaskOnlyWhileItIsThere() = runTest {
        val model = AppViewModel(
            FakeTaskRepository(listOf(Task(tid(1), UNIVERSITY, "Read thesis"))), FakeNoteRepository(), FakeSettingsRepository(), FakeTodayRepository(),
            Messages(backgroundScope), clock,
        ).also { models.put("app", it) }
        assertTrue(model.openTask(tid(1)))
        assertFalse(model.openTask(tid(2)))
    }

    // ---------- a task another app asks for ----------

    private val there = Task(tid(1), UNIVERSITY, "Read thesis")
    /** What was said while it was looked for. */
    private var looking: String? = null

    private suspend fun TestScope.find(id: TaskId?, tasks: FakeTaskRepository, sync: FakeContentSyncRepository?): String? {
        val said = Messages(backgroundScope)
        val model = AppViewModel(
            tasks, FakeNoteRepository(), FakeSettingsRepository(), FakeTodayRepository(), said, clock,
            sync?.let { KeepInSync(FakeAccountRepository(), it, backgroundScope) },
        ).also { models.put("app", it) }
        return model.findTask(id).also { looking = said.current.value?.text }
    }

    @Test fun aTaskThatIsHereOpensWithoutASync() = runTest {
        val sync = FakeContentSyncRepository()
        assertNull(find(tid(1), FakeTaskRepository(listOf(there)), sync))
        assertEquals(0, sync.syncs)
        assertNull(looking)
    }

    @Test fun aTaskJustMadeElsewhereIsLookedForInTheAccount() = runTest {
        val tasks = FakeTaskRepository()
        val sync = FakeContentSyncRepository { delay(3_000); tasks.tasks.value = listOf(there) }
        assertNull(find(tid(1), tasks, sync))
        assertEquals(1, sync.syncs)
        // three seconds are long, on another page
        assertEquals("Looking for that task on Pallino Cloud…", looking)
    }

    @Test fun whyATaskCantBeOpenedIsSaid() = runTest {
        val none = FakeTaskRepository()
        assertEquals("That task was deleted, or isn’t in your spaces", find(tid(1), none, FakeContentSyncRepository()))
        listOf(FakeContentSyncRepository(SyncSpacesResult.NotSignedIn), null).forEach {
            assertEquals("That task isn’t here. Sign in to Pallino Cloud to find it", find(tid(1), none, it))
        }
        assertEquals("That task isn’t here, and Pallino couldn’t sync", find(tid(1), none, FakeContentSyncRepository(SyncSpacesResult.Failed(CloudError.Unreachable))))
        // said at once: no need to say that it is looked for
        assertNull(looking)
    }

    /** A phone that was away for a month has a lot to bring, and the task is among the first things. */
    @Test fun theTaskOpensAsSoonAsItIsHere() = runTest {
        val tasks = FakeTaskRepository()
        var ended = false
        val sync = FakeContentSyncRepository { delay(1_000); tasks.tasks.value = listOf(there); delay(60_000); ended = true }
        assertNull(find(tid(1), tasks, sync))
        assertEquals(1_000, testScheduler.currentTime)
        // and the rest still comes
        advanceTimeBy(60_001); runCurrent()
        assertTrue(ended)
    }

    @Test fun aSlowAccountIsntWaitedForForever() = runTest {
        val tasks = FakeTaskRepository()
        val sync = FakeContentSyncRepository { delay(60_000); tasks.tasks.value = listOf(there) }
        assertEquals("That task isn’t here yet: Pallino is still syncing", find(tid(1), tasks, sync))
        assertEquals(8_000, testScheduler.currentTime)
        // it goes on, and brings the task
        advanceTimeBy(60_000); runCurrent()
        assertEquals(listOf(there), tasks.tasks.value)
    }

    @Test fun whatIsNoTasksIdIsNotLookedFor() = runTest {
        val sync = FakeContentSyncRepository()
        assertEquals("That task was deleted, or isn’t in your spaces", find(null, FakeTaskRepository(listOf(there)), sync))
        assertEquals(0, sync.syncs)
    }

    /** New tasks go to the space they went to: another app opening one, in a space shared with others say, doesn't change it. */
    @Test fun openingATaskForAnotherAppMovesNothing() = runTest {
        val settings = FakeSettingsRepository()
        val before = settings.settings.value
        val capture = settings.capturePreferences.value
        val model = AppViewModel(FakeTaskRepository(listOf(there)), FakeNoteRepository(), settings, FakeTodayRepository(), Messages(backgroundScope), clock)
            .also { models.put("app", it) }
        assertNull(model.findTask(tid(1)))
        assertEquals(before, settings.settings.value)
        assertEquals(capture, settings.capturePreferences.value)
    }
}
