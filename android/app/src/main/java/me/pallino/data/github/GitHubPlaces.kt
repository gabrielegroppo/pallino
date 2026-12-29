package me.pallino.data.github

import me.pallino.data.ProjectId
import me.pallino.data.SpaceId
import kotlinx.coroutines.flow.Flow

/** The spaces and projects here and their ids on the account, as the last sync left them (data/github/local keeps it). */
internal interface GitHubPlaces {
    /** Again after every change. */
    fun observe(): Flow<OnAccount>

    /** [spaces] and [projects] on the account, each with its id there; [alone] are the spaces with nobody else in them. */
    data class OnAccount(val spaces: Map<SpaceId, String> = emptyMap(), val alone: Set<SpaceId> = emptySet(), val projects: Map<ProjectId, String> = emptyMap())
}
