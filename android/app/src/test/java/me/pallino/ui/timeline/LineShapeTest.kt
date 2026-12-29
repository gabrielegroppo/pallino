package me.pallino.ui.timeline

import androidx.compose.ui.unit.dp
import me.pallino.data.SpaceId
import me.pallino.data.Task
import me.pallino.data.tid
import me.pallino.logic.timeline.TimelineItem
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalTime

/** The room the line makes where two are at once. */
class LineShapeTest {
    private var n = 0
    private fun task(h: Int, m: Int, minutes: Int?) = TimelineItem.Block(Task(tid(++n), SpaceId("personal"), "Task $n"), LocalTime.of(h, m), minutes)

    @Test fun oneInsideAnotherLeavesRoomForItsEnd() {
        val long = task(9, 0, 150)
        val short = task(9, 30, 30)
        val shape = LineShape(listOf(long, short))
        assertEquals(listOf(long), shape.behind)
        // till the other starts it is as long as that takes, at least as a short task
        assertEquals(52.dp, shape.ownPill(long))
        assertEquals(listOf(long to 72.dp), shape.after(short))
        assertEquals(listOf(true, true), listOf(long, short).map(shape::goesOnUnder))
    }

    @Test fun oneThatEndsInsideAnotherNeedsNone() {
        val first = task(12, 30, 90)
        val second = task(13, 30, 60)
        val shape = LineShape(listOf(first, second))
        assertEquals(emptyList<Any>(), shape.after(second))
        // on the lines of the two, at once, and not on one that has its time for itself
        assertEquals(listOf(true, true, false), listOf(first, second, task(18, 0, 30)).map(shape::isShared))
        assertEquals(listOf(true, false), listOf(first, second).map(shape::goesOnUnder))
    }

    @Test fun ofThreeAtOnceEachHasItsEndTheFirstToEndFirst() {
        val a = task(15, 0, 180)
        val b = task(15, 30, 90)
        val c = task(16, 0, 30)
        val shape = LineShape(listOf(a, b, c))
        assertEquals(listOf(a, b), shape.behind)
        assertEquals(listOf(b to 32.dp, a to 92.dp), shape.after(c))
    }

    @Test fun aMomentInsideOneIsPassedToo() {
        val long = task(9, 0, 60)
        val moment = task(9, 30, null)
        assertEquals(listOf(long to 32.dp), LineShape(listOf(long, moment)).after(moment))
    }

    @Test fun oneAfterTheOtherAreAsLongAsTheyTake() {
        val a = task(9, 0, 60)
        val b = task(10, 0, 90)
        val shape = LineShape(listOf(a, b))
        assertEquals(emptyList<Any>(), shape.behind)
        assertEquals(listOf(60.dp, 90.dp), listOf(a, b).map(shape::ownPill))
    }
}
