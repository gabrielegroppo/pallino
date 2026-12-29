package me.pallino.data.github.local

import me.pallino.data.ProjectId
import me.pallino.data.SpaceId
import me.pallino.data.github.GitHubPlaces
import me.pallino.data.local.RoomStore
import me.pallino.data.local.SpaceMembersCodec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** [GitHubPlaces] on space_sync and project_sync, where the sync keeps the ids on the account and who is in each space. */
internal class RoomGitHubPlaces(private val data: RoomStore) : GitHubPlaces {
    override fun observe(): Flow<GitHubPlaces.OnAccount> =
        combine(data.observeSyncRows { it.observeAllSpaceSync() }, data.observeSyncRows { it.observeAllProjectSync() }) { spaces, projects ->
            val here = spaces.filter { it.remoteId != null && it.deletedAt == null }
            GitHubPlaces.OnAccount(
                spaces = here.associate { SpaceId(it.spaceId) to it.remoteId!! },
                alone = here.filter { s -> s.role != "member" && SpaceMembersCodec.read(s.members).count { it.role != SpaceMembersCodec.LEFT } <= 1 }
                    .map { SpaceId(it.spaceId) }.toSet(),
                projects = projects.filter { it.remoteId != null && it.deletedAt == null }.associate { ProjectId(it.projectId) to it.remoteId!! },
            )
        }.distinctUntilChanged()
}
