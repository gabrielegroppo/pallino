package me.pallino.ui.news

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import me.pallino.data.news.FakeNewsRepository
import me.pallino.data.news.News
import me.pallino.data.news.Release
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

/** When What's new opens by itself, and what counts as read. */
@OptIn(ExperimentalCoroutinesApi::class)
class NewsViewModelTest {
    @Before fun setMain() { Dispatchers.setMain(UnconfinedTestDispatcher()) }
    @After fun resetMain() { Dispatchers.resetMain() }

    private val old = Release("1.0.0", LocalDate.of(2026, 1, 1), listOf(News("Notes", listOf("One"))))
    private val new = Release("1.1.0", LocalDate.of(2026, 2, 1), listOf(News("Timeline", listOf("Two"))))

    /** The app started again, on what [phone] keeps. */
    private fun started(phone: FakeNewsRepository) = NewsViewModel(phone).apply { onAction(NewsAction.Started) }

    @Test fun anUpdateOpensItOnceAndClosingItIsReadingIt() {
        val phone = FakeNewsRepository(listOf(new, old), seen = old.mark)
        val model = started(phone)
        assertEquals(NewsUiState(isOpen = true, listOf(new, old)), model.uiState.value)
        // put away without closing it: it is there at the next start
        assertEquals(old.mark, phone.seen)
        assertTrue(started(phone).uiState.value.isOpen)
        model.onAction(NewsAction.Closed)
        assertFalse(model.uiState.value.isOpen)
        assertEquals(new.mark, phone.seen)
        assertFalse(started(phone).uiState.value.isOpen)
    }

    @Test fun theFirstUpdateThatHasItOpensItToo() {
        assertTrue(started(FakeNewsRepository(listOf(new, old), updated = true)).uiState.value.isOpen)
    }

    @Test fun nothingIsNewToWhoJustInstalledOrRestoredTheApp() {
        val phone = FakeNewsRepository(listOf(new, old))
        assertFalse(started(phone).uiState.value.isOpen)
        assertEquals(new.mark, phone.seen)
        // someone starts over after an update, from the welcome
        val again = FakeNewsRepository(listOf(new, old), updated = true)
        val model = NewsViewModel(again)
        model.onAction(NewsAction.Welcomed)
        model.onAction(NewsAction.Started)
        assertFalse(model.uiState.value.isOpen)
    }

    @Test fun anUpdateWithNothingToSayDoesNotOpenIt() {
        assertFalse(started(FakeNewsRepository(listOf(old), seen = old.mark, updated = true)).uiState.value.isOpen)
        assertFalse(started(FakeNewsRepository(emptyList(), updated = true)).uiState.value.isOpen)
    }

    @Test fun itOpensAgainWhenAskedForButNotByItselfTwice() {
        val phone = FakeNewsRepository(listOf(new, old), seen = old.mark)
        val model = started(phone)
        model.onAction(NewsAction.Closed)
        model.onAction(NewsAction.Started)
        assertFalse(model.uiState.value.isOpen)
        model.onAction(NewsAction.Opened)
        assertTrue(model.uiState.value.isOpen)
    }

    @Test fun withoutNewsThereIsNoPage() {
        val model = NewsViewModel(null)
        listOf(NewsAction.Started, NewsAction.Opened, NewsAction.Closed).forEach(model::onAction)
        assertEquals(NewsUiState(), model.uiState.value)
    }
}
