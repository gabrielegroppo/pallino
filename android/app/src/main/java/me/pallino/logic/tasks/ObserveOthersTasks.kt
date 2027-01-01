package me.pallino.logic.tasks

import me.pallino.data.SpaceId
import me.pallino.data.settings.SettingsRepository
import me.pallino.data.sharing.SharingRepository
import me.pallino.data.sharing.observeSharing
import me.pallino.data.spaces.SpaceRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * [OthersTasks] as it is now, for Focus and Timeline: the spaces another account shares with this one (where it is a
 * member, not the owner), and the user's choice for those they own. Without [sharing] every space is the user's.
 */
class ObserveOthersTasks(
    private val spaces: SpaceRepository,
    private val sharing: SharingRepository?,
    private val settings: SettingsRepository,
) {
    operator fun invoke(): Flow<OthersTasks> =
        combine(memberOf(), settings.observeSettings().map { it.othersTasks }.distinctUntilChanged(), ::OthersTasks)

    private fun memberOf(): Flow<Set<SpaceId>> =
        sharing?.observeSharing(spaces.observeSpaces().map { list -> list.map { it.id } })
            ?.map { all -> all.filterValues { !it.isOwner }.keys }?.distinctUntilChanged() ?: flowOf(emptySet())
}
