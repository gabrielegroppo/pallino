package me.pallino.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.pallino.data.settings.TaskListLook
import me.pallino.logic.pool.PoolTime
import me.pallino.ui.pool.regionOf
import me.pallino.ui.theme.Ink
import kotlin.math.roundToInt

private val TaskListLook.label get() = when (this) {
    TaskListLook.Cards -> "Cards"
    TaskListLook.Sections -> "Sections"
    TaskListLook.Both -> "Both"
}

/** The look of the list of tasks: a slider with a stop for each, and a small list that shows it while the finger moves. Let go, and it is chosen. */
@Composable
internal fun TaskListLookCard(current: TaskListLook, onPick: (TaskListLook) -> Unit) {
    val looks = TaskListLook.entries
    var look by remember(current) { mutableStateOf(current) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Ink.Chip)
            .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column {
            Text("Task list", color = Ink.Text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(
                "Each task on a card, each section on a background of its own, or both: cards, with an outline around each section.",
                color = Ink.Muted, fontSize = 13.sp, lineHeight = 18.sp,
            )
        }
        SmallList(look)
        Column {
            Slider(
                value = look.ordinal.toFloat(),
                onValueChange = { look = looks[it.roundToInt()] },
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Task list"; stateDescription = look.label },
                valueRange = 0f..looks.lastIndex.toFloat(),
                steps = looks.size - 2,
                onValueChangeFinished = { if (look != current) onPick(look) },
                colors = SliderDefaults.colors(
                    thumbColor = Ink.Accent, activeTrackColor = Ink.Accent, activeTickColor = Ink.OnAccent, inactiveTrackColor = Ink.Handle, inactiveTickColor = Ink.Text,
                ),
            )
            // the names of the stops; a tap on one goes there, and TalkBack has the slider for it
            Row(Modifier.fillMaxWidth().clearAndSetSemantics {}) {
                looks.forEachIndexed { i, it ->
                    Text(
                        it.label, color = if (it == look) Ink.Text else Ink.Muted, fontSize = 14.sp, fontWeight = if (it == look) FontWeight.Bold else FontWeight.Medium, maxLines = 1,
                        textAlign = if (i == 0) TextAlign.Start else if (i == looks.lastIndex) TextAlign.End else TextAlign.Center,
                        modifier = Modifier.weight(1f).clickable(interactionSource = null, indication = null) { look = it; if (it != current) onPick(it) }.padding(horizontal = 2.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

/** Today and Tomorrow in [look], in small. */
@Composable
private fun SmallList(look: TaskListLook) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ink.Surface).padding(10.dp).clearAndSetSemantics {},
    verticalArrangement = Arrangement.spacedBy(6.dp),
) {
    SmallSection("Today", PoolTime.Today, look, listOf(0.7f, 0.5f))
    SmallSection("Tomorrow", PoolTime.Tomorrow, look, listOf(0.6f))
}

/** A section with a task for each of [titles], as long as that part of the row. */
@Composable
private fun SmallSection(name: String, time: PoolTime, look: TaskListLook, titles: List<Float>) {
    val region = regionOf(time, look = look)
    val shape = RoundedCornerShape(12.dp)
    val cards = look != TaskListLook.Sections
    val line = Ink.Outline.copy(alpha = 0.3f)
    Column(
        Modifier.fillMaxWidth().then(if (region == null) Modifier else if (region.filled) Modifier.clip(shape).background(region.color) else Modifier.border(1.dp, region.color, shape)).padding(5.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(name, color = Ink.Text, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp))
        titles.forEachIndexed { i, long ->
            Row(
                Modifier.fillMaxWidth().then(
                    if (cards) Modifier.clip(RoundedCornerShape(8.dp)).background(Ink.Card)
                    // the line takes no room: the list is as tall in every look, and the slider stays under the finger
                    else Modifier.drawBehind { if (i < titles.lastIndex) drawRect(line, Offset(6.dp.toPx(), size.height + 1.dp.toPx()), Size(size.width - 12.dp.toPx(), 1.dp.toPx())) }
                ).padding(6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.size(10.dp).border(1.5.dp, Ink.Muted, RoundedCornerShape(3.dp)))
                Box(Modifier.fillMaxWidth(long).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Ink.Text.copy(alpha = 0.35f)))
            }
        }
    }
}
