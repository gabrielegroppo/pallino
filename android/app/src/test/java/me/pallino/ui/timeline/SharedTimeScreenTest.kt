package me.pallino.ui.timeline

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import me.pallino.data.ThemeMode
import me.pallino.ui.hasClickLabel
import me.pallino.ui.pool.PoolBeside
import me.pallino.ui.theme.Appearance
import me.pallino.ui.theme.PallinoTheme
import me.pallino.ui.theme.container
import me.pallino.ui.theme.main
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The stripes over the time two tasks have in common. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SharedTimeScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val day = TimelineSamples.day

    @After fun asBefore() { Appearance.theme = ThemeMode.System }

    private fun show(state: TimelineUiState) = rule.setContent { PallinoTheme { TimelineScreen(state, {}, beside = PoolBeside(space = null, projects = null) {}) } }

    private fun row(title: String) = rule.onNode(hasClickLabel("Open task") and hasText(title))

    private fun picture(name: String? = null): Bitmap {
        rule.waitForIdle()
        lateinit var image: Bitmap
        rule.runOnUiThread {
            val view = rule.activity.window.decorView
            image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image))
        }
        val dir = System.getenv("PALLINO_SHOTS")?.let(::File)
        if (name != null && dir != null) File(dir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return image
    }

    /** The colours of the pill of [title] near its left edge, [down] dp from its top and a little under. */
    private fun colours(title: String, image: Bitmap, down: Int): Set<Int> {
        val top = row(title).fetchSemanticsNode().boundsInRoot.top
        val density = rule.activity.resources.displayMetrics.density
        // from the row's left: the times, then the pill in the middle of its track
        val x = ((12 + 56 + 6 + 4) * density).toInt()
        return (0..(12 * density).toInt()).map { image.getPixel(x, (top + down * density).toInt() + it) }.toSet()
    }

    /** Whether it has stripes there: both its colours are seen. */
    private fun striped(title: String, image: Bitmap, down: Int): Boolean {
        val seen = colours(title, image, down)
        val space = TimelineSamples.tasks.first { it.title == title }.space.let { id -> TimelineSamples.spaces.first { it.id == id } }
        return space.main.toArgb() in seen && space.container.toArgb() in seen
    }

    @Test fun onlyTheTimeInCommonIsStripedOnBoth() {
        Appearance.theme = ThemeMode.Light
        show(TimelineSamples.state(day.atTime(11, 40)))
        row("Gym").performScrollTo()
        val image = picture("shared_light")
        // 2:30 to 4:30, with half an hour from 3:00: 120 dp, from 30 to 60
        assertEquals(listOf(true, false, false), listOf(40, 65, 90).map { striped("Plan the charity dinner", image, it) })
        assertEquals(true, striped("Coffee with Luca", image, 36))
        assertEquals(false, striped("Gym", image, 40))
    }

    @Test fun oneDraggedOverAnotherIsStripedAsItGoes() {
        Appearance.theme = ThemeMode.Light
        show(TimelineSamples.state(day.atTime(11, 40)))
        row("Gym").performScrollTo()
        // by the end of its pill, over the one after
        row("Plan the charity dinner").performTouchInput { down(Offset(82.dp.toPx(), 110.dp.toPx())); moveBy(Offset(0f, -viewConfiguration.touchSlop)); moveBy(Offset(0f, -60.dp.toPx())) }
        val shorter = picture("shared_dragged")
        assertEquals(false, striped("Plan the charity dinner", shorter, 14))
        assertEquals(true, striped("Plan the charity dinner", shorter, 32))
        row("Plan the charity dinner").performTouchInput { up() }
    }

    @Test fun oneGoingOnIsStripedInWhatIsLeftOfItToo() {
        Appearance.theme = ThemeMode.Dark
        show(TimelineSamples.state(day.atTime(15, 10), events = TimelineSamples.events))
        row("Gym").performScrollTo()
        val image = picture("shared_dark")
        // at 3:10 it is filled for 40 dp; the coffee goes on to 60, and at 90 the seminar starts
        assertEquals(listOf(true, false, true), listOf(44, 70, 94).map { colours("Plan the charity dinner", image, it).size > 1 })
    }
}
