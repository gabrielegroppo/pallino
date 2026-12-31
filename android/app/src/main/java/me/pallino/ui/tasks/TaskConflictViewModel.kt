package me.pallino.ui.tasks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import me.pallino.AppContainer
import me.pallino.data.TaskId
import me.pallino.data.tasks.ConflictKind
import me.pallino.data.tasks.TaskConflict
import me.pallino.data.tasks.TaskConflictRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The conflicts to settle, and the one to ask about now ([current]): the first not put off. [wanted]: the user asked for
 * it, so it is shown at once, whatever is being written.
 */
data class TaskConflictUiState(val all: List<TaskConflict> = emptyList(), val current: TaskConflict? = null, val wanted: Boolean = false) {
    /** The first of those of [task]. */
    fun of(task: TaskId): TaskConflict? = all.firstOrNull { it.task == task }
}

sealed interface TaskConflictAction {
    /** What was done here stays ([mine]), or what the other did. */
    data class Settled(val conflict: TaskConflict, val mine: Boolean) : TaskConflictAction

    /** Not now: none of those there are is asked again until [Asked], or until the app starts again. */
    data object PutOff : TaskConflictAction

    /** Asks again: those of [task], or all. */
    data class Asked(val task: TaskId? = null) : TaskConflictAction
}

/** Asks, one at a time, what stays of the tasks two people changed; one put off waits in its task's page and in Profile. */
class TaskConflictViewModel(private val conflicts: TaskConflictRepository, private val appScope: CoroutineScope) : ViewModel() {
    private data class Asking(val later: Set<Pair<TaskId, ConflictKind>> = emptySet(), val wanted: Boolean = false)

    private val asking = MutableStateFlow(Asking())

    val uiState: StateFlow<TaskConflictUiState> = combine(conflicts.observeConflicts(), asking) { all, asked ->
        TaskConflictUiState(all, all.firstOrNull { keyOf(it) !in asked.later }, asked.wanted)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TaskConflictUiState())

    private fun keyOf(c: TaskConflict) = c.task to c.kind

    fun onAction(action: TaskConflictAction) {
        val all = uiState.value.all
        when (action) {
            is TaskConflictAction.Settled -> appScope.launch { conflicts.settle(action.conflict, action.mine) }
            TaskConflictAction.PutOff -> asking.update { Asking(it.later + all.map(::keyOf)) }
            is TaskConflictAction.Asked -> asking.update { a -> Asking(a.later.filterNot { action.task == null || it.first == action.task }.toSet(), wanted = true) }
        }
    }

    companion object {
        fun factory(container: AppContainer) = viewModelFactory {
            initializer { TaskConflictViewModel(container.taskConflicts, container.appScope) }
        }
    }
}
