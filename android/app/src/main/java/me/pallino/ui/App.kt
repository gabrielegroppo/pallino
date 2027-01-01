package me.pallino.ui

import me.pallino.ui.pool.OpenedTask
import me.pallino.ui.pool.PoolAction
import me.pallino.ui.pool.PoolNotesViewModel
import me.pallino.ui.pool.PoolRoute
import me.pallino.ui.pool.PoolViewModel
import me.pallino.ui.pool.rememberPoolPages
import me.pallino.ui.notes.NoteRoute
import me.pallino.ui.notes.LocalNoteTasks
import me.pallino.ui.notes.NoteTasks
import me.pallino.ui.notes.NoteViewModel
import me.pallino.ui.focus.FocusRoute
import me.pallino.ui.focus.FocusViewModel
import me.pallino.ui.timeline.TimelineRoute
import me.pallino.ui.timeline.TimelineViewModel
import me.pallino.BuildConfig
import me.pallino.ui.account.AccountRoute
import me.pallino.ui.keys.ApiKeysRoute
import me.pallino.ui.keys.ApiKeysViewModel
import me.pallino.ui.account.AccountViewModel
import me.pallino.ui.profile.ProfileRoute
import me.pallino.ui.profile.ProfileViewModel
import me.pallino.ui.welcome.WelcomeRoute
import me.pallino.ui.welcome.WelcomeViewModel
import me.pallino.ui.welcome.QuickTour
import me.pallino.ui.spaces.SpaceConflictDialog
import me.pallino.ui.sharing.JoinSpaceRoute
import me.pallino.ui.notes.NoteHistoryViewModel
import me.pallino.ui.sharing.JoinSpaceViewModel
import me.pallino.ui.spaces.SpaceConflictViewModel
import me.pallino.ui.spaces.SpaceRoute
import me.pallino.ui.spaces.SpaceViewModel
import me.pallino.ui.tasks.TaskConflictAction
import me.pallino.ui.tasks.TaskConflictAsked
import me.pallino.ui.tasks.TaskConflictViewModel
import me.pallino.ui.tasks.TaskRoute
import me.pallino.ui.tasks.TaskViewModel
import me.pallino.ui.about.PallinoInfoSheet
import me.pallino.ui.news.NewsAction
import me.pallino.ui.news.NewsViewModel
import me.pallino.ui.news.WhatsNewPage
import me.pallino.ui.spaces.NEW_SPACE
import me.pallino.ui.spaces.SPACES_FULL
import me.pallino.ui.pool.UserPlace
import me.pallino.ui.spaces.SpacesAction
import me.pallino.ui.spaces.SpacesScreen
import me.pallino.ui.spaces.SpacesViewModel
import me.pallino.data.spaces.MAX_SPACES
import me.pallino.ui.theme.*
import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import java.time.LocalDate
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import me.pallino.PallinoApp
import me.pallino.data.Note
import me.pallino.data.TaskId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import me.pallino.ui.common.LocalMessages
import me.pallino.ui.common.CelebrationLayer
import me.pallino.ui.common.CelebrationStage
import me.pallino.ui.common.LocalCelebrationStage
import me.pallino.ui.common.Mascot
import me.pallino.ui.common.PallinoMascot
import me.pallino.logic.focus.Mood
import me.pallino.ui.notes.PictureFiles
import me.pallino.ui.notes.LocalPictureFiles

/** The pages: the pool holds the tasks, the days at their left and the notes at their right. */
enum class Screen { Pool, Spaces, Focus, Note, Task, Profile, Account, Space, Keys }

/**
 * Where a notification sends the app: a task's page (a reminder), Tasks (the morning), Focus's review (the evening). Or
 * another app: the page of a task it asks for (null for what is no task's id). Or a new task, ready to be written
 * ([me.pallino.NewTask]).
 */
sealed interface Open {
    data object App : Open
    data class Task(val id: TaskId) : Open
    data class TaskAsked(val id: TaskId?) : Open
    data object Tasks : Open
    data object Review : Open
    data object NewTask : Open
}

/** The app's screens. [open] is where a notification asks to go; [onOpened] says it has been done. */
@Composable
fun Pallino(open: Open? = null, onOpened: () -> Unit = {}) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { ProfilePhoto.load(context) }
    val container = remember { (context.applicationContext as PallinoApp).container }
    val appModel: AppViewModel = viewModel(factory = AppViewModel.factory(container))
    val app by appModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    // set before the screens below read it, so none draws with the old
    if (!app.isLoading) app.setAppearance()
    val focusModel: FocusViewModel = viewModel(factory = FocusViewModel.factory(container))
    val timelineModel: TimelineViewModel = viewModel(factory = TimelineViewModel.factory(container))
    val toaster = remember { Toaster() }
    val navigation = appModel.navigation
    var screen by navigation::screen
    var openNote by navigation::openNote
    var noteStartEditing by navigation::noteStartEditing
    var openTask by navigation::openTask
    val taskTrail = navigation.taskTrail
    var openSpace by navigation::openSpace
    val spacesModel: SpacesViewModel = viewModel(factory = SpacesViewModel.factory(container))
    val spaces by spacesModel.uiState.collectAsStateWithLifecycle()
    val poolModel: PoolViewModel = viewModel(factory = PoolViewModel.factory(container))
    val poolNotesModel: PoolNotesViewModel = viewModel(factory = PoolNotesViewModel.factory(container))
    val poolPages = rememberPoolPages()
    // the pool opened to add a task, on the sheet for it
    var addOnPool by rememberSaveable { mutableStateOf(false) }
    // Only a visit to Welcome offers the tour. The saved profile already distinguishes a fresh start
    // from a reopen or upgrade. A replay returns to Profile without changing the pool's page or draft.
    var tour by rememberSaveable { mutableStateOf(false) }

    val activity = LocalActivity.current
    fun taskBackStep() = if (navigation.backLeaves) activity?.finish() ?: Unit else navigation.backFromTask()

    fun openTaskFrom(from: Screen, id: TaskId) = navigation.showTask(from, id)

    // About, over the page it was opened from
    var about by rememberSaveable { mutableStateOf(false) }
    // What's new, over every page, from there or by itself after an update
    val newsModel: NewsViewModel = viewModel(factory = NewsViewModel.factory(container))
    val news by newsModel.uiState.collectAsStateWithLifecycle()
    if (about) PallinoInfoSheet(spaces.counts, onNews = { about = false; newsModel.onAction(NewsAction.Opened) }) { about = false }

    fun go(place: UserPlace) = when (place) {
        UserPlace.Spaces -> screen = Screen.Spaces
        UserPlace.Profile -> screen = Screen.Profile
        UserPlace.Connections -> screen = Screen.Keys
        UserPlace.About -> about = true
    }

    fun openSpaceSettings(id: me.pallino.data.SpaceId) {
        openSpace = id
        screen = Screen.Space
    }

    // every page is on the theme's grey up to the top: the icons of the system's bars are dark in the light theme
    val view = LocalView.current
    val dark = Appearance.dark
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            val bars = WindowCompat.getInsetsController(window, view)
            bars.isAppearanceLightStatusBars = !dark
            bars.isAppearanceLightNavigationBars = !dark
        }
    }

    // a reminder's notification was tapped: its task's page, with Back going to the pool
    // (named apart from openTask above: the same name hid it, and a tapped reminder never opened its task)
    var reviewNow by remember { mutableStateOf(false) }
    var launching by remember { mutableStateOf(true) }
    // the pool: the app opened after it was closed starts there, and Back ends there. Before what the app was opened for
    // (below), which may open another page
    LaunchedEffect(open, app.isLoading, app.hasUser) {
        if (app.isLoading) return@LaunchedEffect
        if (!app.hasUser) return@LaunchedEffect
        var notThere: String? = null
        if (open != null) {
            if (open != Open.App) tour = false
            when (open) {
                Open.App -> Unit
                Open.NewTask -> {
                    addOnPool = true
                    poolPages.toTasks()
                    screen = Screen.Pool
                }
                is Open.Task -> if (appModel.openTask(open.id)) openTaskFrom(Screen.Pool, open.id)
                is Open.TaskAsked -> {
                    notThere = appModel.findTask(open.id)
                    if (notThere == null) navigation.showTask(Screen.Pool, open.id!!, outside = true)
                }
                Open.Tasks -> {
                    poolPages.toTasks()
                    screen = Screen.Pool
                }
                Open.Review -> {
                    reviewNow = true
                    screen = Screen.Focus
                }
            }
        }
        // Subscribe only to the initial destination. Its StateFlow keeps this first result for the route,
        // including a genuinely empty list. Later navigation and refreshes never bring the mascot back.
        if (launching) {
            when (screen) {
                Screen.Pool -> poolModel.uiState.first { !it.isLoading }
                Screen.Focus -> focusModel.uiState.first { !it.isLoading }
                else -> Unit
            }
            launching = false
        }
        // on the page, not on the mascot, which would take it away with it
        notThere?.let { toaster.show(it) }
        if (open != null) onOpened()
    }

    // never over what a notification or the shortcut opened the app for: it waits for the next start
    val asked = remember { open != null && open != Open.App }
    LaunchedEffect(launching, app.hasUser, tour) { if (!launching && app.hasUser && !tour && !asked) newsModel.onAction(NewsAction.Started) }

    AskForReminders(app.needsNotifications && !tour, toaster)

    // two spaces the sync found with one name: wherever the user is, they decide
    val spaceConflicts: SpaceConflictViewModel = viewModel(factory = SpaceConflictViewModel.factory(container))
    val spaceConflict by spaceConflicts.uiState.collectAsStateWithLifecycle()
    if (app.hasUser) spaceConflict.conflict?.let { SpaceConflictDialog(it, spaceConflict.moves, spaceConflict.others, spaceConflict.canMerge, spaceConflicts::onAction) }

    // what two people did to the same task: here for its page and Profile too, asked below
    val taskConflicts: TaskConflictViewModel = viewModel(factory = TaskConflictViewModel.factory(container))
    val taskConflict by taskConflicts.uiState.collectAsStateWithLifecycle()

    // a note's earlier texts, from a server that keeps them
    val versionsFlow = remember(container) { container.noteVersions?.observeAvailable() ?: kotlinx.coroutines.flow.flowOf(false) }
    val versionsAvailable by versionsFlow.collectAsStateWithLifecycle(false)

    // the app opened with an invitation's link: wherever the user is, it asks whether to join
    val invite by container.openedInvite.collectAsStateWithLifecycle()
    if (app.hasUser && container.sharing != null) invite?.let { link ->
        JoinSpaceRoute(JoinSpaceViewModel.factory(container, link), "join-$link") { container.openedInvite.value = null }
    }

    // No name saved (first launch, or after Erase data): start over from the welcome screen.
    LaunchedEffect(app.isLoading, app.hasUser) {
        if (!app.isLoading && !app.hasUser) {
            tour = invite == null
            newsModel.onAction(NewsAction.Welcomed)
            screen = Screen.Pool
            taskTrail.clear()
        }
    }

    // Back ends on the pool, from where it leaves the app
    BackHandler(enabled = app.hasUser && screen != Screen.Pool) {
        when (screen) {
            Screen.Note -> navigation.backFromNote()
            Screen.Task -> taskBackStep()
            Screen.Space -> screen = Screen.Spaces
            Screen.Account -> screen = Screen.Profile
            else -> screen = Screen.Pool
        }
    }

    // the messages ViewModels post (with Undo, Open…): shown here, where they outlive the screen that posted them
    ShowMessages(container.messages, toaster)

    // the app's clock and day, for what the screens write or count from it
    val today by container.today.observeToday().collectAsStateWithLifecycle(LocalDate.now(container.clock))
    val pictureFiles = remember(container) { container.attachments?.let { PictureFiles(it::location, it::thumbnail) } }
    // where Focus's Pallino is, for the rockets of the tasks done
    val stage = remember { CelebrationStage() }
    // the tasks written in notes: drawn as they are, ticked or opened from there
    val tasksById by appModel.tasksById.collectAsStateWithLifecycle()
    val noteTasks = remember(tasksById, spaces.spaces) {
        NoteTasks(
            tasksById, toggle = { appModel.toggleTask(TaskId(it)) }, open = { id -> poolModel.onAction(PoolAction.Opened(TaskId(id))) },
            spaces = spaces.spaces.associate { it.space.id to it.space },
        )
    }
    CompositionLocalProvider(
        LocalNoteTasks provides noteTasks,
        LocalClock provides container.clock, LocalToday provides today, LocalMessages provides container.messages,
        LocalPictureFiles provides pictureFiles,
        LocalCelebrationStage provides stage,
    ) {
    Box(Modifier.fillMaxSize().background(Ink.Surface)) {
        if (app.isLoading || (launching && app.hasUser)) {
            Box(Modifier.fillMaxSize().background(Brand.Beige), contentAlignment = Alignment.Center) {
                PallinoMascot(
                    Mood.Calm,
                    Modifier.size(144.dp).background(Mascot.Night, CircleShape).padding(10.dp)
                        .semantics { contentDescription = "Loading Pallino" },
                )
            }
        } else if (!app.hasUser) {
            WelcomeRoute(WelcomeViewModel.factory(container, BuildConfig.CLOUD_URL), toaster)
        } else if (tour) {
            QuickTour { tour = false }
        } else Box(Modifier.fillMaxSize().covered(news.isOpen)) { ScreenSwitch(screen) { s ->
            when (s) {
                Screen.Pool -> PoolRoute(
                    poolModel, poolNotesModel, toaster, addNow = addOnPool, onWriting = { addOnPool = false },
                    onOpenTask = { openTaskFrom(Screen.Pool, it) }, onOpenNote = { navigation.showNote(it) }, onGo = ::go, onFocus = { screen = Screen.Focus },
                    onWriteNote = { navigation.showNote(it, edit = true) }, pages = poolPages,
                ) { beside ->
                    TimelineRoute(timelineModel, onOpenTask = beside.onOpen, beside = beside)
                }
                Screen.Spaces -> SpacesScreen(
                    spaces.spaces,
                    onBack = { screen = Screen.Pool },
                    onMove = { from, to -> spacesModel.onAction(SpacesAction.Moved(from, to)) },
                    onOpenSettings = { openSpaceSettings(it) },
                    onNewSpace = {
                        if (spaces.spaces.size >= MAX_SPACES) toaster.show(SPACES_FULL) else openSpaceSettings(NEW_SPACE)
                    },
                )
                Screen.Task -> TaskRoute(
                    factory = TaskViewModel.factory(container, openTask),
                    taskId = openTask,
                    onBack = ::taskBackStep,
                    onOpenTask = { id ->
                        taskTrail.add(openTask)
                        openTask = id
                    },
                    // for the app that opened it too: the way back from a deletion is on the page under this one
                    onGone = navigation::backFromTask,
                    conflict = taskConflict.of(openTask),
                    onConflict = { taskConflicts.onAction(TaskConflictAction.Asked(openTask)) },
                )
                Screen.Profile -> ProfileRoute(
                    factory = ProfileViewModel.factory(container, BuildConfig.CLOUD_URL),
                    toaster = toaster,
                    // no link yet: the dialog asks for one
                    onJoinSpace = { container.openedInvite.value = "" },
                    onBack = { screen = Screen.Pool },
                    onOpenAccount = { screen = Screen.Account },
                    onTour = { tour = true },
                    onNews = { newsModel.onAction(NewsAction.Opened) },
                    conflicts = taskConflict.all.size,
                    onConflicts = { taskConflicts.onAction(TaskConflictAction.Asked()) },
                )
                Screen.Account -> AccountRoute(
                    factory = AccountViewModel.factory(container),
                    onBack = { screen = Screen.Profile },
                )
                Screen.Keys -> ApiKeysRoute(
                    factory = ApiKeysViewModel.factory(container),
                    onBack = { screen = Screen.Pool },
                )
                Screen.Space -> SpaceRoute(
                    factory = SpaceViewModel.factory(container, openSpace), spaceId = openSpace,
                    onBack = { screen = Screen.Spaces },
                    onCreated = { openSpace = it },
                )
                Screen.Focus -> FocusRoute(
                    viewModel = focusModel,
                    startReview = reviewNow,
                    onReviewStarted = { reviewNow = false },
                    onOpenTask = { openTaskFrom(Screen.Focus, it) },
                    onExit = { screen = Screen.Pool },
                )
                Screen.Note -> NoteRoute(
                    factory = NoteViewModel.factory(container, openNote, isNew = noteStartEditing),
                    noteId = openNote,
                    toaster = toaster,
                    history = if (versionsAvailable) NoteHistoryViewModel.factory(container, openNote) else null,
                    onBack = navigation::backFromNote,
                    initialEditing = noteStartEditing,
                    openedTask = { takeOff ->
                        val pool by poolModel.uiState.collectAsStateWithLifecycle()
                        OpenedTask(pool, poolModel.draft.edit, poolModel::onAction, onDetails = { openTaskFrom(Screen.Note, it) }, takeOff)
                    },
                )
            }
        } }

        AnimatedVisibility(news.isOpen, enter = fadeIn(), exit = fadeOut()) { WhatsNewPage(news.releases, appVersion()) { newsModel.onAction(NewsAction.Closed) } }

        val free = app.hasUser && !launching && !tour && spaceConflict.conflict == null
        TaskConflictAsked(taskConflict, free, taskConflicts::onAction) { id ->
            when {
                screen != Screen.Task -> openTaskFrom(screen, id)
                openTask != id -> { taskTrail.add(openTask); openTask = id }
            }
        }

        // confetti and rockets for the tasks done, over every screen and under the toast with its Undo
        CelebrationLayer(container.celebrations, stage)

        // on Focus it goes at the bottom: at the top it would cover Pallino's face; on the pool, by the
        // line it is about, unless the next task is being written there or on its sheet
        val low = screen == Screen.Focus || (screen == Screen.Pool && poolModel.draft.line.text.isBlank() && !poolModel.draft.adding)
        Toasts(toaster, low, Modifier.align(if (low) Alignment.BottomCenter else Alignment.TopCenter))
    }
    }
}

/**
 * Every screen comes in the same way: a fade, and only that. Screens take the whole window, so their size
 * isn't animated: a page with nothing to show yet (Profile before its data) would shrink the one going away.
 */
@Composable
internal fun <S> ScreenSwitch(screen: S, content: @Composable (S) -> Unit) = AnimatedContent(
    targetState = screen,
    transitionSpec = { fadeIn() togetherWith fadeOut() using null },
    label = "screen",
) { content(it) }

/** Under a page that covers it whole ([on]): drawn, for when that goes away, and nothing for who listens to the screen. */
private fun Modifier.covered(on: Boolean) = if (on) clearAndSetSemantics { } else this
