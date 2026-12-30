package me.pallino.ui.news

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.pallino.data.news.News
import me.pallino.data.news.Release
import me.pallino.logic.focus.Mood
import me.pallino.ui.AppIcons
import me.pallino.ui.Pill
import me.pallino.ui.common.PallinoMascot
import me.pallino.ui.theme.Ink
import me.pallino.ui.common.Mascot
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The icon of a part of the app, by the name `whats-new.md` calls it; null for one it doesn't know. */
internal fun iconOf(part: String): ImageVector? = when (part) {
    "Tasks" -> AppIcons.ListCheck
    "Add" -> AppIcons.Plus
    "Rambler" -> AppIcons.Rambler
    "Timeline" -> AppIcons.Timeline
    "Focus" -> AppIcons.Focus
    "Notes" -> AppIcons.NoteDoc
    "Search" -> AppIcons.Search
    "Spaces" -> AppIcons.Layers
    "Reminders" -> AppIcons.Bell
    "Widgets" -> AppIcons.Grid
    "Themes" -> AppIcons.Palette
    "AI" -> AppIcons.Sparkle
    "Pallino Cloud" -> AppIcons.Cloud
    "Connections" -> AppIcons.Plug
    "Profile" -> AppIcons.Person
    "Backup" -> AppIcons.History
    "Quick tour" -> AppIcons.Lightbulb
    "Fixes" -> AppIcons.Check
    else -> null
}

/**
 * What's new in this version ([current], for the one that isn't out yet), a part of the app at a time, each with its icon; the
 * versions before are under it, closed. It opens by itself after an update, and from where the version is said.
 */
@Composable
internal fun WhatsNewPage(releases: List<Release>, current: String, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val newest = releases.firstOrNull() ?: return
    // the parts come in one after the other, from the top
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    // a touch on it never reaches the page it covers
    Column(Modifier.fillMaxSize().background(Ink.Surface).pointerInput(Unit) { }) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            // the theme's one colour, at the top, as on Rambler's page
            Column(
                Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Ink.Glow.copy(alpha = 0.55f), Ink.Glow.copy(alpha = 0f)))).statusBarsPadding().padding(top = 32.dp, bottom = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PallinoMascot(Mood.Happy, Modifier.size(92.dp).background(Mascot.Night, CircleShape).padding(7.dp))
                Spacer(Modifier.height(16.dp))
                Text("What's new", color = Ink.Text, fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
                Text("Pallino ${newest.version ?: current}", color = Ink.Text, fontSize = 15.sp)
            }
            Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(26.dp)) {
                newest.news.forEachIndexed { i, news ->
                    AnimatedVisibility(shown, enter = fadeIn(tween(PART, i * NEXT)) + slideInVertically(tween(PART, i * NEXT)) { it / 4 }) { Part(news) }
                }
            }
            if (releases.size > 1) Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 16.dp)) {
                Text("Before", color = Ink.Muted, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.semantics { heading() })
                releases.drop(1).forEach { Earlier(it) }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Ink.Line))
        Pill(onClick = onClose, background = Ink.Accent, height = 52.dp, modifier = Modifier.navigationBarsPadding().padding(horizontal = 24.dp, vertical = 12.dp).fillMaxWidth()) {
            Spacer(Modifier.weight(1f))
            Text("Got it", color = Ink.OnAccent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
        }
    }
}

private val LineHeight = 22.sp

/** A part of the app: its icon, its name and what is new in it. */
@Composable
private fun Part(news: News) = Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    Box(Modifier.size(44.dp).background(Ink.NeutralContainer, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
        Icon(iconOf(news.part) ?: AppIcons.Sparkle, null, tint = Ink.Text, modifier = Modifier.size(23.dp))
    }
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.heightIn(min = 44.dp), contentAlignment = Alignment.CenterStart) {
            Text(news.part, color = Ink.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
        }
        news.lines.forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // in the middle of the first line, however large the letters are
                Box(Modifier.height(with(LocalDensity.current) { LineHeight.toDp() }), contentAlignment = Alignment.Center) { Box(Modifier.size(6.dp).background(Ink.Glow, CircleShape)) }
                Text(line, color = Ink.Text, fontSize = 15.sp, lineHeight = LineHeight, modifier = Modifier.weight(1f))
            }
        }
    }
}

private val day = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

/** A version before: its number and its day, and with a tap what was new then. */
@Composable
private fun Earlier(release: Release) {
    var open by rememberSaveable(release.version) { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = if (open) "Collapse" else "Expand") { open = !open }
            .semantics { stateDescription = if (open) "Expanded" else "Collapsed" }.heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(release.version.orEmpty(), color = Ink.Text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        Text(release.day?.format(day).orEmpty(), color = Ink.Muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Icon(if (open) AppIcons.ChevronUp else AppIcons.ChevronDown, null, tint = Ink.Muted, modifier = Modifier.size(20.dp))
    }
    AnimatedVisibility(open, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        Column(Modifier.padding(top = 8.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) { release.news.forEach { Part(it) } }
    }
}

/** What opens it, where the version is said. */
@Composable
internal fun WhatsNewButton(modifier: Modifier = Modifier, onClick: () -> Unit) = Pill(onClick = onClick, background = Ink.NeutralContainer, height = 48.dp, modifier = modifier) {
    Icon(AppIcons.Sparkle, null, tint = Ink.Text, modifier = Modifier.size(18.dp))
    Text("What's new", color = Ink.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 8.dp))
}

/** How long a part takes to come in, and how long after the one above, in milliseconds. */
private const val PART = 320
private const val NEXT = 70
