package me.pallino.data.github

import androidx.test.core.app.ApplicationProvider
import me.pallino.data.SpaceId
import me.pallino.data.github.local.RoomGitHubPlaces
import me.pallino.data.local.PallinoDatabase
import me.pallino.data.local.ProjectSyncEntity
import me.pallino.data.local.RoomStore
import me.pallino.data.local.SpaceMembersCodec
import me.pallino.data.local.SpaceSyncEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Which spaces here issues can go to, from what the sync left in the database. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoomGitHubPlacesTest {
    private val db = PallinoDatabase.inMemory(ApplicationProvider.getApplicationContext())
    private val data = RoomStore(db, io = Dispatchers.Unconfined).also { it.prepare() }
    private val at = "2026-12-29T10:00:00Z"
    @After fun close() = db.close()

    private fun members(vararg roles: String) = SpaceMembersCodec.write(roles.mapIndexed { i, role -> SpaceMembersCodec.Row("m$i", "Name $i", role) })

    @Test fun onlySpacesOnTheAccountWithNobodyElseInThem() = runBlocking {
        data.editWithSync { _, dao ->
            dao.clearSpaceSync()
            dao.upsertSpaceSync(listOf(
                SpaceSyncEntity("mine", "r-mine", at, null, false, members = members("owner")),
                SpaceSyncEntity("mine-again", "r-again", at, null, false, members = members("owner", SpaceMembersCodec.LEFT)),
                SpaceSyncEntity("shared", "r-shared", at, null, false, members = members("owner", "member")),
                SpaceSyncEntity("joined", "r-joined", at, null, false, role = "member", members = members("member")),
                SpaceSyncEntity("not-sent", null, at, null, true),
                SpaceSyncEntity("deleted", "r-deleted", at, at, true),
            ))
        }
        val here = RoomGitHubPlaces(data).observe().first()
        assertEquals(setOf(SpaceId("mine"), SpaceId("mine-again")), here.alone)
        assertEquals(setOf("r-mine", "r-again", "r-shared", "r-joined"), here.spaces.values.toSet())
    }

    @Test fun projectsHaveTheirIdOnTheAccountUntilDeleted() = runBlocking {
        val project = data.edit { addProject(spaces.first().id, "App").id }
        val gone = data.edit { addProject(spaces.first().id, "Old").id }
        data.editWithSync { _, dao ->
            dao.upsertProjectSync(listOf(ProjectSyncEntity(project.value, "r-app", at, null), ProjectSyncEntity(gone.value, "r-old", at, at)))
        }
        assertEquals(mapOf(project to "r-app"), RoomGitHubPlaces(data).observe().first().projects)
    }
}
