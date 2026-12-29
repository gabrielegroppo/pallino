package me.pallino.ui.timeline

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import me.pallino.data.Space
import me.pallino.data.TaskId
import me.pallino.data.tid
import org.junit.Assert.assertTrue
import java.time.Duration
import java.time.LocalTime
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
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

/** Two tasks at once: the pill of the first goes on behind the other, and the time they have in common is striped. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SharedTimeScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val day = TimelineSamples.day

    @After fun asBefore() { Appearance.theme = ThemeMode.System }

    private val asked = mutableListOf<TimelineAction>()
    private var state by mutableStateOf(TimelineSamples.state(day.atTime(8, 0), tasks = TimelineSamples.atOnce))

    private fun show(theme: ThemeMode = ThemeMode.Light) {
        Appearance.theme = theme
        rule.setContent { PallinoTheme { TimelineScreen(state, asked::add, beside = PoolBeside(space = null, projects = null) {}) } }
    }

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

    private val Int.px get() = this * rule.activity.resources.displayMetrics.density

    private fun top(title: String) = row(title).fetchSemanticsNode().positionInRoot.y

    /** The colours of the line for 12 dp from [y] on, near the left edge of the pills. */
    private fun Bitmap.colours(y: Float): Set<Int> = (0..12.px.toInt()).map { getPixel((12 + 56 + 6 + 4).px.toInt(), y.toInt() + it) }.toSet()

    private fun Bitmap.isAll(space: Space, y: Float) = assertEquals(setOf(space.main.toArgb()), colours(y))

    /** Stripes of the two: the full colour of the one in front, the pale one of the other. */
    private fun Bitmap.isStriped(front: Space, behind: Space, y: Float) = colours(y).let { assertTrue("$it", front.main.toArgb() in it && behind.container.toArgb() in it) }

    @Test fun oneGoesOnBehindAnotherAndComesOutUnderIt() {
        show()
        val image = picture("in_light")
        val (university, personal) = TimelineSamples.spaces
        image.isAll(university, top("Write chapter 3") + 30.px)
        // all of the call is inside the chapter
        image.isStriped(personal, university, top("Call the bank") + 20.px)
        // and under it the chapter goes on, to where it says it ends
        image.isAll(university, top("Call the bank") + 60.px)
        rule.onAllNodesWithText("11:30").assertCountEquals(1)
        image.isAll(university, rule.onNodeWithText("11:30").fetchSemanticsNode().positionInRoot.y - 14.px)
    }

    @Test fun oneThatEndsInsideAnotherIsStripedOnlyTillThere() {
        show()
        row("Office hours").performScrollTo()
        val image = picture("in_light2")
        val personal = TimelineSamples.personal
        // 1:30 to 2:30, and lunch ends at 2:00
        image.isStriped(personal, personal, top("Pick up the parcel") + 12.px)
        image.isAll(personal, top("Pick up the parcel") + 38.px)
    }

    @Test fun withAnEventInTheDark() {
        state = TimelineSamples.state(day.atTime(15, 10), events = TimelineSamples.events)
        show(ThemeMode.Dark)
        row("Gym").performScrollTo()
        val image = picture("in_dark")
        // going on, it is full till now and pale after, all the way to the seminar it ends in
        image.isAll(TimelineSamples.rotaract, top("Plan the charity dinner") + 60.px)
        assertEquals(setOf(TimelineSamples.rotaract.container.toArgb()), image.colours(top("Coffee with Luca") + 60.px))
    }

    /** The finger on the pills at [y], down the page: a tap, or [held] a moment. */
    private fun touch(y: Float, held: Boolean = false) {
        rule.onRoot().performTouchInput { down(Offset((12 + 56 + 26).px, y)); if (held) advanceEventTime(600); up() }
        rule.waitForIdle()
    }

    private fun isChosen(title: String?) {
        val titles = state.plan.tasks.map { it.title }
        assertEquals(listOfNotNull(title), rule.onAllNodes(isSelected()).fetchSemanticsNodes().map { row -> row.config[SemanticsProperties.Text].single { it.text in titles }.text })
    }

    @Test fun oneBehindComesInFrontWhenItIsChosen() {
        show()
        // where only its own pill is, under the call
        touch(top("Call the bank") + 70.px, held = true)
        isChosen("Write chapter 3")
        val image = picture("ch_behind")
        val (university, personal) = TimelineSamples.spaces
        // its stripes are over the call's
        image.isStriped(university, personal, top("Call the bank") + 34.px)
        assertEquals(emptyList<TimelineAction>(), asked)
    }

    @Test fun aTapWhereTwoAreGoesFromOneToTheOther() {
        val (a, b) = TimelineSamples.atOnce
        state = TimelineSamples.state(day.atTime(8, 0), tasks = listOf(a.copy(duration = Duration.ofMinutes(90)), b.copy(time = a.time, duration = Duration.ofMinutes(90))))
        show()
        val y = top("Call the bank") + 70.px
        touch(y)
        isChosen("Call the bank")
        picture("ch_same_front")
        touch(y)
        isChosen("Write chapter 3")
        picture("ch_same_behind")
        touch(y)
        isChosen("Call the bank")
        // and on its box, which ticks nothing now; its row still says which is which
        touch(top("Call the bank") + 20.px)
        isChosen("Write chapter 3")
        // the one chosen is the one that is pulled, though they end together
        pull(y + 12.px, -30, "ch_same_pulled")
        assertEquals(tid(21), (asked.single() as TimelineAction.Resized).id)
    }

    @Test fun aTapOnAPillThatIsAloneOpensItAsBefore() {
        val opened = mutableListOf<TaskId>()
        rule.setContent { PallinoTheme { TimelineScreen(state, asked::add, onOpenTask = opened::add, beside = PoolBeside(space = null, projects = null) {}) } }
        touch(top("Write chapter 3") + 46.px)
        isChosen(null)
        assertEquals(listOf(tid(21)), opened)
        // and its box is ticked
        touch(top("Write chapter 3") + 20.px)
        assertEquals(listOf<TimelineAction>(TimelineAction.Toggled(tid(21))), asked)
    }

    @Test fun oneUnderAnEventIsChosenOnItsPill() {
        state = TimelineSamples.state(day.atTime(8, 0), events = TimelineSamples.events)
        show()
        rule.onNodeWithText("Gym").performScrollTo()
        // the dinner ends inside the seminar
        val seminar = rule.onNode(hasClickLabel("Open in the calendar") and hasText("Seminar on graphs")).fetchSemanticsNode().positionInRoot.y
        touch(seminar + 14.px)
        isChosen("Plan the charity dinner")
        picture("ch_event")
        touch(seminar + 14.px)
        isChosen(null)
    }

    /** The finger down at [y], [by] so many dp, and up again; [name]: a picture before that. */
    private fun pull(y: Float, by: Int, name: String) {
        val x = (12 + 56 + 26).px
        rule.onRoot().performTouchInput { down(Offset(x, y)); moveBy(Offset(0f, if (by < 0) -viewConfiguration.touchSlop else viewConfiguration.touchSlop)); moveBy(Offset(0f, by.px)) }
        picture(name)
        rule.onRoot().performTouchInput { up() }
        rule.waitForIdle()
    }

    @Test fun theEndOfOneBehindIsPulledFromWhereItIs() {
        show()
        // the chapter ends under the call, with 72 dp for its hour and a half after it
        fun end() = rule.onNodeWithText("11:30").fetchSemanticsNode().boundsInRoot.bottom
        pull(end() - 8.px, -40, "in_pulled")
        assertEquals("not chosen yet", emptyList<TimelineAction>(), asked)
        // that was the page going down
        row("Write chapter 3").performScrollTo()
        val end = end()
        touch(end - 30.px, held = true)
        isChosen("Write chapter 3")
        pull(end - 8.px, -40, "in_pulled")
        val shorter = (asked.single() as TimelineAction.Resized)
        assertEquals(tid(21), shorter.id)
        assertTrue("${shorter.minutes}", shorter.minutes in 60..140)
    }

    @Test fun theEndOfOneInsideAnotherIsPulledThere() {
        show()
        row("Office hours").performScrollTo()
        touch(top("Lunch with Marta") + 20.px, held = true)
        // lunch ends half way down the parcel's hour: up to its start they have no time in common
        pull(top("Pick up the parcel") + 26.px, -30, "in_pulled2")
        assertEquals(listOf<TimelineAction>(TimelineAction.Resized(tid(23), 60)), asked)
    }

    @Test fun oneLiftedLeavesTheOthersWhereTheyAre() {
        show()
        val before = top("Call the bank")
        val chapter = top("Write chapter 3")
        rule.onRoot().performTouchInput { down(Offset(200.px, chapter + 20.px)); advanceEventTime(600); moveBy(Offset(0f, 10.px)); moveBy(Offset(0f, 30.px)) }
        picture("in_lifted")
        assertEquals(before, top("Call the bank"), 0.5f)
        // its end went with it
        rule.onAllNodesWithText("11:30").assertCountEquals(0)
        rule.onRoot().performTouchInput { up() }
        rule.waitForIdle()
        val moved = asked.single() as TimelineAction.Moved
        assertEquals(tid(21), moved.id)
        assertTrue("${moved.start}", moved.start in LocalTime.of(9, 5)..LocalTime.of(9, 25))
    }

    @Test fun twoThatBeginTogetherAreStripedFromTheStart() {
        val (a, b) = TimelineSamples.atOnce
        state = TimelineSamples.state(day.atTime(8, 0), tasks = listOf(a, b.copy(time = a.time)))
        show()
        val image = picture("in_together")
        image.isStriped(TimelineSamples.university, TimelineSamples.personal, top("Write chapter 3") + 40.px)
        image.isStriped(TimelineSamples.personal, TimelineSamples.university, top("Call the bank") + 20.px)
        rule.onAllNodesWithText("Overlaps").assertCountEquals(1)
    }
}
