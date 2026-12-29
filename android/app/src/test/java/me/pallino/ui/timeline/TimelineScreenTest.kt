package me.pallino.ui.timeline

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.getOrNull
import me.pallino.data.Space
import java.time.LocalTime
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.swipe
import androidx.compose.ui.geometry.Offset
import android.provider.Settings
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.test.core.app.ApplicationProvider
import me.pallino.ui.hasClickLabel
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import me.pallino.data.TaskId
import me.pallino.data.tid
import me.pallino.ui.pool.PoolBeside
import me.pallino.ui.theme.PallinoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h900dp")
class TimelineScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val day = TimelineSamples.day
    private val beside = PoolBeside(space = null, projects = null) {}

    /** The way back to today, from any day, week or month. */
    private fun toToday() = rule.onNodeWithContentDescription("Go to today").performClick()

    /** It is there only away from today. */
    private fun todayIsShown(yes: Boolean) = rule.onAllNodesWithContentDescription("Go to today").assertCountEquals(if (yes) 1 else 0)

    /** The month opened under its handle says which it is, as the top of the page does already. */
    private fun months(name: String, times: Int) = rule.onAllNodesWithText(name).assertCountEquals(times)

    @Test fun aLongAnytimeListStartsCollapsedAndCanBeClosedAgain() {
        val sample = TimelineSamples.state(day.atTime(11, 40))
        val many = List(40) { sample.plan.anytime.first().copy(id = TaskId("any-$it"), title = "Errand $it") }
        val state = sample.copy(plan = sample.plan.copy(anytime = many))
        rule.setContent { PallinoTheme { TimelineScreen(state, {}, beside = beside) } }
        rule.onNodeWithText("Errand 0").assertDoesNotExist()
        rule.onNodeWithText("Write chapter 3").assertIsDisplayed()
        rule.onNode(hasClickLabel("Expand") and hasText("Anytime")).performClick()
        rule.onNodeWithText("Errand 0").assertIsDisplayed()
        rule.onNodeWithText("Write chapter 3").assertIsNotDisplayed()
        rule.onNode(hasClickLabel("Collapse") and hasText("Anytime")).performClick()
        rule.onNodeWithText("Errand 0").assertDoesNotExist()
        rule.onNodeWithText("Write chapter 3").assertIsDisplayed()
    }

    @Test fun whatWasLeftBehindIsCountedApartFromTheDaysOwn() {
        var state by mutableStateOf(TimelineSamples.state(day.atTime(11, 40)))
        rule.setContent { PallinoTheme { TimelineScreen(state, {}, beside = beside) } }
        fun anytime(vararg counts: String) = listOf("overdue", "to do").forEach { what ->
            val said = counts.firstOrNull { it.endsWith(what) }
            if (said != null) rule.onNode(hasText("Anytime") and hasText(said)).assertIsDisplayed()
            else rule.onAllNodesWithText(what, substring = true).assertCountEquals(0)
        }
        anytime("1 overdue", "2 to do")
        // nothing is overdue on another day, and what is done isn't counted
        state = TimelineSamples.state(day.atTime(11, 40), day.plusDays(1))
        anytime("1 to do")
        state = TimelineSamples.state(day.atTime(11, 40)).let { s -> s.copy(plan = s.plan.copy(anytime = s.plan.anytime.map { it.copy(done = true) })) }
        anytime()
    }

    /** The day on the screen, as long as it is, and what is asked of it. */
    private fun dragged(vararg asked: TimelineAction, by: () -> Unit) {
        val actions = mutableListOf<TimelineAction>()
        rule.setContent { PallinoTheme { TimelineScreen(TimelineSamples.state(day.atTime(11, 40)), actions::add, onOpenTask = { actions += TimelineAction.Toggled(it) }, beside = beside) } }
        by()
        rule.waitForIdle()
        assertEquals(asked.toList(), actions)
    }

    private fun taskRow(title: String) = rule.onNode(hasClickLabel("Open task") and hasText(title)).performScrollTo()

    @Test fun aTaskHeldGoesToAnotherTime() = dragged(TimelineAction.Moved(tid(7), LocalTime.of(19, 0))) {
        taskRow("Gym").performTouchInput { down(Offset(width * 0.7f, 20.dp.toPx())); advanceEventTime(600); moveBy(Offset(0f, 10.dp.toPx())); moveBy(Offset(0f, 20.dp.toPx())) }
        // it says where it would be before it is left there
        rule.onNodeWithText("7:00 – 8:00 PM · 1 h").assertIsDisplayed()
        taskRow("Gym").performTouchInput { up() }
    }

    /** Held a moment and left where it is, at [x]: it is chosen. */
    private fun hold(title: String, x: Dp = 200.dp) {
        rule.onNode(hasClickLabel("Open task") and hasText(title)).performTouchInput { down(Offset(x.toPx(), 20.dp.toPx())); advanceEventTime(600); up() }
        rule.onNode(hasClickLabel("Open task") and hasText(title)).assertIsSelected()
    }

    @Test fun onlyTheOneChosenIsPulledByItsEnd() = dragged {
        taskRow("Read 20 pages")
        taskRow("Gym").performTouchInput { down(Offset(82.dp.toPx(), 54.dp.toPx())); moveBy(Offset(0f, viewConfiguration.touchSlop)); moveBy(Offset(0f, 30.dp.toPx())); up() }
        rule.onNodeWithText("6:30 – 7:30 PM · 1 h").assertExists()
    }

    @Test fun oneHeldIsChosenTillSomethingElseIsTouched() = dragged {
        taskRow("Read 20 pages")
        // by its box too, which isn't ticked for that
        hold("Gym", x = 82.dp)
        rule.onNode(hasClickLabel("Open task") and hasText("Read 20 pages")).performClick()
        rule.onAllNodes(isSelected()).assertCountEquals(0)
        hold("Gym")
        rule.onAllNodesWithText("2 h free").onLast().performTouchInput { click() }
        rule.onAllNodes(isSelected()).assertCountEquals(0)
        hold("Gym")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onAllNodes(isSelected()).assertCountEquals(0)
    }

    @Test fun aTaskPulledByItsEndIsLonger() = dragged(TimelineAction.Resized(tid(7), 90)) {
        // away from the bottom edge, where the page would go on by itself
        taskRow("Read 20 pages")
        hold("Gym")
        taskRow("Gym").performTouchInput {
            down(Offset(82.dp.toPx(), 54.dp.toPx()))
            moveBy(Offset(0f, viewConfiguration.touchSlop))
            moveBy(Offset(0f, 30.dp.toPx()))
        }
        rule.onNodeWithText("6:30 – 8:00 PM · 1 h 30 min").assertIsDisplayed()
        rule.onNode(hasClickLabel("Open task") and hasText("Gym")).performTouchInput { up() }
    }

    @Test fun atTheBottomThePageGoesOnTillTheDayEnds() = dragged(TimelineAction.Resized(tid(8), 150)) {
        taskRow("Read 20 pages")
        hold("Read 20 pages")
        taskRow("Read 20 pages").performTouchInput { down(Offset(82.dp.toPx(), 46.dp.toPx())); moveBy(Offset(0f, viewConfiguration.touchSlop)); moveBy(Offset(0f, 120.dp.toPx())) }
        // it stops by itself at midnight
        rule.onNodeWithText("9:30 – 12:00 AM · 2 h 30 min").assertExists()
        rule.onNode(hasClickLabel("Open task") and hasText("Read 20 pages")).performTouchInput { up() }
    }

    @Test fun oneWithNoLengthGetsOne() = dragged(TimelineAction.Resized(tid(8), 30)) {
        taskRow("Read 20 pages")
        hold("Read 20 pages")
        taskRow("Read 20 pages").performTouchInput {
            down(Offset(82.dp.toPx(), 46.dp.toPx()))
            moveBy(Offset(0f, viewConfiguration.touchSlop))
            moveBy(Offset(0f, 30.dp.toPx()))
            up()
        }
    }

    @Test fun leftWhereItWasNothingChanges() = dragged {
        taskRow("Gym").performTouchInput { down(Offset(width * 0.7f, 20.dp.toPx())); advanceEventTime(600); moveBy(Offset(0f, 40.dp.toPx())); moveBy(Offset(0f, -40.dp.toPx())); up() }
        rule.onNodeWithText("6:30 – 7:30 PM · 1 h").assertIsDisplayed()
    }

    @Test fun aTapStillOpensItAndASwipeStillScrolls() = dragged(TimelineAction.Toggled(tid(7))) {
        taskRow("Gym").performClick()
        rule.onNode(hasClickLabel("Open task") and hasText("Gym")).performTouchInput { swipe(Offset(width * 0.7f, 20.dp.toPx()), Offset(width * 0.7f, 220.dp.toPx()), 200) }
    }

    @Test fun whatIsDoneOrElsewhereStaysWhereItIs() {
        var space by mutableStateOf<Space?>(null)
        val actions = mutableListOf<TimelineAction>()
        rule.setContent { PallinoTheme { TimelineScreen(TimelineSamples.state(day.atTime(11, 40), space = space), actions::add, beside = beside) } }
        fun nudges(title: String) = taskRow(title).fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty()
        assertEquals(emptyList<String>(), nudges("Morning run").map { it.label })
        // for who doesn't drag, the same a quarter of an hour at a time
        assertEquals(listOf("15 minutes earlier", "15 minutes later", "15 minutes longer", "15 minutes shorter"), nudges("Gym").map { it.label })
        rule.runOnIdle { nudges("Gym").first().action() }
        assertEquals(listOf(TimelineAction.Moved(tid(7), LocalTime.of(18, 15))), actions)
        space = TimelineSamples.university
        rule.waitForIdle()
        assertEquals(emptyList<String>(), nudges("Gym").map { it.label })
    }

    @Test fun theDayReadsFromTheTopDown() {
        val actions = mutableListOf<TimelineAction>()
        rule.setContent { PallinoTheme { TimelineScreen(TimelineSamples.state(day.atTime(11, 40)), actions::add, beside = beside) } }
        // the page's name over the month; how long the tasks take is on the line of their times
        rule.onNodeWithText("November 2026").assertIsDisplayed()
        rule.onNodeWithText("7 h 5 min planned", substring = true).assertExists()
        rule.onNodeWithText("Wed 25 Nov", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Anytime").performClick()
        // why each task with no time is today's
        rule.onNodeWithText("Overdue · Mon 23 Nov").assertExists()
        rule.onNodeWithText("Deadline today, 5:00 PM").assertExists()
        // the time it is, the free time left before lunch, and two tasks at once
        rule.onNodeWithContentDescription("Now, 11:40 AM").assertExists()
        rule.onNodeWithText("1 h 20 min free").assertExists()
        rule.onAllNodesWithText("Overlaps").assertCountEquals(1)
        rule.onNodeWithText("2:30 – 4:30 PM · 2 h").assertExists()
        // ticked as TalkBack does (the row merges its words), then the next day picked
        rule.onNodeWithContentDescription("Done: Gym").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithText("26").performClick()
        assertEquals(listOf(TimelineAction.Toggled(tid(7)), TimelineAction.DayPicked(day.plusDays(1))), actions)
    }

    @Test fun aTaskGoingOnFillsUpAndSaysWhatIsLeft() {
        rule.setContent { PallinoTheme { TimelineScreen(TimelineSamples.state(day.atTime(9, 40)), {}, beside = beside) } }
        rule.onNodeWithText("Now · 50 min left").assertExists()
        rule.onNodeWithContentDescription("Done: Write chapter 3").assertExists()
        // inside a task, the time it is needs no line of its own
        rule.onNodeWithContentDescription("Now, 9:40 AM").assertDoesNotExist()
    }

    @Test fun anotherDayHasNoNowNorWhatIsLeftBehind() {
        rule.setContent { PallinoTheme { TimelineScreen(TimelineSamples.state(day.atTime(11, 40), day.plusDays(1)), {}, beside = beside) } }
        rule.onNodeWithText("Board meeting").assertExists()
        rule.onNodeWithText("1 h 30 min planned", substring = true).assertExists()
        rule.onNodeWithText("Pay the rent").assertDoesNotExist()
        rule.onNodeWithContentDescription("Now, 11:40 AM").assertDoesNotExist()
    }

    @Test fun aSpaceIsReadAloudBeforeTheMonth() {
        rule.setContent { PallinoTheme { TimelineScreen(TimelineSamples.state(day.atTime(11, 40), space = TimelineSamples.university), {}, beside = beside) } }
        rule.onNode(hasText("November 2026") and hasContentDescription("University, November 2026")).assertIsDisplayed()
    }

    @Test fun theOtherSpacesTakeTheirTimeButCannotBeTicked() {
        val opened = mutableListOf<TaskId>()
        rule.setContent {
            PallinoTheme {
                TimelineScreen(
                    TimelineSamples.state(day.atTime(11, 40), space = TimelineSamples.university), {}, onOpenTask = opened::add, beside = beside,
                )
            }
        }
        // the tasks don't say the space they are all in; the others' have the shape of theirs
        rule.onAllNodesWithText("University").assertCountEquals(0)
        rule.onAllNodesWithContentDescription("Personal").onFirst().assertExists()
        rule.onAllNodesWithText("#Thesis").onFirst().assertExists()
        rule.onNodeWithContentDescription("Done: Write chapter 3").assertExists()
        rule.onNodeWithText("Pay the rent").assertDoesNotExist()
        // lunch is there, with the free time before it, and opens; it has no ring
        rule.onNodeWithText("1 h 20 min free").assertExists()
        rule.onNodeWithContentDescription("Done: Lunch with Marta").assertDoesNotExist()
        rule.onNodeWithText("Lunch with Marta").performScrollTo().performClick()
        assertEquals(listOf(tid(4)), opened)
    }

    @Test fun theHoursAreThePhones() {
        Settings.System.putString(ApplicationProvider.getApplicationContext<Context>().contentResolver, Settings.System.TIME_12_24, "24")
        rule.setContent { PallinoTheme { TimelineScreen(TimelineSamples.state(day.atTime(11, 40), events = TimelineSamples.events), {}, beside = beside) } }
        rule.onNodeWithContentDescription("Now, 11:40").assertExists()
        rule.onNodeWithText("14:30 – 16:30 · 2 h").assertExists()
        rule.onNodeWithText("16:00 – 17:30 · 1 h 30 min").assertExists() // an event's
        rule.onNodeWithText("Anytime").performClick()
        rule.onNodeWithText("Deadline today, 17:00").assertExists()
        listOf("AM", "PM").forEach { rule.onAllNodesWithText(it, substring = true).assertCountEquals(0) }
    }

    @Test fun aSpaceWithNothingToDoSaysSoOverTheOthersBlocks() {
        rule.setContent {
            PallinoTheme { TimelineScreen(TimelineSamples.state(day.atTime(11, 40), day.plusDays(1), TimelineSamples.university), {}, beside = beside) }
        }
        rule.onNodeWithText("Nothing to do in University on this day.").assertExists()
        rule.onNodeWithText("Board meeting").assertExists()
        rule.onNodeWithText("Groceries").assertDoesNotExist()
    }

    @Test fun anEmptyDaySaysHowToFillIt() {
        rule.setContent { PallinoTheme { TimelineScreen(TimelineSamples.state(day.atTime(11, 40), day.plusDays(4)), {}, beside = beside) } }
        rule.onNodeWithText("Nothing to do on this day.", substring = true).assertExists()
    }

    @Test fun theEventsOfTheCalendarsAreOnTheLineAndAllDayOnesAbove() {
        rule.setContent { PallinoTheme { TimelineScreen(TimelineSamples.state(day.atTime(11, 40), events = TimelineSamples.events), {}, beside = beside) } }
        rule.onNodeWithText("All day").assertExists()
        rule.onNodeWithText("University closed").assertExists()
        rule.onNodeWithText("Work · Until Thu 26 Nov").assertExists()
        rule.onNodeWithText("Seminar on graphs").performScrollTo()
        rule.onNodeWithText("4:00 – 5:30 PM · 1 h 30 min").assertExists()
        rule.onNodeWithText("Room B2").assertExists()
        // nothing to tick on an event
        rule.onNodeWithContentDescription("Done: Seminar on graphs").assertDoesNotExist()
    }

    @Test fun aDayWithOnlyEventsHasNothingToDoButNoHint() {
        rule.setContent {
            PallinoTheme { TimelineScreen(TimelineSamples.state(day.atTime(11, 40), day.plusDays(1), TimelineSamples.university, TimelineSamples.events), {}, beside = beside) }
        }
        rule.onNodeWithText("Nothing to do in University on this day.").assertExists()
        rule.onNodeWithText("University closed").assertExists()
    }

    @Test fun theWeekGoesBackAndAheadAndItsHandleOpensTheMonth() {
        val picked = mutableListOf<java.time.LocalDate>()
        var shown by mutableStateOf(day)
        rule.setContent {
            PallinoTheme {
                TimelineScreen(
                    TimelineSamples.state(day.atTime(11, 40), shown),
                    { if (it is TimelineAction.DayPicked) { picked += it.day; shown = it.day } }, beside = beside,
                )
            }
        }
        // on today there is nothing to go back to
        todayIsShown(false)
        // the week from Monday: the days before today are there too
        rule.onNode(hasClickLabel("Show Mon 23 Nov")).performClick()
        assertEquals(day.minusDays(2), picked.last())
        todayIsShown(true)
        // back to today with a tap on it, the day circled
        rule.onNode(hasClickLabel("Show Wed 25 Nov")).performClick()
        assertEquals(day, picked.last())
        todayIsShown(false)
        // a swipe to the right shows the week before; today out of sight, its button goes back to its week
        rule.onNode(hasClickLabel("Show Mon 23 Nov")).performTouchInput { swipeRight(startX = centerX, endX = centerX + width * 5, durationMillis = 300) }
        rule.onNode(hasClickLabel("Show Mon 16 Nov")).assertIsDisplayed()
        rule.onNode(hasClickLabel("Show Wed 25 Nov")).assertIsNotDisplayed()
        toToday()
        rule.onNode(hasClickLabel("Show Wed 25 Nov")).assertIsDisplayed()
        todayIsShown(false)
        // the handle, pulled down, opens the month: back to October with its arrow, and a day of it
        rule.onNode(hasClickLabel("Show the month")).performTouchInput { swipeDown(startY = centerY, endY = centerY + 300f) }
        months("November 2026", 2)
        rule.onNodeWithContentDescription("Previous month").performClick()
        months("October 2026", 1)
        rule.onNode(hasClickLabel("Show Thu 15 Oct")).performClick()
        assertEquals(java.time.LocalDate.of(2026, 10, 15), picked.last())
        // the month stays open, to look at another day
        months("October 2026", 2)
        rule.onNode(hasClickLabel("Show Tue 20 Oct")).performClick()
        assertEquals(java.time.LocalDate.of(2026, 10, 20), picked.last())
        months("October 2026", 2)
        // the handle pushed up closes it, on that day's week
        rule.onNode(hasClickLabel("Show the week")).performTouchInput { swipeUp(startY = centerY, endY = centerY - 300f) }
        months("October 2026", 1)
        rule.onNode(hasClickLabel("Show Mon 19 Oct")).assertExists()
        // and a tap on the handle opens it again, on the day shown
        rule.onNode(hasClickLabel("Show the month")).performClick()
        months("October 2026", 2)
        // the button, with the month open, goes to today's month and shows today
        toToday()
        months("November 2026", 2)
        assertEquals(day, picked.last())
        todayIsShown(false)
        rule.onNode(hasClickLabel("Show the week")).performClick()
        months("November 2026", 1)
    }
}
