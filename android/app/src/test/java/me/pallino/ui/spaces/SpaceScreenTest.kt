package me.pallino.ui.spaces

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import me.pallino.data.*
import me.pallino.data.sharing.FakeSharingRepository
import me.pallino.data.sharing.SpaceMember
import me.pallino.data.sharing.SpaceRole
import me.pallino.data.sharing.SpaceSharing
import me.pallino.data.spaces.SpaceNameConflict
import me.pallino.logic.spaces.ProjectMove
import me.pallino.ui.common.Messages
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The page against a space that also changes elsewhere: what was typed is saved, and only that. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h900dp")
class SpaceScreenTest {
    @get:Rule val rule = createComposeRule()
    private val id = SpaceId("uni")
    private val spaces = FakeSpaceRepository(listOf(Space("Editor base", 0, "Old prompt", id = id), Space("Personal", 1, id = SpaceId("p"))))
    private var showing by mutableStateOf(true)

    private fun open(projects: List<Project> = emptyList(), tasks: List<Task> = emptyList(), sharing: FakeSharingRepository? = null) {
        val scope = CoroutineScope(Dispatchers.Main.immediate)
        val model = SpaceViewModel(id, FakeTaskRepository(tasks), FakeNoteRepository(), spaces, FakeProjectRepository(projects), FakeTrashRepository(), Messages(scope), scope, sharing)
        rule.setContent {
            val state by model.uiState.collectAsState()
            if (showing && !state.isLoading) SpaceScreen(state, model, onBack = {})
        }
        rule.waitForIdle()
    }

    private fun name() = rule.onNodeWithContentDescription("Space name")
    private fun stored() = spaces.spaces.value.single { it.id == id }
    private fun changedElsewhere(change: (Space) -> Space) {
        rule.runOnIdle { spaces.spaces.value = spaces.spaces.value.map { if (it.id == id) change(it) else it } }
        rule.waitForIdle()
    }
    private fun leave() {
        showing = false
        rule.waitForIdle()
    }

    @Test fun aNameChangedElsewhereShowsAndLeavingDoesNotSendTheOldOneBack() {
        open()
        changedElsewhere { it.copy(name = "Remote newer") }
        name().assertTextEquals("Remote newer")
        leave()
        assertEquals("Remote newer", stored().name)
    }

    @Test fun anotherSpacesColourIsDisabledAndFreeColoursCanBeChosen() {
        open()
        rule.onNodeWithContentDescription("Colour 2, Personal has it").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Colour 6").performClick()
        rule.onNodeWithContentDescription("Colour 6, selected").assertExists()
        assertEquals(5, stored().palette)
    }

    @Test fun openingAndLeavingChangesNothing() {
        open()
        leave()
        assertEquals("Editor base", stored().name)
    }

    @Test fun aTypedNameIsSavedOnLeaving() {
        open()
        name().performTextReplacement("Typed")
        leave()
        assertEquals("Typed", stored().name)
    }

    @Test fun aChangeElsewhereDoesNotReplaceWhatIsBeingTyped() {
        open()
        name().performTextReplacement("Typed")
        changedElsewhere { it.copy(name = "Remote newer") }
        name().assertTextEquals("Typed")
        leave()
        // typed after it: the latest change
        assertEquals("Typed", stored().name)
    }

    @Test fun aPromptChangedElsewhereShowsAndLeavingKeepsIt() {
        open()
        rule.onNode(hasSetTextAction() and hasText("Old prompt")).assertExists()
        changedElsewhere { it.copy(prompt = "Remote prompt") }
        rule.onNode(hasSetTextAction() and hasText("Remote prompt")).assertExists()
        leave()
        assertEquals("Remote prompt", stored().prompt)
    }

    @Test fun aPromptBeingTypedIsNotReplaced() {
        open()
        val field = rule.onNode(hasSetTextAction() and hasText("Old prompt"))
        field.performClick()
        field.performTextReplacement("Typing")
        changedElsewhere { it.copy(prompt = "Remote prompt") }
        rule.onNode(hasSetTextAction() and hasText("Typing")).assertExists()
    }

    @Test fun theDialogOffersBothChoices() {
        val conflict = SpaceNameConflict(SpaceId("a"), "Uni", SpaceId("b"), "Uni 2")
        val chosen = mutableListOf<SpaceConflictAction>()
        rule.setContent { SpaceConflictDialog(conflict, emptyList()) { chosen += it } }
        rule.onNodeWithText("Two spaces called “Uni”").assertExists()
        rule.onNodeWithText("If you merge:").assertDoesNotExist()
        rule.onNodeWithText("is shared", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Keep both").performClick()
        rule.onNodeWithText("Merge").performClick()
        assertEquals(listOf(SpaceConflictAction.KeepBoth(conflict), SpaceConflictAction.Merge(conflict)), chosen)
    }

    @Test fun theDialogNamesEachProjectWithItsSpace() {
        val conflict = SpaceNameConflict(SpaceId("a"), "Uni", SpaceId("b"), "Uni 2")
        val there = Project(ProjectId("t"), SpaceId("a"), "Thesis")
        val moves = listOf(ProjectMove(Project(ProjectId("x"), SpaceId("b"), "thesis"), there), ProjectMove(Project(ProjectId("y"), SpaceId("b"), "Exams"), null))
        rule.setContent { SpaceConflictDialog(conflict, moves) {} }
        rule.onNodeWithText("Uni 2.thesis joins Uni.Thesis").assertExists()
        rule.onNodeWithText("Uni 2.Exams moves to Uni.Exams").assertExists()
    }

    @Test fun theDialogSaysWhoWouldSeeWhatMoves() {
        val conflict = SpaceNameConflict(SpaceId("a"), "Uni", SpaceId("b"), "Uni 2")
        var others by mutableStateOf(listOf("Anna", "Luca"))
        rule.setContent { SpaceConflictDialog(conflict, emptyList(), others) {} }
        rule.onNodeWithText("“Uni” is shared: Anna and Luca would see everything you move there.").assertExists()
        others = others + "Marta"
        rule.onNodeWithText("“Uni” is shared: 3 other people would see everything you move there.").assertExists()
    }

    @Test fun theDialogOnlySaysThatTheyAreTwoWhenOneIsSomeoneElses() {
        val conflict = SpaceNameConflict(SpaceId("a"), "Uni", SpaceId("b"), "Uni 2")
        val chosen = mutableListOf<SpaceConflictAction>()
        rule.setContent { SpaceConflictDialog(conflict, emptyList(), canMerge = false) { chosen += it } }
        rule.onNodeWithText("They stay two: you can merge only spaces that are yours.", substring = true).assertExists()
        rule.onNodeWithText("Merge").assertDoesNotExist()
        rule.onNodeWithText("Keep both").assertDoesNotExist()
        rule.onNodeWithText("OK").performClick()
        assertEquals(listOf<SpaceConflictAction>(SpaceConflictAction.KeepBoth(conflict)), chosen)
    }

    private val ada = SpaceMember("m1", "Ada", SpaceRole.Owner)
    private val anna = SpaceMember("m2", "Anna", SpaceRole.Member)
    private val mine = SpaceSharing(SpaceRole.Owner, "m1", "ada", listOf(ada, anna))
    private val theirs = SpaceSharing(SpaceRole.Member, "m2", "ada", listOf(ada, anna))

    @Test fun deletingASpaceOffersOnlyTheUsersOwnAndSaysWhoWouldSee() {
        spaces.spaces.value = spaces.spaces.value + Space("Casa", 2, id = SpaceId("c"))
        val sharing = FakeSharingRepository().apply { spaces.value = mapOf(id to mine, SpaceId("p") to mine, SpaceId("c") to theirs) }
        open(tasks = listOf(Task(TaskId("1"), id, "Keep me here")), sharing = sharing)
        rule.onNodeWithText("Delete space").performScrollTo().performClick()
        rule.onNodeWithText("This deletes the space for everyone you share it with.").assertExists()
        rule.onNodeWithText("“Personal” is shared: Anna would see everything you move there.").assertExists()
        rule.onNodeWithText("Casa").assertDoesNotExist()
        rule.onNodeWithText("Move and delete").assertExists()
    }

    @Test fun withNoOtherSpaceOfTheUsersWhatIsInItCanOnlyBeDeleted() {
        val sharing = FakeSharingRepository().apply { spaces.value = mapOf(SpaceId("p") to theirs) }
        open(tasks = listOf(Task(TaskId("1"), id, "Keep me here")), sharing = sharing)
        rule.onNodeWithText("Delete space").performScrollTo().performClick()
        rule.onNodeWithText("You have no other space of your own to move them to", substring = true).assertExists()
        rule.onNodeWithText("for everyone you share it with", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Move and delete").assertDoesNotExist()
        rule.onNodeWithText("Delete everything").performClick()
        rule.waitForIdle()
        assertEquals(listOf(SpaceId("p")), spaces.spaces.value.map { it.id })
    }

    @Test fun deletingASpaceSaysWhatHappensToItsProjectsForTheChosenSpace() {
        val other = Space("Work", 2, id = SpaceId("w"))
        spaces.spaces.value = spaces.spaces.value + other
        open(
            listOf(Project(ProjectId("a"), id, "Common"), Project(ProjectId("b"), id, "Alone"), Project(ProjectId("c"), SpaceId("w"), "Common")),
            listOf(Task(TaskId("1"), id, "Keep me here")),
        )
        rule.onNodeWithText("Delete space").performScrollTo().performClick()
        rule.onNodeWithText("It has 1 open task, 0 notes and 2 projects. Move them to:").assertExists()
        rule.onNodeWithText("Editor base.Common moves to Personal.Common").assertExists()
        rule.onNodeWithText("Editor base.Alone moves to Personal.Alone").assertExists()
        rule.onNodeWithText("Work").performClick()
        rule.onNodeWithText("Editor base.Common joins Work.Common").assertExists()
        rule.onNodeWithText("Editor base.Alone moves to Work.Alone").assertExists()
    }

    @Test fun deletingASpaceWithOnlyProjectsNamesThem() {
        open(listOf(Project(ProjectId("a"), id, "Common")))
        rule.onNodeWithText("Delete space").performScrollTo().performClick()
        rule.onNodeWithText("The space and its projects are removed: Editor base.Common.").assertExists()
    }
}
