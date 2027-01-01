package me.pallino.ui.spaces

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import me.pallino.AppContainer
import me.pallino.data.SpaceId
import me.pallino.data.projects.ProjectRepository
import me.pallino.data.sharing.SharingRepository
import me.pallino.data.sharing.SpaceSharing
import me.pallino.data.spaces.SpaceConflictRepository
import me.pallino.data.spaces.SpaceNameConflict
import me.pallino.logic.spaces.ProjectMove
import me.pallino.logic.spaces.projectMoves
import me.pallino.ui.common.Messages
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The next two spaces with one name for the user to decide about, or null, and what a merge would do: to the projects, and
 * who else is in the one kept ([others], their names), who would see what moves there. Without [canMerge] one of the two is
 * another account's: there is nothing to decide, only to know that they are two.
 */
data class SpaceConflictUiState(
    val conflict: SpaceNameConflict? = null,
    val moves: List<ProjectMove> = emptyList(),
    val others: List<String> = emptyList(),
    val canMerge: Boolean = true,
)

sealed interface SpaceConflictAction {
    data class KeepBoth(val conflict: SpaceNameConflict) : SpaceConflictAction
    data class Merge(val conflict: SpaceNameConflict) : SpaceConflictAction
}

/** Asks, one at a time, what to do with the spaces the sync found with one name. */
class SpaceConflictViewModel(
    private val conflicts: SpaceConflictRepository,
    projects: ProjectRepository,
    private val messages: Messages,
    private val appScope: CoroutineScope,
    private val sharing: SharingRepository? = null,
) : ViewModel() {
    @OptIn(ExperimentalCoroutinesApi::class)
    val uiState: StateFlow<SpaceConflictUiState> = conflicts.observeConflicts().map { it.firstOrNull() }.distinctUntilChanged()
        .flatMapLatest { next ->
            if (next == null) flowOf(SpaceConflictUiState())
            else combine(projects.observeProjects(), sharingOf(next.kept), sharingOf(next.renamed)) { list, kept, renamed ->
                if (kept?.isOwner == false || renamed?.isOwner == false) SpaceConflictUiState(next, canMerge = false)
                else SpaceConflictUiState(next, projectMoves(list, next.renamed, next.kept), kept?.others.orEmpty().map { it.name })
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SpaceConflictUiState())

    private fun sharingOf(space: SpaceId): Flow<SpaceSharing?> = sharing?.observeSharing(space) ?: flowOf(null)

    fun onAction(action: SpaceConflictAction) {
        appScope.launch {
            when (action) {
                is SpaceConflictAction.KeepBoth -> conflicts.keepBoth(action.conflict)
                is SpaceConflictAction.Merge -> messages.show(
                    if (conflicts.merge(action.conflict)) "Merged into “${action.conflict.keptName}”" else "Those spaces couldn't be merged",
                )
            }
        }
    }

    companion object {
        fun factory(container: AppContainer) = viewModelFactory {
            initializer { SpaceConflictViewModel(container.spaceConflicts, container.projects, container.messages, container.appScope, container.sharing) }
        }
    }
}
