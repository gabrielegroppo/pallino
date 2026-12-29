package me.pallino.ui.timeline

import android.text.format.DateFormat
import androidx.compose.foundation.ScrollState
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import me.pallino.logic.timeline.DayScale
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.alpha
import me.pallino.logic.prioLabel
import me.pallino.logic.projectSlug
import me.pallino.logic.timeWordFor
import me.pallino.ui.pool.PageHead
import me.pallino.ui.pool.spaceGlow
import me.pallino.ui.pool.spaceGlowAbove
import me.pallino.ui.pool.PoolBeside
import me.pallino.ui.pool.LocalBarRoom
import me.pallino.ui.pool.SpaceMark
import me.pallino.ui.pool.TaskBox
import me.pallino.ui.pool.clockLabel
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import me.pallino.data.Space
import me.pallino.data.Task
import me.pallino.data.TaskId
import me.pallino.data.calendar.CalendarEvent
import me.pallino.data.tasks.TaskStatus
import me.pallino.logic.dateLabel
import me.pallino.logic.deadlineLabel
import me.pallino.logic.durationLabel
import me.pallino.logic.prioMarks
import me.pallino.logic.tasks.statusAt
import me.pallino.logic.timeline.TimelineItem
import me.pallino.logic.timeline.sharedTime
import me.pallino.ui.AppIcons
import me.pallino.ui.common.TopOnNewChoice
import me.pallino.ui.theme.Ink
import me.pallino.ui.theme.PageHeader
import me.pallino.ui.theme.ink
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.style.TextOverflow

/** Timeline ([TimelineViewModel]); the lifecycle boundary. */
@Composable
fun TimelineRoute(viewModel: TimelineViewModel, onOpenTask: (TaskId) -> Unit = {}, beside: PoolBeside) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // the phone's settings may have let Pallino read the calendars, or stopped it, while it was away
    LifecycleResumeEffect(Unit) {
        viewModel.onAction(TimelineAction.Resumed)
        onPauseOrDispose {}
    }
    LaunchedEffect(beside.space, beside.projects) { viewModel.onAction(TimelineAction.Narrowed(beside.space, beside.projects)) }
    TimelineScreen(state, viewModel::onAction, onOpenTask, beside)
}

/** Width of the times on the left, and of the track the tasks hang on. */
private val TimeColumn = 56.dp
private val TrackColumn = 52.dp
private val PillWidth = 40.dp

/** The middle of the first line of a row: of the time, the box and the title. */
private val FirstLine = 20.dp

/** A task outside the selection is there for the time it takes. */
private val ElsewhereWidth = 24.dp

/** A task without a duration is a moment: a round pill. One with a duration grows with it, within these. */
private val MomentHeight = 40.dp
private val ShortestBlock = 52.dp
private val LongestBlock = 220.dp

/** How long the pill of what takes [minutes] is. */
internal fun pillOf(minutes: Int?): Dp = if (minutes == null) MomentHeight else minutes.dp.coerceIn(ShortestBlock, LongestBlock)

/** How much of the end of a pill it is pulled by. */
private val GripRoom = 24.dp

private val HeldShape = RoundedCornerShape(20.dp)

/** How long a task let go waits, in milliseconds, for the plan to have it where it was left. */
private const val SETTLES = 600L

/** How much the others are seen while one is chosen. */
private const val FADED = 0.4f

/** What dragging does, for who doesn't: a quarter of an hour at a time. */
private fun nudges(b: TimelineItem.Block, onAction: (TimelineAction) -> Unit): List<CustomAccessibilityAction> {
    fun to(label: String, action: TimelineAction) = CustomAccessibilityAction(label) { onAction(action); true }
    val length = b.minutes ?: 0
    return listOfNotNull(
        if (b.startMinute < NUDGE) null else to("$NUDGE minutes earlier", TimelineAction.Moved(b.task.id, b.start.minusMinutes(NUDGE.toLong()))),
        if (b.startMinute + NUDGE > DayScale.LAST) null else to("$NUDGE minutes later", TimelineAction.Moved(b.task.id, b.start.plusMinutes(NUDGE.toLong()))),
        if (b.endMinute + NUDGE > 24 * 60) null else to("$NUDGE minutes longer", TimelineAction.Resized(b.task.id, length + NUDGE)),
        if (length <= NUDGE) null else to("$NUDGE minutes shorter", TimelineAction.Resized(b.task.id, length - NUDGE)),
    )
}

private const val NUDGE = 15

/** Near the top or the bottom of what is seen of the line, over the [bar], a task held takes the rest of the day with it. */
@Composable
private fun PullsAtTheEdges(drag: LineDrag, scroll: ScrollState, bar: Dp) {
    val density = LocalDensity.current
    val pull by remember(density, bar) {
        derivedStateOf {
            val at = drag.fingerAt(scroll.value) ?: return@derivedStateOf 0
            // only towards where it is going: one lifted near the bottom doesn't run away
            with(density) {
                if (at < EdgeRoom.toPx() && drag.gone < 0 && scroll.canScrollBackward) -1
                else if (at > scroll.viewportSize - (EdgeRoom + bar).toPx() && drag.gone > 0 && scroll.canScrollForward) 1 else 0
            }
        }
    }
    LaunchedEffect(pull) {
        if (pull == 0) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            // a longer task grows by an hour and a half each second, one that moves goes faster
            val speed = if (drag.byItsEnd) 90.dp else 320.dp
            drag.by(scroll.scrollBy(pull * with(density) { speed.toPx() } * (now - last) / 1_000_000_000f))
            last = now
        }
    }
}

/** How near to the edges a finger has to be. */
private val EdgeRoom = 48.dp

/** The month with what is planned, the week, then the day. */
@Composable
fun TimelineScreen(
    state: TimelineUiState,
    onAction: (TimelineAction) -> Unit,
    onOpenTask: (TaskId) -> Unit = {},
    /** What is chosen in the tasks, which these are the days of; their bar is under it too. */
    beside: PoolBeside,
    /** Whether a task is dragged to another time, and by its end to be longer or shorter. */
    drags: Boolean = true,
) {
    val selectedSpace = state.space
    val h = PageHeader
    val plan = state.plan
    val day = plan.day
    val scroll = rememberScrollState()
    val again = rememberCoroutineScope()
    val days = rememberDayPickerState(day)
    val density = LocalDensity.current
    val drag = remember(density, drags) { LineDrag(density.density, drags) }
    // the plan has what was changed by hand; if nothing came of it, it goes back all the same
    LaunchedEffect(plan) { if (drag.letGo) drag.clear() }
    LaunchedEffect(drag.letGo) { if (drag.letGo) { delay(SETTLES); drag.clear() } }
    PullsAtTheEdges(drag, scroll, LocalBarRoom.current)
    // chosen, till something else is touched; the others are less seen meanwhile
    BackHandler(drag.chosen != null) { drag.leave() }
    LaunchedEffect(plan, drag.chosen) { drag.chosen?.let { id -> if (plan.timed.none { it is TimelineItem.Block && it.task.id == id && drag.takes(it) }) drag.leave() } }
    val others by animateFloatAsState(if (drag.chosen == null) 1f else FADED, label = "others")
    TopOnNewChoice(selectedSpace?.id to state.project?.id) { scroll.scrollTo(0) }
    val context = LocalContext.current
    val hours = Hours(DateFormat.is24HourFormat(context))
    val toToday = {
        again.launch { days.showDaysOf(state.today) }
        onAction(TimelineAction.DayPicked(state.today))
    }
    CompositionLocalProvider(LocalHours provides hours) { Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().background(Ink.Surface)) {
            Column(Modifier.spaceGlowAbove(selectedSpace).statusBarsPadding().spaceGlow(selectedSpace)) {
                PageHead("Timeline", selectedSpace, day.format(month)) { beside.top() }
                // the project chosen, under the name as on the pages beside
                Box(Modifier.padding(horizontal = 16.dp)) { beside.chosen() }
                // the week of the day shown, and the month under its handle
                DayPicker(days, day, state.today, state::openOn, h) { onAction(TimelineAction.DayPicked(it)) }
            }
            val under by remember { derivedStateOf { scroll.value > 0 } }
            Box(Modifier.fillMaxWidth().height(1.dp).background(if (under) Ink.Line else Color.Transparent))

            fun space(t: Task) = state.spaces[t.space] ?: Space("", 7, id = t.space)
            fun look(item: TimelineItem.Timed) = when (item) {
                is TimelineItem.Block -> (item.elsewhere && !item.overlaps).let { thin -> PillLook.of(space(item.task), item.task.done || thin || state.minuteIn(item) != null, thin) }
                is TimelineItem.Event -> PillLook.ofEvent(eventColour(item.event))
            }
            val shape = remember(plan) { LineShape(plan.timeline) }
            // the time two have in common, as it is now: one that is being dragged has it with those it goes over
            val stripes = remember(state) { derivedStateOf(structuralEqualityPolicy()) { stripesOf(shape, drag) { look(it) } } }
            // all of the pill of [one], which goes on behind others, where it is down the line; less seen when [faded]
            fun DrawScope.whole(one: TimelineItem.Timed, scale: DayScale, faded: Float) {
                val top = drag.tops[LineDrag.keyOf(one)] ?: return
                val live = drag.live(one)
                val at = Rect(Offset((TimeColumn + (TrackColumn - PillWidth) / 2).toPx(), top), Size(PillWidth.toPx(), (drag.endOf(one, scale) - top).coerceAtLeast(0f)))
                fun down(minute: Int) = if (minute <= one.startMinute) top else if (minute >= live.endMinute) at.bottom else scale.placeOf(minute) * density.density
                val look = look(live).faded(faded)
                if (drag.isChosen(one)) outline(at)
                pill(at, look, stripes.value[LineDrag.keyOf(one)].orEmpty().map { it.copy(other = it.other.faded(faded)) }, state.minuteIn(live)?.let { maxOf(down(it), top + 6.dp.toPx()) }, ::down)
                if (drag.isChosen(one)) grip(at, look)
            }
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scroll)
                    .padding(start = 12.dp, end = 12.dp, bottom = 72.dp + LocalBarRoom.current)
                    // under the rows, the pills of those that go on behind others; the one chosen is in front, with its row
                    .drawBehind {
                        if (shape.behind.isEmpty()) return@drawBehind
                        val scale = drag.scaleOf(shape)
                        for (one in shape.behind) if (!drag.isChosen(one)) whole(one, scale, if (drag.isLast(one)) 0f else 1f - others)
                    }
                    .then(if (drag.chosen == null) Modifier else Modifier.pointerInput(Unit) { detectTapGestures { drag.leave() } }),
            ) {
                if (plan.isEmpty) {
                    val place = state.project?.name ?: selectedSpace?.name
                    val nothing = if (place == null) "Nothing to do on this day." else "Nothing to do in $place on this day."
                    // With other blocks or events below, there is nothing to explain.
                    val alone = plan.timed.isEmpty() && plan.allDay.isEmpty()
                    Text(
                        if (alone) "$nothing\nA task with a day and a time shows here as a block: “tomorrow 9am ~1h”." else nothing,
                        color = Ink.Muted, fontSize = 16.sp, lineHeight = 22.sp, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = if (alone) 64.dp else 24.dp, horizontal = 24.dp),
                    )
                }
                // how long the tasks take, on the line of their times
                val planned = plan.plannedMinutes.takeIf { it > 0 }?.let { "${durationLabel(it)} planned" }.orEmpty()
                if (plan.allDay.isNotEmpty()) {
                    SectionTitle("All day")
                    plan.allDay.forEach { e -> AllDayRow(e, day, state) { openEvent(context, e) } }
                }
                if (plan.anytime.isNotEmpty()) {
                    var expanded by rememberSaveable(day, selectedSpace?.id, state.project?.id) { mutableStateOf(false) }
                    SectionTitle("Anytime", planned.takeIf { plan.timed.isEmpty() }.orEmpty(), expanded, onToggle = { expanded = !expanded }) {
                        CountDot(plan.leftBehind, "overdue", Ink.Danger, Ink.Surface)
                        CountDot(plan.leftForTheDay, "to do", Ink.NeutralContainer, Ink.Text)
                    }
                    if (expanded) plan.anytime.forEach { t ->
                        AnytimeRow(t, space(t), state, onOpen = { onOpenTask(t.id) }) { onAction(TimelineAction.Toggled(t.id)) }
                    }
                }
                if (plan.timed.isNotEmpty()) {
                    val first = plan.timed.first().start
                    val last = plan.timed.maxOf { it.end?.takeIf { e -> e > it.start } ?: it.start }
                    SectionTitle("Timeline", listOf("${hours.full(first)} – ${hours.full(last)}", planned).filter { it.isNotEmpty() }.joinToString(" · "))
                    Spacer(Modifier.height(8.dp))
                    plan.timeline.forEachIndexed { i, item ->
                        val top = i == 0
                        val bottom = i == plan.timeline.lastIndex
                        val place = LineDrag.keyOf(item)
                        // a task held stays the same one, wherever the others go meanwhile
                        key(place ?: i) {
                            val there = if (place == null) Modifier else Modifier.onPlaced { drag.tops[place] = it.positionInParent().y }.zIndex(if (drag.isChosen(item)) 1f else 0f)
                            val front = (item as? TimelineItem.Block)?.takeIf { drag.isChosen(it) && !drag.isLifted(it) && shape.goesBehind(it) }
                            Box(
                                there.graphicsLayer { alpha = if (drag.isLast(item)) 1f else others }
                                    .drawBehind { if (front != null) drag.tops[place]?.let { top -> translate(top = -top) { whole(front, drag.scaleOf(shape), 0f) } } },
                            ) {
                                // under its row, the rest of the pill is taken over the rows of the others
                                if (item is TimelineItem.Block && drag.isChosen(item) && shape.goesBehind(item)) RestOfThePill(item, drag, shape, onAction)
                                when (item) {
                                    is TimelineItem.Block -> BlockRow(
                                        item, space(item.task), state, top, bottom, shape, stripes.value[place].orEmpty(), drag, onAction,
                                        // with another chosen, it is only left
                                        onOpen = { val other = drag.chosen != null && !drag.isChosen(item); drag.leave(); if (!other) onOpenTask(item.task.id) },
                                    ) { onAction(TimelineAction.Toggled(item.task.id)) }
                                    is TimelineItem.Event -> EventRow(item, state, top, bottom, shape, stripes.value[place].orEmpty(), drag, onAction) { if (drag.chosen != null) drag.leave() else openEvent(context, item.event) }
                                    is TimelineItem.Free -> FreeRow(item)
                                    is TimelineItem.Now -> NowRow(item.time, top, bottom)
                                }
                            }
                            if (item is TimelineItem.Timed && shape.after(item).isNotEmpty()) {
                                val room = After(place!!)
                                val ones = shape.after(item)
                                RoomAfter(ones, bottom, Modifier.onPlaced { drag.tops[room] = it.positionInParent().y }.graphicsLayer { alpha = if (ones.any { drag.isLast(it.first) }) 1f else others }, drag, shape, room, onAction) { look(it).tint }
                            }
                        }
                    }
                }
            }
        }
        BackToToday(days, day, state.today, Modifier.align(Alignment.BottomCenter).padding(bottom = LocalBarRoom.current), toToday)
    } }
}

/** The month of the day shown, under the page's name. */
private val month = DateTimeFormatter.ofPattern("LLLL yyyy", Locale.ENGLISH)

private val clock = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
private val clockShort = DateTimeFormatter.ofPattern("h:mm", Locale.ENGLISH)
private val half = DateTimeFormatter.ofPattern("a", Locale.ENGLISH)

/** The hours as the phone shows them: "6:00 PM", or "18:00" when it goes to 24. */
private class Hours(private val to24: Boolean) {
    fun full(t: LocalTime): String = if (to24) timeWordFor(t) else t.format(clock)

    /** Without its [half], when that is said apart. */
    fun short(t: LocalTime): String = if (to24) timeWordFor(t) else t.format(clockShort)

    fun half(t: LocalTime): String? = if (to24) null else t.format(half)

    /** A task's own time, which is kept as "6:00 PM". */
    fun said(time: String): String = clockLabel(time, to24)
}

private val LocalHours = compositionLocalOf { Hours(to24 = false) }

@Composable
private fun SectionTitle(title: String, detail: String = "", expanded: Boolean? = null, onToggle: () -> Unit = {}, counts: @Composable RowScope.() -> Unit = {}) {
    val modifier = if (expanded == null) Modifier else Modifier
        .clip(RoundedCornerShape(12.dp))
        .clickable(role = Role.Button, onClickLabel = if (expanded) "Collapse" else "Expand", onClick = onToggle)
        .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
        .heightIn(min = 48.dp)
    Row(
        modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 16.dp, bottom = 6.dp).semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, color = Ink.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        counts()
        Text(detail, color = Ink.Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (expanded != null) Icon(if (expanded) AppIcons.ChevronUp else AppIcons.ChevronDown, null, tint = Ink.Muted, modifier = Modifier.size(20.dp))
    }
}

/** How many of a kind there are, on a dot of its [colour] beside a title; read as "2 overdue". Of none there is no dot. */
@Composable
private fun CountDot(count: Int, what: String, colour: Color, ink: Color) {
    if (count == 0) return
    Box(
        Modifier.defaultMinSize(22.dp, 22.dp).background(colour, CircleShape).padding(horizontal = 6.dp).clearAndSetSemantics { text = AnnotatedString("$count $what") },
        contentAlignment = Alignment.Center,
    ) { Text("$count", color = ink, fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.sp, fontWeight = FontWeight.Bold) }
}

/** A conflict stays legible even when the task is outside the selection. */
@Composable
private fun Title(t: Task, dimmed: Boolean = false) = Text(
    t.title,
    color = when { t.done -> Ink.Faint; dimmed -> Ink.Muted; else -> Ink.Text },
    fontSize = 16.sp, lineHeight = 22.sp, fontWeight = if (dimmed) FontWeight.Normal else FontWeight.Medium,
    textDecoration = if (t.done) TextDecoration.LineThrough else null,
)

/** The project, the parent, the priority: what tells two tasks apart. The space is said by the shape of the box. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Where(t: Task, c: Space, state: TimelineUiState, dimmed: Boolean = false, extra: @Composable () -> Unit = {}) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        if (!dimmed && !t.done && t.prio < 4) Text(
            prioMarks(t.prio), color = Ink.Danger, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { contentDescription = prioLabel(t.prio) },
        )
        extra()
        // of the one chosen, it goes without saying
        t.projectId?.takeIf { it != state.project?.id }?.let(state.projectNames::get)?.let { p ->
            Text("#" + projectSlug(p), color = if (dimmed || t.done) Ink.Faint else c.ink, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (!dimmed) state.parentTitles[t.id]?.let { p -> Text("Part of “$p”", color = Ink.Muted, fontSize = 13.sp) }
    }
}

@Composable
private fun Meta(content: @Composable RowScope.() -> Unit) =
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp), content = content)

/** A task of the day with no time: why it is today (left behind, its deadline) and how long it takes. */
@Composable
private fun AnytimeRow(t: Task, c: Space, state: TimelineUiState, onOpen: () -> Unit, onToggle: () -> Unit) {
    val day = state.plan.day
    val hours = LocalHours.current
    Row(verticalAlignment = Alignment.Top) {
        TaskBox(t, c, onToggle)
        Column(Modifier.weight(1f).clickable(onClickLabel = "Open task", onClick = onOpen)) {
            Column(Modifier.padding(top = 13.dp, end = 8.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Title(t)
                Where(t, c, state) {
                    val left = t.day?.isBefore(day) == true
                    if (t.statusAt(state.now) == TaskStatus.InProgress) Text("In progress", color = Ink.Muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    when {
                        left -> Meta {
                            Icon(AppIcons.CalSmall, null, tint = Ink.Danger, modifier = Modifier.size(14.dp))
                            Text("Overdue · ${dateLabel(t.day)}", color = Ink.Danger, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                        t.day == null && t.deadline != null -> Meta {
                            val passed = t.deadline.isBefore(day)
                            val colour = if (passed) Ink.Danger else Ink.Muted
                            val at = if (t.deadlineTime.isEmpty()) "" else ", ${hours.said(t.deadlineTime)}"
                            Icon(AppIcons.Deadline, null, tint = colour, modifier = Modifier.size(14.dp))
                            Text(
                                if (passed) "Deadline passed · ${deadlineLabel(t.copy(deadlineTime = hours.said(t.deadlineTime)))}" else "Deadline today$at",
                                color = colour, fontSize = 13.sp, fontWeight = if (passed) FontWeight.Medium else FontWeight.Normal,
                            )
                        }
                    }
                    t.duration?.let { d ->
                        Meta {
                            Icon(AppIcons.Hourglass, null, tint = Ink.Muted, modifier = Modifier.size(14.dp))
                            Text(durationLabel(d.toMinutes().toInt()), color = Ink.Muted, fontSize = 13.sp)
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Ink.Line))
        }
    }
}

/** The line the tasks hang on, down the middle of the track; dashed through free time. [top]/[bottom]: where it stops. */
private fun Modifier.track(colour: Color, top: Boolean, bottom: Boolean, stopAt: Dp = 20.dp, dashed: Boolean = false) = drawBehind {
    val x = size.width / 2
    val from = if (top) stopAt.toPx() else 0f
    val to = if (bottom) stopAt.toPx().coerceAtMost(size.height) else size.height
    if (to > from) drawLine(
        colour, Offset(x, from), Offset(x, to), strokeWidth = 2.dp.toPx(),
        pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx())) else null,
    )
}

/** The minute it is now, if it is one of [item]'s and there is still something of it to do. */
private fun TimelineUiState.minuteIn(item: TimelineItem.Timed): Int? {
    val minute = now.hour * 60 + now.minute
    return minute.takeIf { plan.day == today && item.minutes != null && it >= item.startMinute && it < item.endMinute && !(item is TimelineItem.Block && item.task.done) }
}

/**
 * The stripes of each pill of the line, by its key: what it shares with one that goes on behind it, or that is being dragged
 * over it. One that goes on behind others leaves them to them, unless it begins with them or is the one chosen, in front of them.
 */
private fun stripesOf(shape: LineShape, drag: LineDrag, look: (TimelineItem.Timed) -> PillLook): Map<Any?, List<Stripes>> {
    val planned = shape.line.filterIsInstance<TimelineItem.Timed>()
    val live = planned.map(drag::live)
    val shared = sharedTime(live)
    return planned.indices.associate { i ->
        LineDrag.keyOf(planned[i]) to shared[live[i]].orEmpty().mapNotNull { both ->
            val other = planned[live.indexOf(both.with)]
            val lifted = drag.isLifted(planned[i]) || drag.isLifted(other)
            if (!lifted && !drag.isChosen(planned[i]) && shape.goesBehind(planned[i], other) && other.startMinute > planned[i].startMinute) null
            else Stripes(both.from, both.to, look(other), behind = !lifted && shape.goesBehind(other, planned[i]))
        }
    }.filterValues { it.isNotEmpty() }
}

/** The pill of [item], all in its row: a minute is as long as another. */
@Composable
private fun Pill(item: TimelineItem.Timed, look: PillLook, stripes: List<Stripes>, now: Int?, width: Dp, height: Dp, chosen: Boolean = false) = Box(
    Modifier.size(width, height).drawBehind {
        fun down(minute: Int) = size.height * (minute - item.startMinute) / (item.minutes ?: 1)
        val at = Rect(Offset.Zero, size)
        if (chosen) outline(at)
        pill(at, look, stripes, now?.let { down(it).coerceAtLeast(size.height * 0.08f) }, ::down)
        if (chosen) grip(at, look)
    },
)

/** The pill of [b], chosen, from its row down, over the others: there too it is taken to another time, and by its end. */
@Composable
private fun RestOfThePill(b: TimelineItem.Block, drag: LineDrag, shape: LineShape, onAction: (TimelineAction) -> Unit) {
    fun long() = (drag.scaleOf(shape).placeOf(b.endMinute) * drag.density - (drag.tops[LineDrag.keyOf(b)] ?: 0f)).coerceAtLeast(0f)
    val room = with(LocalDensity.current) { GripRoom.toPx() }
    Box(
        Modifier.layout { measurable, _ ->
            val all = measurable.measure(Constraints.fixed(TrackColumn.roundToPx(), (long() + room / 2).roundToInt()))
            // it takes no room in the row
            layout(0, 0) { all.place(TimeColumn.roundToPx(), 0) }
        }.grabs(drag, b, shape, { long() - room }, onAction).picks(drag, shape, b.task.id),
    )
}

/**
 * The time after the last of those that are at once, for the [ones] that go on: each has its end there, with its time, unless it
 * is held and its end with it. Their pills are taken there too.
 */
@Composable
private fun RoomAfter(
    ones: List<Pair<TimelineItem.Timed, Dp>>, bottom: Boolean, modifier: Modifier, drag: LineDrag, shape: LineShape, room: After, onAction: (TimelineAction) -> Unit,
    ink: (TimelineItem.Timed) -> Color,
) {
    val end = ones.last().second
    Box(modifier.fillMaxWidth().height(end + 12.dp)) {
        Box(Modifier.padding(start = TimeColumn).width(TrackColumn).fillMaxHeight().track(Ink.Line, top = true, bottom = bottom, stopAt = end)
            .lifts(drag, shape, room, onAction) { drag.takenAt(shape, drag.down(room, it.y)) }.picks(drag, shape, room))
        ones.filterNot { drag.isHeld(it.first) }.sortedByDescending { drag.isChosen(it.first) }.distinctBy { it.second }.forEach { (one, down) ->
            val chosen = drag.isChosen(one)
            Box(Modifier.width(TimeColumn).height(down), contentAlignment = Alignment.BottomEnd) { TimeLabel(one.end!!, if (chosen) ink(one) else Ink.Faint, strong = chosen) }
        }
    }
}

/** A time on the left: "9:00" with "AM" smaller under it, or "9:00" alone. */
@Composable
private fun TimeLabel(t: LocalTime, colour: Color, strong: Boolean) {
    val hours = LocalHours.current
    Column(horizontalAlignment = Alignment.End) {
        Text(hours.short(t), color = colour, fontSize = 14.sp, lineHeight = 16.sp, fontWeight = if (strong) FontWeight.Bold else FontWeight.Medium)
        hours.half(t)?.let { Text(it, color = colour.copy(alpha = 0.7f), fontSize = 10.sp, lineHeight = 12.sp) }
    }
}

/**
 * A task at its time: its box on the line and, when it takes some, a pill as long as it does under it, in its space's
 * colour, filling up while it goes on. Outside the selection it is thin and pale unless it conflicts, and has no box to
 * tick, only the shape of its space. The time it has in common with others is striped, and the pill of one that goes on
 * behind them is the page's to draw ([LineShape]). A tap opens it, or on pills that are at once it chooses one of them. Held
 * it is chosen ([LineDrag]): in front of the others, it is dragged to another time, and by the end of its pill to be longer
 * or shorter, and says what it becomes.
 */
@Composable
private fun BlockRow(
    planned: TimelineItem.Block, c: Space, state: TimelineUiState, top: Boolean, bottom: Boolean, shape: LineShape, stripes: List<Stripes>, drag: LineDrag, onAction: (TimelineAction) -> Unit,
    onOpen: () -> Unit, onToggle: () -> Unit,
) {
    val t = planned.task
    val b = drag.shown(planned)
    val held = drag.held == t.id
    val lifted = held && !drag.byItsEnd
    val chosen = drag.isChosen(planned)
    val takes = drag.takes(planned)
    val shared = shape.isShared(planned)
    val density = LocalDensity.current
    if (held) DisposableEffect(Unit) { onDispose { if (drag.held == t.id) drag.clear() } }
    val hours = LocalHours.current
    val dimmed = b.elsewhere && !b.overlaps
    val minutes = b.minutes
    // by its end it is as long as the finger says, and then as its time does
    val behind = shape.goesBehind(planned)
    val pill = if (behind) shape.ownPill(planned) else if (held && drag.byItsEnd) (pillOf(planned.minutes) + drag.stretched(t.id)).coerceAtLeast(MomentHeight) else pillOf(minutes)
    val nowMinute = state.minuteIn(b)
    Row(
        Modifier
            .graphicsLayer { translationY = if (lifted) drag.gone else 0f }
            .then(if (lifted) Modifier.shadow(8.dp, HeldShape).background(Ink.Elevated, HeldShape) else Modifier)
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .heightIn(min = pill + 12.dp)
            .clickable(onClickLabel = "Open task", onClick = onOpen)
            // on the pills it is the one under the finger that is taken, which may be another's
            .then(if (!takes && !shared) Modifier else Modifier.lifts(drag, shape, t.id, onAction) { at ->
                val onPill = with(density) { at.x >= TimeColumn.toPx() && at.x < (TimeColumn + TrackColumn).toPx() }
                (if (onPill) drag.takenAt(shape, drag.down(t.id, at.y)) else null) ?: planned.takeIf(drag::takes)
            })
            .then(if (!takes) Modifier else Modifier.semantics { customActions = nudges(planned, onAction); if (chosen) selected = true }),
    ) {
        Column(
            Modifier.width(TimeColumn).fillMaxHeight().padding(top = FirstLine - 8.dp, bottom = 12.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            TimeLabel(b.start, if (t.done || dimmed) Ink.Faint else if (lifted) c.ink else Ink.Text, strong = !dimmed)
            // the end, at the bottom of a pill long enough to hold both
            if (b.end != null && !behind && pill >= 72.dp) TimeLabel(b.end!!, if (chosen) c.ink else Ink.Faint, strong = chosen && !lifted)
        }
        Box(
            Modifier.width(TrackColumn).fillMaxHeight().then(if (lifted || shape.goesOnUnder(planned)) Modifier else Modifier.track(Ink.Line, top, bottom))
                .then(if (!chosen) Modifier else Modifier.grabs(drag, planned, shape, { if (behind) Float.MAX_VALUE else (pill - if (minutes == null) 6.dp else GripRoom).value * drag.density }, onAction))
                .then(if (!shared && drag.chosen == null) Modifier else Modifier.picks(drag, shape, t.id, onOpen)),
            contentAlignment = Alignment.TopCenter,
        ) {
            val width = if (dimmed) ElsewhereWidth else PillWidth
            val look = PillLook.of(c, faint = t.done || dimmed || nowMinute != null, thin = dimmed)
            if (minutes != null && (!behind || lifted)) Pill(b, look, stripes, nowMinute, width, pill, chosen && !lifted)
            // one with no length has a grip under it, to be given one
            else if (minutes == null && chosen && !lifted) Box(Modifier.size(width, pill).drawBehind { Rect(Offset.Zero, size).let { outline(it); grip(it.translate(0f, 17.dp.toPx()), look.copy(base = Ink.Surface)) } })
            val size = if (!b.elsewhere) 48.dp else if (dimmed) 14.dp else 24.dp
            Box(Modifier.offset(y = FirstLine - size / 2)) {
                if (b.elsewhere) SpaceMark(c, size, Modifier.alpha(if (dimmed) 0.6f else 1f).semantics { contentDescription = c.name }, filled = t.done)
                else TaskBox(t, c) {
                    val y = drag.down(t.id, with(density) { FirstLine.toPx() })
                    // with one chosen, the box of another is only its pill, and so is its own where they are at once
                    if (drag.isHolding) Unit
                    else if (drag.chosen == null || (drag.isChosen(planned) && drag.pillsAt(shape, y).count(drag::takes) < 2)) onToggle()
                    else drag.pick(shape, y)
                }
            }
        }
        Column(Modifier.weight(1f).padding(top = FirstLine - 11.dp, bottom = 16.dp, end = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Title(t, dimmed)
            b.end?.let {
                Text(
                    "${hours.short(b.start)} – ${hours.full(it)} · ${durationLabel(minutes!!)}", color = if (chosen) c.ink else if (dimmed) Ink.Faint else Ink.Muted,
                    fontSize = 13.sp, fontWeight = if (chosen) FontWeight.Bold else null,
                )
            }
            if (nowMinute != null) Text(
                "Now · ${durationLabel(b.endMinute - nowMinute)} left",
                color = if (dimmed) Ink.Faint else c.ink, fontSize = 13.sp, fontWeight = if (dimmed) FontWeight.Medium else FontWeight.Bold,
            )
            Where(t, c, state, dimmed) {
                if (b.overlaps) Meta {
                    Icon(AppIcons.Warning, null, tint = Ink.Danger, modifier = Modifier.size(14.dp))
                    Text("Overlaps", color = Ink.Danger, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

/** The colour of a calendar or an event, opaque; the calendar app's grey for one without. */
private fun eventColour(e: CalendarEvent): Color = if (e.color == 0) Color(0xFF9E9E9E) else Color(e.color).copy(alpha = 1f)

/** "Wed 25 Nov, 9:00 PM", or the time alone on [day]. */
private fun Hours.whenLabel(at: java.time.LocalDateTime, day: LocalDate): String =
    if (at.toLocalDate() == day) full(at.toLocalTime()) else "${dateLabel(at.toLocalDate())}, ${full(at.toLocalTime())}"

/**
 * An event of a calendar at its time: a pill as long as it lasts, ringed in the calendar's colour and pale inside, as
 * it is nothing to tick. A tap opens it in the calendar app.
 */
@Composable
private fun EventRow(
    item: TimelineItem.Event, state: TimelineUiState, top: Boolean, bottom: Boolean, shape: LineShape, stripes: List<Stripes>, drag: LineDrag, onAction: (TimelineAction) -> Unit, onOpen: () -> Unit,
) {
    val e = item.event
    val hours = LocalHours.current
    val colour = eventColour(e)
    val day = state.plan.day
    val minutes = item.minutes
    val behind = shape.goesBehind(item)
    val pill = shape.ownPill(item)
    val nowMinute = state.minuteIn(item)
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .heightIn(min = pill + 12.dp)
            .clickable(onClickLabel = "Open in the calendar", onClick = onOpen),
    ) {
        Column(
            Modifier.width(TimeColumn).fillMaxHeight().padding(top = FirstLine - 8.dp, bottom = 12.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            TimeLabel(item.start, Ink.Text, strong = true)
            if (item.end != null && !behind && pill >= 72.dp) TimeLabel(item.end!!, Ink.Faint, strong = false)
        }
        val place = LineDrag.keyOf(item)!!
        Box(
            Modifier.width(TrackColumn).fillMaxHeight().then(if (shape.goesOnUnder(item)) Modifier else Modifier.track(Ink.Line, top, bottom))
                // a task at once with it is taken and chosen there
                .then(if (!shape.isShared(item)) Modifier else Modifier.lifts(drag, shape, place, onAction) { drag.takenAt(shape, drag.down(place, it.y)) }.picks(drag, shape, place, onOpen)),
            contentAlignment = Alignment.TopCenter,
        ) {
            val look = PillLook.ofEvent(colour)
            if (!behind) Pill(item, look, stripes, nowMinute, PillWidth, pill)
            Box(Modifier.size(PillWidth), contentAlignment = Alignment.Center) {
                // over the stripes, on what the pill is made of
                if (stripes.isNotEmpty()) Box(Modifier.size(26.dp).background(look.base, CircleShape))
                Icon(AppIcons.CalSmall, null, tint = colour, modifier = Modifier.size(18.dp))
            }
        }
        Column(Modifier.weight(1f).padding(top = FirstLine - 11.dp, bottom = 16.dp, end = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(e.title.ifBlank { "(No title)" }, color = Ink.Text, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
            val span = when {
                // at the left already
                minutes == null -> null
                // all of it on this day: as a task's
                e.start.toLocalDate() == day && e.end.toLocalDate() == day ->
                    "${hours.short(item.start)} – ${hours.full(item.end!!)} · ${durationLabel(minutes)}"
                // it began before or goes on after: when, really
                else -> "${hours.whenLabel(e.start, day)} – ${hours.whenLabel(e.end, day)}"
            }
            if (span != null) Text(span, color = Ink.Muted, fontSize = 13.sp)
            if (nowMinute != null) Text("Now · ${durationLabel(item.endMinute - nowMinute)} left", color = Ink.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            EventWhere(e, colour, state)
        }
    }
}

/** The calendar an event is in, and where it is. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EventWhere(e: CalendarEvent, colour: Color, state: TimelineUiState) {
    FlowRow(Modifier.padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        state.calendarNames[e.calendar]?.let { name ->
            Meta {
                Box(Modifier.size(8.dp).background(colour, CircleShape))
                Text(name, color = Ink.Muted, fontSize = 13.sp)
            }
        }
        if (e.location.isNotBlank()) Meta {
            Icon(AppIcons.Place, null, tint = Ink.Muted, modifier = Modifier.size(14.dp))
            Text(e.location, color = Ink.Muted, fontSize = 13.sp, maxLines = 1)
        }
    }
}

/** An event that takes the whole [day]: a birthday, a holiday, a trip. A tap opens it in the calendar app. */
@Composable
private fun AllDayRow(e: CalendarEvent, day: LocalDate, state: TimelineUiState, onOpen: () -> Unit) {
    val colour = eventColour(e)
    val hours = LocalHours.current
    // the last day it takes: an all-day event ends at the start of the day after it
    val until = if (e.allDay) e.end.toLocalDate().minusDays(1) else e.end.toLocalDate()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClickLabel = "Open in the calendar", onClick = onOpen)
            .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.width(4.dp).height(36.dp).background(colour, RoundedCornerShape(2.dp)))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(e.title.ifBlank { "(No title)" }, color = Ink.Text, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
            val more = when {
                !e.allDay -> "${hours.whenLabel(e.start, day)} – ${hours.whenLabel(e.end, day)}"
                until.isAfter(day) -> "Until ${dateLabel(until)}"
                else -> null
            }
            val detail = listOfNotNull(state.calendarNames[e.calendar], more, e.location.ifBlank { null }).joinToString(" · ")
            if (detail.isNotEmpty()) Text(detail, color = Ink.Muted, fontSize = 13.sp, maxLines = 1)
        }
    }
}

/** Opens [event] in the phone's calendar app, at this time it happens; with none to open it, nothing happens. */
private fun openEvent(context: Context, event: CalendarEvent) {
    val zone = if (event.allDay) ZoneOffset.UTC else ZoneId.systemDefault()
    val intent = Intent(Intent.ACTION_VIEW, event.link.toUri())
        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, event.start.atZone(zone).toInstant().toEpochMilli())
        .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, event.end.atZone(zone).toInstant().toEpochMilli())
    runCatching { context.startActivity(intent) }
}

/** Free time between two tasks: a dashed stretch of the line, a little longer the more time there is. */
@Composable
private fun FreeRow(f: TimelineItem.Free) {
    val height = (f.minutes / 3f).dp.coerceIn(36.dp, 72.dp)
    Row(Modifier.fillMaxWidth().height(height), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.width(TimeColumn))
        Box(Modifier.width(TrackColumn).fillMaxHeight().track(Ink.Handle, top = false, bottom = false, dashed = true))
        Icon(AppIcons.Hourglass, null, tint = Ink.Faint, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        Text("${durationLabel(f.minutes)} free", color = Ink.Faint, fontSize = 13.sp)
    }
}

/** The time it is: a red line across the day, as on a calendar. */
@Composable
private fun NowRow(time: LocalTime, top: Boolean, bottom: Boolean) {
    val hours = LocalHours.current
    Row(
        Modifier.fillMaxWidth().height(32.dp).semantics { contentDescription = "Now, ${hours.full(time)}" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            hours.short(time), color = Ink.Danger, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.End, modifier = Modifier.width(TimeColumn),
        )
        Box(Modifier.width(TrackColumn).fillMaxHeight().track(Ink.Line, top, bottom, stopAt = 16.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(12.dp).background(Ink.Danger, CircleShape).border(2.dp, Ink.Surface, CircleShape))
        }
        Box(Modifier.weight(1f).height(2.dp).background(Ink.Danger, RoundedCornerShape(1.dp)))
    }
}
