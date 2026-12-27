package me.pallino.ui.timeline

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.pallino.logic.dateLabel
import me.pallino.logic.mondayOf
import me.pallino.ui.AppIcons
import me.pallino.ui.theme.Appearance
import me.pallino.ui.theme.Header
import me.pallino.ui.theme.Ink
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

/** The first page of the pagers: weeks from the Monday 5 January 1970, months from January 1970. */
private val FirstMonday: LocalDate = LocalDate.of(1970, 1, 5)
private val FirstMonth: YearMonth = YearMonth.of(1970, 1)

/** Enough pages to go on for more than a century from now. */
private const val PAGES = 10_000

private fun weekPage(day: LocalDate): Int = ChronoUnit.WEEKS.between(FirstMonday, mondayOf(day)).toInt()
private fun weekOf(page: Int): LocalDate = FirstMonday.plusWeeks(page.toLong())
private fun monthPage(day: LocalDate): Int = ChronoUnit.MONTHS.between(FirstMonth, YearMonth.from(day)).toInt()
private fun monthOf(page: Int): YearMonth = FirstMonth.plusMonths(page.toLong())

/** Where the days at the top of Timeline are: the week or the month shown, and which of the two is open. */
@Stable
internal class DayPickerState(val weeks: PagerState, val months: PagerState, monthly: MutableState<Boolean>) {
    var monthly by monthly

    /** The week or the month of [day] shown, whichever is open. */
    suspend fun showDaysOf(day: LocalDate) = if (monthly) months.goTo(monthPage(day)) else weeks.goTo(weekPage(day))
}

/** The days at the top of Timeline, starting on the week of [shown]; the month open or not is kept as the phone turns. */
@Composable
internal fun rememberDayPickerState(shown: LocalDate): DayPickerState {
    val monthly = rememberSaveable { mutableStateOf(false) }
    val weeks = rememberPagerState(initialPage = weekPage(shown)) { PAGES }
    val months = rememberPagerState(initialPage = monthPage(shown)) { PAGES }
    return remember(weeks, months, monthly) { DayPickerState(weeks, months, monthly) }
}

/**
 * The days at the top of Timeline: the week of the day [shown], from Monday, swiped to the weeks before and after it;
 * pulled down by its handle (or with a tap on it), the month, with its arrows. A day tapped is shown, and the month
 * stays open to look at another one: the handle closes it. A dot under a day: open tasks on it ([openOn]). Today is
 * circled while another day is shown: a tap on it goes back to it, as [TodayButton] does from any week. Behind the days there is [tint], the page's top; with
 * [monthToo] the week has the name of its month before it, which opens the month.
 */
@Composable
internal fun DayPicker(
    state: DayPickerState, shown: LocalDate, today: LocalDate, openOn: (LocalDate) -> Int, h: Header, tint: Color, monthToo: Boolean,
    onPick: (LocalDate) -> Unit,
) {
    val scope = rememberCoroutineScope()
    // a day picked elsewhere (the month, the tab tapped again): its week comes along
    LaunchedEffect(shown) { state.weeks.goTo(weekPage(shown)) }
    // the month opens on the day shown
    LaunchedEffect(state.monthly) { if (state.monthly) state.months.scrollToPage(monthPage(shown)) }
    Column(Modifier.fillMaxWidth()) {
        AnimatedContent(
            state.monthly, Modifier.background(tint).padding(horizontal = 12.dp),
            transitionSpec = { (fadeIn() + expandVertically()) togetherWith (fadeOut() + shrinkVertically()) using SizeTransform(clip = true) },
            label = "days",
        ) { open ->
            if (open) Month(state.months, shown, today, openOn, h, onPick) { by -> scope.launch { state.months.goTo(state.months.currentPage + by) } }
            else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (monthToo) MonthName(shown, h) { state.monthly = true }
                Week(state.weeks, shown, today, openOn, h, Modifier.weight(1f), onPick)
            }
        }
        Handle(state.monthly, h) { state.monthly = it }
    }
}

/**
 * Back to [today] from any day, week or month: a page of a calendar with its number, where the tasks have the user. The
 * number is part of the picture, so it doesn't grow with the letters.
 */
@Composable
internal fun TodayButton(today: LocalDate, onClick: () -> Unit) = Box(
    Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = "Go to today" },
    contentAlignment = Alignment.Center,
) {
    val number = with(LocalDensity.current) { 11.dp.toSp() }
    val ink = Ink.Text
    Box(Modifier.size(40.dp).background(Ink.Chip, CircleShape), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(22.dp).clip(RoundedCornerShape(5.dp)).drawBehind { drawRect(ink, size = Size(size.width, 5.dp.toPx())) }.border(1.8.dp, ink, RoundedCornerShape(5.dp)).padding(top = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("${today.dayOfMonth}", color = ink, fontSize = number, lineHeight = number, letterSpacing = 0.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clearAndSetSemantics {})
        }
    }
}

/** The month of the day [shown], short: a tap opens it. */
@Composable
private fun MonthName(shown: LocalDate, h: Header, onOpen: () -> Unit) = Column(
    Modifier.widthIn(min = 42.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClickLabel = "Open the month", onClick = onOpen)
        .semantics { contentDescription = shown.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " ${shown.year}" },
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
) {
    Text(shown.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH), color = h.fg, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    Icon(AppIcons.ChevronDown, null, tint = h.fg.copy(alpha = 0.8f), modifier = Modifier.size(14.dp))
}

/** Monday to Sunday, a week a page. */
@Composable
private fun Week(pager: PagerState, shown: LocalDate, today: LocalDate, openOn: (LocalDate) -> Int, h: Header, modifier: Modifier, onPick: (LocalDate) -> Unit) {
    HorizontalPager(pager, modifier, key = { it }) { page ->
        val monday = weekOf(page)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            (0L..6L).map(monday::plusDays).forEach { d ->
                val on = d == shown
                val fg = if (on) h.onStrong else h.fg
                Column(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (on) h.strong else Color.Transparent)
                        .then(if (d == today && !on) Modifier.border(1.5.dp, h.fg.copy(alpha = 0.5f), RoundedCornerShape(16.dp)) else Modifier)
                        .clickable(role = Role.Tab, onClickLabel = "Show ${dateLabel(d)}") { onPick(d) }
                        .padding(vertical = 5.dp)
                        // the days gone by, quieter
                        .alpha(if (d.isBefore(today) && !on) 0.6f else 1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH), color = fg.copy(alpha = 0.8f), fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1)
                    Text("${d.dayOfMonth}", color = fg, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold)
                    Dot(openOn(d) > 0, fg)
                }
            }
        }
    }
}

/** The month, a page each, with its name between the arrows and six weeks of days from Monday. */
@Composable
private fun Month(
    pager: PagerState, shown: LocalDate, today: LocalDate, openOn: (LocalDate) -> Int, h: Header, onPick: (LocalDate) -> Unit,
    onMove: (Int) -> Unit,
) {
    val cell: Dp = 42.dp
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Arrow(AppIcons.ChevronLeft, "Previous month", h) { onMove(-1) }
            val month = monthOf(pager.currentPage)
            Text(
                month.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " ${month.year}",
                color = h.fg, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f), textAlign = TextAlign.Center,
            )
            Arrow(AppIcons.ChevronRight, "Next month", h) { onMove(1) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp)) {
            (1..7).forEach { i ->
                Text(
                    DayOfWeek.of(i).getDisplayName(TextStyle.NARROW, Locale.ENGLISH), color = h.fg.copy(alpha = 0.7f), fontSize = 12.sp,
                    modifier = Modifier.weight(1f), textAlign = TextAlign.Center,
                )
            }
        }
        HorizontalPager(pager, Modifier.fillMaxWidth(), key = { it }) { page ->
            val month = monthOf(page)
            val first = mondayOf(month.atDay(1))
            // always six weeks: the height doesn't jump from a month to the next
            Column {
                (0L..5L).forEach { w ->
                    Row(Modifier.fillMaxWidth()) {
                        (0L..6L).map { first.plusWeeks(w).plusDays(it) }.forEach { d ->
                            val on = d == shown
                            val inMonth = YearMonth.from(d) == month
                            val fg = if (on) h.onStrong else h.fg
                            Box(
                                Modifier.weight(1f).height(cell).clickable(role = Role.Tab, onClickLabel = "Show ${dateLabel(d)}") { onPick(d) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(
                                    Modifier
                                        .size(cell - 4.dp)
                                        .clip(CircleShape)
                                        .background(if (on) h.strong else Color.Transparent)
                                        .then(if (d == today && !on) Modifier.border(1.5.dp, h.fg.copy(alpha = 0.5f), CircleShape) else Modifier)
                                        .alpha(if (!inMonth) 0.35f else if (d.isBefore(today) && !on) 0.6f else 1f),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Text("${d.dayOfMonth}", color = fg, fontSize = 15.sp, fontWeight = if (on || d == today) FontWeight.Bold else FontWeight.Medium)
                                    Dot(openOn(d) > 0, fg)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Arrow(icon: ImageVector, label: String, h: Header, onClick: () -> Unit) {
    Box(Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = h.fg, modifier = Modifier.size(20.dp))
    }
}

/** Next door, it slides there; further, it is there at once, without going through every page between. */
private suspend fun PagerState.goTo(page: Int) {
    if (page == currentPage) return
    if (abs(page - currentPage) <= 1) animateScrollToPage(page) else scrollToPage(page)
}

/** A dot when there is something to do. */
@Composable
private fun Dot(on: Boolean, colour: Color) = Box(Modifier.size(4.dp).background(if (on) colour else Color.Transparent, CircleShape))

/** The handle under the days: pulled down it opens the month, pushed up it closes it, and a tap does either. */
@Composable
private fun Handle(monthly: Boolean, h: Header, onOpen: (Boolean) -> Unit) {
    val far = with(LocalDensity.current) { 24.dp.toPx() }
    var dragged by remember { mutableFloatStateOf(0f) }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .width(120.dp)
                .height(24.dp)
                .clip(RoundedCornerShape(12.dp))
                // a pull opens the month
                .draggable(
                    rememberDraggableState { dragged += it },
                    Orientation.Vertical,
                    onDragStarted = { dragged = 0f },
                    onDragStopped = {
                        if (dragged > far) onOpen(true) else if (dragged < -far) onOpen(false)
                        dragged = 0f
                    },
                )
                .clickable(role = Role.Button, onClickLabel = if (monthly) "Show the week" else "Show the month") { onOpen(!monthly) },
            contentAlignment = Alignment.TopCenter,
        ) {
            Box(Modifier.padding(top = 5.dp).width(36.dp).height(4.dp).background(h.fg.copy(alpha = 0.35f), RoundedCornerShape(2.dp)))
        }
    }
}
