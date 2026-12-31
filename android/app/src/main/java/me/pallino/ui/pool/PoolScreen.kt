package me.pallino.ui.pool

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.pallino.data.NoteId
import me.pallino.data.Space
import me.pallino.data.SwipeAction
import me.pallino.data.Task
import me.pallino.data.TaskId
import me.pallino.logic.TaskFilters
import me.pallino.logic.firstDay
import me.pallino.logic.pool.PoolFinding
import me.pallino.logic.pool.PoolGroup
import me.pallino.logic.pool.PoolPlace
import me.pallino.logic.pool.PoolSection
import me.pallino.logic.pool.PoolTag
import me.pallino.logic.pool.PoolTime
import me.pallino.logic.pool.slug
import me.pallino.ui.AppIcons
import me.pallino.ui.DayPickerDialog
import me.pallino.ui.LocalToday
import me.pallino.ui.SwipeRow
import me.pallino.ui.Toaster
import me.pallino.ui.common.EmptyDesert
import me.pallino.ui.theme.Ink
import me.pallino.ui.theme.container
import me.pallino.ui.theme.ink
import me.pallino.ui.theme.main
import me.pallino.ui.ProfileButton
import kotlinx.coroutines.launch

/**
 * [addNow]: opened to write a task (the New task shortcut); [onWriting] says it is done.
 * [timeline] is the tasks seen by the days, and the notes are at their right; [onFocus] leaves only what can't wait.
 */
@Composable
fun PoolRoute(
    viewModel: PoolViewModel, notesModel: PoolNotesViewModel, toaster: Toaster, addNow: Boolean = false, onWriting: () -> Unit, onOpenTask: (TaskId) -> Unit, onOpenNote: (NoteId) -> Unit, onGo: (UserPlace) -> Unit, onFocus: () -> Unit,
    /** A note just made, to write in. */
    onWriteNote: (NoteId) -> Unit = onOpenNote,
    pages: PoolPages = rememberPoolPages(), timeline: @Composable (PoolBeside) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // the line looks for notes from any page, so they are followed here and not on theirs
    val notes by notesModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(state.place, state.tag) { notesModel.onAction(PoolNotesAction.Narrowed(state.place.space, state.tag?.projects?.mapTo(mutableSetOf()) { it.id })) }
    val reading = state.reading?.takeIf { it.findsNotes }
    LaunchedEffect(reading?.noteWords, reading?.projects) { notesModel.onAction(if (reading == null) PoolNotesAction.Left else PoolNotesAction.LookedFor(reading.noteWords, reading.projects)) }
    val scope = rememberCoroutineScope()
    var making by remember { mutableStateOf(false) }
    val onNewNote: () -> Unit = {
        if (!making) {
            making = true
            scope.launch {
                try {
                    // the last written is the first: seen there on the way back
                    viewModel.newNote()?.let { pages.notes.requestScrollToItem(0); onWriteNote(it) }
                } finally { making = false }
            }
        }
    }
    val spoken by viewModel.spoken.collectAsStateWithLifecycle()
    PoolScreen(state, spoken, notes, viewModel.draft, toaster, pages, addNow, onWriting, viewModel::onAction, onOpenTask, onGo, onFocus, timeline, onOpenNote, onNewNote) {
        PoolNotesRoute(notesModel, notes, state, pages.notes, onOpenNote, pages::toTasks, viewModel::onAction)
    }
}

/**
 * The tasks, in a list or by the days, with the notes at their right, and the bar under all of them: it stays where it is
 * from one to the other, with the space chosen on it, and its lens is the line that finds and writes. The user's page comes
 * over all of it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PoolScreen(
    state: PoolUiState, spoken: Spoken?, notesFound: PoolNotesUiState, draft: PoolDraft, toaster: Toaster, pages: PoolPages, addNow: Boolean, onWriting: () -> Unit, onAction: (PoolAction) -> Unit,
    onOpenTask: (TaskId) -> Unit, onGo: (UserPlace) -> Unit, onFocus: () -> Unit, timeline: @Composable (PoolBeside) -> Unit,
    onOpenNote: (NoteId) -> Unit, onNewNote: () -> Unit, notes: @Composable () -> Unit,
) {
    val today = LocalToday.current
    val hours24 = DateFormat.is24HourFormat(LocalContext.current)
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val pager = pages.pager
    val writing = draft.line.text.isNotBlank()
    // the line in place of the bar: opened by its lens, and as long as there are words on it
    var searching by rememberSaveable { mutableStateOf(false) }
    val looking = searching || writing
    var focusing by remember { mutableStateOf(false) }
    val leaveSearch = { searching = false; onAction(PoolAction.Cleared); focusManager.clearFocus() }
    val keyboardUp = WindowInsets.isImeVisible
    // on the page of notes the line only looks for what there is
    val finds = pager.currentPage == PoolPages.NOTES
    // another place is seen from its top; the same one, come back to, as it was left
    LaunchedEffect(state.isLoading, state.place) {
        if (state.isLoading) return@LaunchedEffect
        val before = pages.shown
        pages.shown = state.place
        if (before != null && before != state.place) pages.notes.scrollToItem(0)
        if (before != null && before != state.place && (state.place.space != null || before.space == null)) pages.list(state.place.space).scrollToItem(0)
    }
    val switch = remember { SpaceSwitch() }
    // the words go with it, and the line is there again only if some are left
    val add = { switch.close(); searching = false; draft.adding = true }
    var picking by remember { mutableStateOf<Pair<Task, SwipeAction>?>(null) }
    val voice = rememberPoolVoice(
        state.capture.speechLanguage, onProblem = { toaster.show(it) }, onHearing = { onAction(PoolAction.Hearing(it)) },
        onHeard = { onAction(PoolAction.Said(it)) },
    )
    val speaks = voice.on || spoken != null
    val toggle = taskToggle(state, onAction)
    if (addNow && !state.isLoading) LaunchedEffect(Unit) { add(); onWriting() }
    BackHandler(looking || pager.currentPage != PoolPages.TASKS || pages.onTimeline || !state.place.isAll) {
        if (looking) leaveSearch()
        else if (pager.currentPage != PoolPages.TASKS) scope.launch { pager.animateScrollToPage(PoolPages.TASKS) }
        else if (pages.onTimeline) pages.onTimeline = false
        else onAction(PoolAction.Went(state.place.out()))
    }
    // [section] is null for what is found, which can be of any day and from anywhere
    val row: @Composable (PoolUiState, Task, PoolSection?) -> Unit = { s, t, section ->
        s.spaces.firstOrNull { it.id == t.space }?.let { space ->
            val region = section?.let { s.regionOf(it) }
            val on = groundOf(region, last = section?.tasks?.last() == t)
            Box(Modifier.aroundTask(on, region)) {
                SwipeRow(SwipeAction.Off, if (t.done) SwipeAction.Off else s.swipeLeft, space.main, onSwipe = { a ->
                    when (a) {
                        SwipeAction.Complete -> toggle(t)
                        SwipeAction.Day, SwipeAction.Deadline -> picking = t to a
                        else -> onAction(PoolAction.Swiped(t.id, a))
                    }
                }, background = on.color(region), shape = on.shape) {
                    PoolRow(
                        t, space, time = if (t.done) "" else whenOf(t, today, hours24, withDay = section?.time != PoolTime.Today && section?.time != PoolTime.Tomorrow),
                        name = s.names[t.id].takeIf { s.tag == null || section == null }, progress = s.progress[t.id], onToggle = { toggle(t) },
                        onOpen = { focusManager.clearFocus(); onAction(PoolAction.Opened(t.id)) },
                        words = if (section == null) s.reading?.finding?.words.orEmpty() else emptyList(),
                        late = section != null && !t.done && t.firstDay()?.isBefore(today) == true, under = section?.group, on = on,
                    )
                }
            }
        }
    }
    val reading = state.reading
    // a project is a list of tasks: opened from the days, it is there that it shows. What was looked for is found
    fun opens(to: PoolPlace?) {
        if (to == null) return
        searching = false
        if (to.tag != null && !finds) pages.onTimeline = false
    }
    // the notes found are on their own page: a button goes there, and one there comes back
    val finding = reading?.finding?.takeIf { writing && !finds && !draft.adding }
    val onUser = { focusManager.clearFocus(); pages.onUser = true }
    val top: @Composable () -> Unit = {
        TimelineButton(pages.onTimeline) { pages.onTimeline = !pages.onTimeline }
        ProfileButton(state.initials, onUser, action = "Open", cloud = state.cloud)
    }
    // how much of the pages the line is over, which ends them; the bar floats over their last rows
    var line by remember { mutableIntStateOf(0) }
    var bar by remember { mutableIntStateOf(0) }
    val room = if (looking) 0.dp else with(LocalDensity.current) { bar.toDp() } + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val taken = { if (looking) line else 0 }
    CompositionLocalProvider(LocalBarRoom provides room) { Box(Modifier.fillMaxSize().background(Ink.Surface)) {
        // with the keyboard up a finger that slides is on the words: it changes no page
        HorizontalPager(pager, Modifier.fillMaxSize().covered(pages.onUser || finding != null || draft.adding || speaks), userScrollEnabled = !keyboardUp) { page ->
            when (page) {
                PoolPages.NOTES -> Box(Modifier.leaving(taken)) { notes() }
                // another space is the same page with other tasks, and the days are the same tasks: nothing moves
                else -> AnimatedContent(
                    state to pages.onTimeline, Modifier.leaving(taken), contentKey = { (s, byDays) -> if (byDays) DAYS else s.place.space }, label = "tasks",
                    transitionSpec = { fadeIn(tween(SWITCH)) togetherWith fadeOut(tween(SWITCH)) },
                ) { (s, byDays) ->
                    if (byDays) timeline(PoolBeside(state.place.space, state.tag?.projects?.mapTo(mutableSetOf()) { it.id }, top, { focusManager.clearFocus(); onAction(PoolAction.Opened(it)) }) { state.tag?.let { TagChip(it, state, onAction) } })
                    else if (!s.isLoading) PoolList(s, pages.list(s.place.space), row, top, onFocus, onAction)
                }
            }
        }
        Column(Modifier.fillMaxSize().covered(pages.onUser || draft.adding || speaks)) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (finding != null) Box(Modifier.fillMaxSize().background(Ink.Surface).statusBarsPadding()) {
                    Found(finding, state, if (reading.findsNotes) notesFound.found.orEmpty().size else 0, pages::toNotes, { row(state, it, null) }) { onAction(PoolAction.Went(it)); opens(it) }
                }
                if (!looking && !keyboardUp && !switch.open) NewButton(finds, Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 8.dp)) { if (finds) onNewNote() else add() }
                SpaceColumn(switch, state.spaces, goesTo(state, reading?.named, writing && !finds), none = if (writing && !finds) ANY_SPACE else ALL_SPACES) { pickSpace(it, if (finds) "" else draft.line.text, onAction) }
            }
            Column(Modifier.fillMaxWidth().onSizeChanged { line = it.height }.then(if (looking) Modifier.background(Ink.Surface) else Modifier.fadesUnderBar()).navigationBarsPadding().imePadding().onSizeChanged { if (!looking) bar = it.height }) {
                val places: @Composable () -> Unit = {
                    PoolNavBar(pager, onGo = { page ->
                        switch.close()
                        scope.launch {
                            if (page != pager.currentPage) pager.animateScrollToPage(page)
                            // the place one is in, from its beginning
                            else if (finds) pages.notes.animateScrollToItem(0)
                            else if (pages.onTimeline) pages.onTimeline = false
                            else pages.list(state.place.space).animateScrollToItem(0)
                        }
                    }) { switch.close(); searching = true; focusing = true }
                }
                if (looking) LaunchedEffect(focusing) { if (focusing) { focusing = false; focus.requestFocus() } }
                PoolLineBar(state, draft.line, finds, focus, switch, onTask = add, places.takeIf { !looking }, onClose = leaveSearch) { a ->
                    // nothing is added from the notes: what is pasted is looked for
                    if (finds && a is PoolAction.Written && '\n' in a.value.text) return@PoolLineBar onAction(PoolAction.Written(written(a.value.text.split('\n').filter { it.isNotBlank() }.joinToString(" "))))
                    if (a == PoolAction.Entered) opens(reading?.takeIf { it.text == draft.line.text }?.opens)
                    onAction(a)
                }
            }
        }
        NewTasks(state, spoken, draft, voice, writes = draft.adding && !state.isLoading, onAction = { a ->
            // the name of a place alone opens it
            if (a == PoolAction.Entered) reading?.takeIf { it.text == draft.line.text }?.opens?.let { draft.adding = false; opens(it) }
            // all that was said is added at once: the list shows it
            if (a == PoolAction.SpokenAdded) draft.adding = false
            onAction(a)
        }) { draft.adding = false }
        AnimatedVisibility(pages.onUser, enter = slideInHorizontally(tween(USER)) { it }, exit = slideOutHorizontally(tween(USER)) { it }) {
            PoolProfilePage(state, onGo) { pages.onUser = false }
        }
    } }
    BackHandler(switch.open) { switch.close() }
    BackHandler(pages.onUser) { pages.onUser = false }
    OpenedTask(state, draft.edit, onAction, onOpenTask, onOpenNote = onOpenNote)
    picking?.let { (t, what) ->
        val isDay = what == SwipeAction.Day
        DayPickerDialog(if (isDay) t.day else t.deadline, onPick = { onAction(PoolAction.DatePicked(t.id, it, isDay)) }, onDismiss = { picking = null })
    }
}

/** What the tasks are by the days, whatever space is chosen: there it is only narrowed. */
private const val DAYS = "days"

/** How long, in milliseconds, a space takes to be there: less than one waits for. */
private const val SWITCH = 80

/** And the user's page to come over the others, from the side of the picture it opens from. */
private const val USER = 200

/** Not read aloud nor found while it is [under] something else. */
internal fun Modifier.covered(under: Boolean) = if (under) clearAndSetSemantics {} else this

/** Leaves at its bottom the room [taken] by what is over it, read as it is laid out: a line growing redraws nothing else. */
private fun Modifier.leaving(taken: () -> Int) = layout { content, room ->
    val placed = content.measure(room.copy(minHeight = 0, maxHeight = (room.maxHeight - taken()).coerceAtLeast(0)))
    layout(room.maxWidth, room.maxHeight) { placed.place(0, 0) }
}

/** What [state] shows, all of it or a space's, with the ways to divide it at the top. */
@Composable
private fun PoolList(
    state: PoolUiState, list: LazyListState, row: @Composable (PoolUiState, Task, PoolSection) -> Unit, top: @Composable () -> Unit, onFocus: () -> Unit,
    onAction: (PoolAction) -> Unit,
) {
    val today = LocalToday.current
    val ahead = headRows(state)
    LaunchedEffect(state.added, state.sections) {
        val at = state.added?.let { rowOf(state, it, ahead) } ?: return@LaunchedEffect
        // over the rows the header and the section's name cover
        list.animateScrollToItem((at - 2).coerceAtLeast(0))
        onAction(PoolAction.AddedShown)
    }
    PullForFocus(onFocus, Modifier.fillMaxSize().spaceGlowAbove(state.space) {
        list.layoutInfo.visibleItemsInfo.firstOrNull()?.takeIf { it.index == 0 }?.let { list.firstVisibleItemScrollOffset / it.size.toFloat() } ?: 1f
    }.statusBarsPadding()) {
        LazyColumn(Modifier.fillMaxSize().background(Ink.Surface), list, contentPadding = PaddingValues(bottom = 72.dp + LocalBarRoom.current)) {
            item("top") {
                Column(Modifier.spaceGlow(state.space)) {
                    PageHead("Tasks", state.space, daySaid(state.today)) { top() }
                    if (!state.isNew) GroupingsRow(state, onAction)
                }
            }
            if (state.isNew) item("new") { NothingToDo(Modifier.fillParentMaxHeight(0.7f)) }
            else if (state.filters.any && state.sections.isEmpty()) item("clear") { NothingFiltered("No task is like that here.") { onAction(PoolAction.Filtered(TaskFilters())) } }
            else if (state.sections.all { it.isDone }) item("clear") { NothingToDo() }
            state.sections.forEachIndexed { i, s ->
                stickyHeader(s.key) {
                    SectionHead(s, state, Modifier.regionTitle(state.regionOf(s), list, s.key, state.sections.getOrNull(i + 1)?.key, folded = !state.shows(s)), onAction)
                }
                if (state.shows(s)) itemsIndexed(s.tasks, key = { _, t -> t.id.value }) { at, t ->
                    Box(Modifier.regionRow(state.regionOf(s), last = at == s.tasks.lastIndex)) { row(state, t, s) }
                }
            }
        }
        val stops = remember(state.sections, state.showDone, state.showLater, ahead, today) { railStops(state, ahead) }
        PoolRail(list, stops, Modifier.align(Alignment.CenterEnd).padding(bottom = LocalBarRoom.current))
    }
}

/** The space whose colour [s] has: a project's, when there are others to tell it from. */
private fun PoolUiState.spaceOf(s: PoolSection): Space? = (s.group as? PoolGroup.Of)?.tag?.let { spaceOf(it) }?.takeIf { spaces.size > 1 }

/** The colour of the title of [s]: red for what is late, a project in the colour of its space. */
private fun PoolUiState.inkOf(s: PoolSection): Color = if (s.time == PoolTime.Overdue) Ink.Danger else spaceOf(s)?.ink ?: Ink.Text

private fun PoolUiState.regionOf(s: PoolSection): Region? = regionOf(s.time, inkOf(s), spaceOf(s))

/** How many rows are over the first section. */
private fun headRows(state: PoolUiState): Int =
    // the top, then the picture that says there is nothing to do
    1 + (if (state.isNew || state.sections.all { it.isDone }) 1 else 0)

private fun shownRows(s: PoolSection, state: PoolUiState): Int = if (state.shows(s)) s.tasks.size else 0

/** The row of the list task [id] is on, or null when it isn't listed. */
private fun rowOf(state: PoolUiState, id: TaskId, ahead: Int): Int? {
    var row = ahead
    state.sections.forEach { s ->
        val i = s.tasks.indexOfFirst { it.id == id }
        if (i >= 0 && i < shownRows(s, state)) return row + 1 + i
        row += 1 + shownRows(s, state)
    }
    return null
}

private fun railStops(state: PoolUiState, ahead: Int): List<RailStop> {
    var row = ahead
    return state.sections.map { s -> RailStop(s.label(state.today), row, 1 + shownRows(s, state)).also { row += it.rows } }
}

/** What the list can be divided by, the one it is standing out; before them the project it is narrowed to, which a tap leaves. */
@Composable
private fun GroupingsRow(state: PoolUiState, onAction: (PoolAction) -> Unit) {
    var filtering by rememberSaveable { mutableStateOf(false) }
    ChipsRow(filtered = state.filters.any, onFilters = { filtering = true }) {
        state.tag?.let { t -> item("tag") { TagChip(t, state, onAction) } }
        items(state.groupings, key = { it.key }) { g ->
            val on = g == state.grouping
            Chip(g.label(), { onAction(PoolAction.GroupedBy(g)) }, background = if (on) Ink.Accent else Ink.Chip, ink = if (on) Ink.OnAccent else Ink.Text, said = "By ${g.label().lowercase()}", chosen = on)
        }
    }
    if (filtering) TaskFilterSheet(state, onAction) { filtering = false }
}

/** The chips over a list, which scroll, and at their right the way to its filters, under the user's picture. */
@Composable
internal fun ChipsRow(filtered: Boolean, onFilters: () -> Unit, chips: LazyListScope.() -> Unit) = Row(Modifier.fillMaxWidth().padding(end = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    LazyRow(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), content = chips)
    FilterButton(filtered, onFilters)
}

/** The project everything is narrowed to: a tap leaves it. */
@Composable
internal fun TagChip(tag: PoolTag, state: PoolUiState, onAction: (PoolAction) -> Unit, counted: Boolean = true) {
    val open = if (counted) tag.openIn(state.place.space) else 0
    val space = state.spaceOf(tag)
    Chip(
        "#" + tag.slug, { onAction(PoolAction.Went(state.place.copy(tag = null))) }, background = space?.container ?: Ink.NeutralContainer, ink = space?.ink ?: Ink.Text,
        count = open, said = "Only #${tag.slug}${if (counted) ", $open to do" else ""}. Show everything", end = AppIcons.Close,
    )
}

/** The one space [tag]'s tasks are in, whose colour it has; null when they are in several. */
internal fun PoolUiState.spaceOf(tag: PoolTag): Space? = tag.spaces.singleOrNull()?.let { id -> spaces.firstOrNull { it.id == id } }

/**
 * What the tasks of [s] have in common and how many they are. A project's shows only its tasks with a tap; the one of what
 * is done folds, and the one of what is later.
 */
@Composable
private fun SectionHead(s: PoolSection, state: PoolUiState, modifier: Modifier, onAction: (PoolAction) -> Unit) {
    val today = LocalToday.current
    val tag = (s.group as? PoolGroup.Of)?.tag
    val ink = state.inkOf(s)
    SectionLine(
        s.label(today), state.regionOf(s).titlePadding,
        modifier.then(if (s.folds) Modifier.clickable(role = Role.Button) { onAction(if (s.isDone) PoolAction.DoneShown else PoolAction.LaterShown) }.semantics { stateDescription = if (state.shows(s)) "Shown" else "Hidden" }
        else if (tag != null) Modifier.clickable(role = Role.Button, onClickLabel = "Show only its tasks") { onAction(PoolAction.Went(state.place.copy(tag = tag.key))) }
        else Modifier),
        ink, s.date(today), leads = if (tag != null) AppIcons.ChevronRight else if (!s.folds) null else if (state.shows(s)) AppIcons.ChevronUp else AppIcons.ChevronDown,
    ) { TasksLeft(s.tasks.size, if (ink == Ink.Text) Ink.Muted else ink, done = s.isDone) }
}

@Composable
internal fun Quiet(text: String) = Text(text, color = Ink.Muted, fontSize = 16.sp, modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 12.dp))

/** Nothing to do: a picture says it, with no words and nothing to tap. */
@Composable
private fun NothingToDo(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp), Alignment.Center) {
    EmptyDesert(Modifier.widthIn(max = 360.dp).fillMaxWidth())
}

/** What there is already like the line being written: places to open, and tasks. */
@Composable
private fun Found(
    f: PoolFinding, state: PoolUiState,
    /** How many notes have the same words, to look at on their page. */
    notes: Int, onNotes: () -> Unit,
    row: @Composable (Task) -> Unit, onGo: (PoolPlace) -> Unit,
) {
    val list = rememberLazyListState()
    // other words, another list: from its top
    LaunchedEffect(f.words, f.kind) { list.scrollToItem(0) }
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(top = 12.dp, bottom = 72.dp)) {
        items(f.spaces, key = { "space " + it.id.value }) { s ->
            PlaceRow({ SpaceMark(s, 26.dp) }, s.name, state.sections.sumOf { x -> if (x.isDone) 0 else x.tasks.count { it.space == s.id } }.takeIf { state.place.isAll }) { onGo(PoolPlace(s.id)) }
        }
        items(f.tags, key = { "tag " + it.key }) { t ->
            PlaceRow({ Text("#", color = Ink.Muted, fontSize = 24.sp, fontWeight = FontWeight.Bold) }, t.slug, t.openIn(null)) { onGo(PoolPlace(tag = t.key)) }
        }
        val todo = f.tasks.count { !it.done }
        val said = when (f.kind) {
            PoolFinding.Kind.Here -> listOfNotNull("$todo to do".takeIf { todo > 0 }, "${f.tasks.size - todo} done".takeIf { todo < f.tasks.size }).joinToString(", ")
            PoolFinding.Kind.Elsewhere -> "Not here, but elsewhere"
            PoolFinding.Kind.Near -> "Something like it is already here"
            PoolFinding.Kind.Nothing -> if (notes > 0 || f.words.isEmpty() || f.tags.isNotEmpty() || f.spaces.isNotEmpty()) null else "Nothing like it yet"
        }
        if (notes > 0) item("notes") { PlaceRow({ Icon(AppIcons.NoteDoc, null, tint = Ink.Muted, modifier = Modifier.size(24.dp)) }, "Look at " + notesSaid(notes), null, NoteShape, onNotes) }
        if (said != null) item("said") { FoundHead(said) }
        items(f.tasks, key = { it.id.value }) { row(it) }
    }
}

@Composable
internal fun FoundHead(text: String) = Text(
    text, color = Ink.Muted, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 6.dp).semantics { heading() },
)

@Composable
internal fun PlaceRow(mark: @Composable () -> Unit, name: String, open: Int?, shape: Shape = RoundedCornerShape(18.dp), onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp).clip(shape).background(Ink.Chip).clickable(role = Role.Button, onClickLabel = "Open", onClick = onClick)
            .heightIn(min = 56.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) { mark() }
        Text(name, color = Ink.Text, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (open != null) Text("$open to do", color = Ink.Muted, fontSize = 14.sp)
        Icon(AppIcons.ChevronRight, null, tint = Ink.Muted, modifier = Modifier.size(20.dp))
    }
}
