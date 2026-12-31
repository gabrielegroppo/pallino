package me.pallino.ui

import me.pallino.data.settings.AppTheme

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import me.pallino.AppContainer
import me.pallino.data.Note
import me.pallino.data.NoteId
import me.pallino.data.Task
import me.pallino.data.TaskId
import me.pallino.data.ThemeMode
import me.pallino.data.notes.NoteRepository
import me.pallino.data.settings.NoteFont
import me.pallino.data.settings.SettingsRepository
import me.pallino.data.settings.TaskListLook
import me.pallino.data.spaces.SyncSpacesResult
import me.pallino.data.tasks.TaskRepository
import me.pallino.data.time.TodayRepository
import me.pallino.logic.alarms
import me.pallino.logic.sync.KeepInSync
import me.pallino.ui.common.Messages
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.Clock
import java.time.LocalDateTime

data class AppUiState(
    val isLoading: Boolean = true,
    /** Someone has said who they are; until then the welcome screen. */
    val hasUser: Boolean = false,
    val theme: ThemeMode = ThemeMode.System,
    val appTheme: AppTheme = AppTheme.Default,
    val noteFont: NoteFont = NoteFont.Default,
    val taskListLook: TaskListLook = TaskListLook.Default,
    /** A reminder or a summary is still to come: the app needs notifications. */
    val needsNotifications: Boolean = false,
)

/** The root of the app: who the user is, the theme, opening the app, and what goes from one screen to another. */
class AppViewModel(
    private val tasks: TaskRepository,
    private val notes: NoteRepository,
    private val settings: SettingsRepository,
    today: TodayRepository,
    private val messages: Messages,
    private val clock: Clock = Clock.systemDefaultZone(),
    /** The spaces kept in step with Pallino Cloud; null without it. */
    private val keepInSync: KeepInSync? = null,
) : ViewModel() {
    val navigation = AppNavigation()

    val uiState: StateFlow<AppUiState> =
        combine(tasks.observeTasks(), settings.observeSettings(), today.observeToday()) { t, s, day ->
            val now = LocalDateTime.now(clock)
            AppUiState(
                isLoading = false, hasUser = s.hasUser, theme = s.theme, appTheme = s.appTheme, noteFont = s.noteFont, taskListLook = s.taskListLook,
                needsNotifications = s.hasUser && alarms(t, day, s.reminderLead, s.summaryAt, s.eveningAt).any { it.at.isAfter(now) },
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppUiState())

    /** Every task by id: what the tasks written in notes show. */
    val tasksById: StateFlow<Map<String, Task>> = tasks.observeTasks()
        .map { all -> all.associateBy { it.id.value } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Ticks or unticks a task from its block in a note (a habit moves to its next date). */
    fun toggleTask(id: TaskId) {
        viewModelScope.launch { tasks.toggle(id) }
    }

    /** A reminder was tapped: its task's space is opened; false when the task is gone. */
    suspend fun openTask(id: TaskId): Boolean {
        if (tasks.getTask(id) == null) return false
        settings.openSpaceOf(id)
        return true
    }

    /**
     * Another app asks for task [id], null for something that is no id. It may have made it a moment ago: one that isn't here is
     * looked for on Pallino Cloud first. Null when it is here to open; else why it can't be, for the user. The space tasks
     * usually go to stays the same: only a notification, which is the user's own, moves it ([openTask]).
     */
    suspend fun findTask(id: TaskId?): String? {
        if (id != null && tasks.getTask(id) != null) return null
        val synced = when {
            id == null -> SyncSpacesResult.Synced
            keepInSync == null -> SyncSpacesResult.NotSignedIn
            else -> coroutineScope {
                // seconds, if the network is slow, on a page that isn't the one asked for
                launch { delay(LATE_MS); messages.show("Looking for that task on Pallino Cloud…") }
                // as soon as it is here: what else the account has to bring can come after it
                val here = async { tasks.observeTasks().first { all -> all.any { it.id == id } }; SyncSpacesResult.Synced }
                val synced = async { keepInSync.onceWithin(FIND_MS) }
                select<SyncSpacesResult?> {
                    here.onAwait { it }
                    synced.onAwait { it }
                }.also { coroutineContext.cancelChildren() }
            }
        }
        if (id != null && tasks.getTask(id) != null) return null
        return when (synced) {
            SyncSpacesResult.Synced -> "That task was deleted, or isn’t in your spaces"
            SyncSpacesResult.NotSignedIn -> "That task isn’t here. Sign in to Pallino Cloud to find it"
            is SyncSpacesResult.Failed -> "That task isn’t here, and Pallino couldn’t sync"
            null -> "That task isn’t here yet: Pallino is still syncing"
        }
    }

    /** Note [id] as it is now, or null. */
    suspend fun note(id: NoteId): Note? = notes.getNote(id)

    companion object {
        /** How long a task another app asks for is looked for, in milliseconds. */
        private const val FIND_MS = 8_000L

        /** After how long it says so, in milliseconds. */
        private const val LATE_MS = 700L

        fun factory(container: AppContainer) = viewModelFactory {
            initializer {
                AppViewModel(container.tasks, container.notes, container.settings, container.today, container.messages, keepInSync = container.keepInSync)
            }
        }
    }
}
