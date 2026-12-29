package me.pallino.ui.news

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import me.pallino.data.ThemeMode
import me.pallino.data.news.News
import me.pallino.data.news.Release
import me.pallino.data.news.local.ReleasesReader
import me.pallino.data.settings.AppTheme
import me.pallino.ui.theme.Appearance
import me.pallino.ui.theme.PallinoTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

/** What's new, as it opens after an update. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WhatsNewScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @After fun asBefore() {
        Appearance.theme = ThemeMode.System
        Appearance.appTheme = AppTheme.Pallino
    }

    private val new = Release("1.1.0", LocalDate.of(2026, 2, 1), listOf(News("Timeline", listOf("Drag a task")), News("Something else", listOf("With no icon of its own"))))
    private val old = Release("1.0.0", LocalDate.of(2026, 1, 3), listOf(News("Notes", listOf("The first ones"))))
    private var closed = 0

    private fun show(releases: List<Release>, fontScale: Float = 1f) = rule.setContent {
        PallinoTheme {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) { WhatsNewPage(releases, "9.9.9") { closed++ } }
        }
    }

    /** With PALLINO_SHOTS=<folder> in the environment, the page as it is: a PNG in that folder, to look at. */
    private fun shot(name: String) {
        val dir = System.getenv("PALLINO_SHOTS")?.let(::File) ?: return
        rule.waitForIdle()
        rule.runOnUiThread {
            val view = rule.activity.window.decorView
            val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image))
            File(dir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun itSaysTheVersionAndWhatIsNewByPartOfTheApp() {
        show(listOf(new, old))
        rule.onNode(hasText("What's new") and isHeading()).assertIsDisplayed()
        rule.onNodeWithText("Pallino 1.1.0").assertIsDisplayed()
        rule.onNode(hasText("Timeline") and isHeading()).assertIsDisplayed()
        rule.onNodeWithText("Drag a task").assertIsDisplayed()
        rule.onNodeWithText("With no icon of its own").assertIsDisplayed()
        rule.onNodeWithText("Got it").performClick()
        rule.runOnIdle { assertTrue(closed == 1) }
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.runOnIdle { assertTrue(closed == 2) }
    }

    @Test fun theVersionsBeforeOpenWithATap() {
        show(listOf(new, old))
        rule.onAllNodesWithText("The first ones").assertCountEquals(0)
        val row = hasText("1.0.0") and hasText("3 Jan 2026")
        rule.onNode(row and SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed")).performScrollTo().performClick()
        rule.onNodeWithText("The first ones").performScrollTo().assertIsDisplayed()
        rule.onNode(row and SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded")).performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("The first ones").fetchSemanticsNodes().isEmpty() }
    }

    @Test fun whatIsNotOutYetHasTheVersionOfTheAppAndNothingBeforeIt() {
        show(listOf(new.copy(version = null, day = null)))
        rule.onNodeWithText("Pallino 9.9.9").assertIsDisplayed()
        rule.onAllNodesWithText("Before").assertCountEquals(0)
    }

    private fun own() = ReleasesReader.read(File("src/main/assets/whats-new.md").readText())

    @Test fun theAppsOwnInTheLight() {
        Appearance.theme = ThemeMode.Light
        show(own())
        shot("news_light")
        rule.onNodeWithText("0.34.0").performScrollTo().performClick()
        rule.onNodeWithText("0.33.0").performScrollTo()
        shot("news_before")
    }

    @Test fun theAppsOwnInTheDark() {
        Appearance.theme = ThemeMode.Dark
        show(own())
        shot("news_dark")
    }

    @Test fun theAppsOwnInTypewriter() {
        Appearance.theme = ThemeMode.Light
        Appearance.appTheme = AppTheme.Typewriter
        show(own())
        shot("news_typewriter")
    }

    @Test fun withLargeLettersNothingIsCut() {
        Appearance.theme = ThemeMode.Light
        show(own(), fontScale = 1.8f)
        shot("news_large")
        own().first().news.forEach { news -> news.lines.forEach { rule.onNodeWithText(it).performScrollTo().assertIsDisplayed() } }
    }
}
