package me.pallino.logic.timeline

import org.junit.Assert.assertEquals
import org.junit.Test

class DayScaleTest {
    private fun at(h: Int, m: Int = 0) = h * 60 + m

    /** 9:00 to 10:30, then seven hours folded in a hundred dp, then 17:30 to 18:00 in a pill longer than it is. */
    private val day = DayScale(listOf(LineRow(0f, at(9), 90f, at(10, 30)), LineRow(190f, at(17, 30), 242f, at(18))))

    @Test fun whereATaskIsLeftIsWhenItStarts() {
        assertEquals(at(9), day.minuteAt(0f))
        assertEquals(at(9, 45), day.minuteAt(45f))
        // half way down the free time
        assertEquals(at(14), day.minuteAt(140f))
        assertEquals(at(17, 30), day.minuteAt(190f))
        assertEquals(at(17, 45), day.minuteAt(216f))
    }

    @Test fun nearTheEndOfOneItStartsRightAfterIt() {
        val odd = DayScale(listOf(LineRow(0f, at(9), 52f, at(9, 20)), LineRow(152f, at(17))))
        assertEquals(at(9, 20), odd.minuteAt(54f))
        // further on it is a quarter of an hour at a time: there is no room for less
        assertEquals(0, (60..148).sumOf { odd.minuteAt(it.toFloat()) % 15 })
    }

    @Test fun overAndUnderAllOfThemADpIsAMinute() {
        assertEquals(at(8, 30), day.minuteAt(-30f))
        assertEquals(at(19), day.minuteAt(302f))
        assertEquals(0, day.minuteAt(-2_000f))
        assertEquals(DayScale.LAST, day.minuteAt(2_000f))
    }

    @Test fun oneThatOverlapsTheNextNeverGoesBackInTime() {
        // 14:30 to 16:30 with 15:00 to 15:30 under it
        val clash = DayScale(listOf(LineRow(0f, at(14, 30), 120f, at(16, 30)), LineRow(132f, at(15), 184f, at(15, 30)), LineRow(260f, at(18, 30))))
        assertEquals(at(15), clash.minuteAt(132f))
        val down = (0..300).map { clash.minuteAt(it.toFloat()) }
        assertEquals(down.sorted(), down)
    }

    @Test fun theTimeItIsIsNoTimeToStartAt() {
        val now = DayScale(listOf(LineRow(0f, at(9)), LineRow(100f, at(11, 43), exact = false), LineRow(200f, at(13))))
        assertEquals(at(11, 45), now.minuteAt(100f))
    }

    @Test fun howLongOnePulledByItsEndIs() {
        assertEquals(90, DayScale.lengthOf(60, at(18), 29f))
        assertEquals(DayScale.STEP, DayScale.lengthOf(60, at(18), -300f))
        // a moment gets a length
        assertEquals(30, DayScale.lengthOf(null, at(18), 31f))
        // not past midnight
        assertEquals(60, DayScale.lengthOf(30, at(23), 400f))
        assertEquals(DayScale.STEP, DayScale.lengthOf(null, DayScale.LAST, 50f))
    }

    @Test fun aMinuteIsWhereWhatEndsThenEnds() {
        assertEquals(45f, day.placeOf(at(9, 45)), 0.01f)
        assertEquals(90f, day.placeOf(at(10, 30)), 0.01f)
        assertEquals(140f, day.placeOf(at(14)), 0.01f)
        assertEquals(242f, day.placeOf(at(20)), 0.01f)
        // where one ends and the next starts there are twelve dp between the two
        val next = DayScale(listOf(LineRow(0f, at(9), 60f, at(10)), LineRow(72f, at(10), 132f, at(11))))
        assertEquals(60f, next.placeOf(at(10)), 0.01f)
    }
}
