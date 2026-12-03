package software.rivi.workspace.features.calendar

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import software.rivi.workspace.design.Theme
import software.rivi.workspace.design.components.rememberReduceMotion
import software.rivi.workspace.kit.models.DayKey

/** The largest font scale the grid follows: seven columns of fixed cells hold no larger type, the agenda carries it. */
private const val GRID_FONT_SCALE_CAP = 1.3f

/**
 * A month as seven columns from the locale's first weekday: today lit in the accent, the selected day filled, a dot
 * under a day with something on it. The arrows or a horizontal swipe move a month.
 */
@Composable
fun CalendarMonthGrid(
    month: PlannerMonth,
    selectedDay: DayKey,
    items: Map<DayKey, PlannerDayItems>,
    format: PlannerFormat,
    onSelect: (DayKey) -> Unit,
    onMove: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val move by rememberUpdatedState(onMove)
    val reduceMotion = rememberReduceMotion()
    val swipe = with(density) { 40.dp.toPx() }
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(GRID_FONT_SCALE_CAP))) {
        Column(
            modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp)
                .pointerInput(Unit) {
                    var travelled = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { travelled = 0f },
                        onDragEnd = { if (abs(travelled) > swipe) move(if (travelled < 0) 1 else -1) },
                        onHorizontalDrag = { _, amount -> travelled += amount },
                    )
                },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onMove(-1) }) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Previous month")
                }
                Text(
                    format.monthTitle(month),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier =
                        Modifier.weight(1f).semantics {
                            heading()
                            liveRegion = LiveRegionMode.Polite
                        },
                )
                IconButton(onClick = { onMove(1) }) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Next month")
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp).clearAndSetSemantics {}) {
                PlannerDay.weekdays(format.firstWeekday).forEach { weekday ->
                    Text(
                        format.weekday(weekday).uppercase(format.locale),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Theme.colors.subtle,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            AnimatedContent(
                targetState = month,
                transitionSpec = { slide(if (targetState.key > initialState.key) 1 else -1, reduceMotion) },
                label = "month",
            ) { shown ->
                MonthDays(shown, selectedDay, items, format, onSelect)
            }
        }
    }
}

private fun slide(direction: Int, reduceMotion: Boolean): ContentTransform {
    if (reduceMotion) return EnterTransition.None togetherWith ExitTransition.None
    return (slideInHorizontally { it * direction / 3 } + fadeIn()) togetherWith (slideOutHorizontally { -it * direction / 3 } + fadeOut())
}

@Composable
private fun MonthDays(
    month: PlannerMonth,
    selectedDay: DayKey,
    items: Map<DayKey, PlannerDayItems>,
    format: PlannerFormat,
    onSelect: (DayKey) -> Unit,
) {
    val today = format.today
    val blanks = month.leadingBlanks(format.firstWeekday)
    val cells = blanks + month.dayCount
    val weeks = (cells + 6) / 7
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for (week in 0 until weeks) {
            Row(Modifier.fillMaxWidth()) {
                for (column in 0 until 7) {
                    val number = week * 7 + column - blanks + 1
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        if (number in 1..month.dayCount) {
                            val day = month.day(number)
                            DayCell(
                                number = number,
                                isToday = day == today,
                                isSelected = day == selectedDay,
                                count = items[day]?.count ?: 0,
                                label = format.longLabel(day),
                                onClick = { onSelect(day) },
                            )
                        } else {
                            Box(Modifier.height(CELL_HEIGHT))
                        }
                    }
                }
            }
        }
    }
}

private val CELL_HEIGHT = 50.dp

/** One day of the grid: a whole 48dp target, its number in a disc, a dot when something is on it. */
@Composable
private fun DayCell(number: Int, isToday: Boolean, isSelected: Boolean, count: Int, label: String, onClick: () -> Unit) {
    val numberColor =
        when {
            isSelected -> Theme.colors.onAccent
            isToday -> Theme.colors.accent
            else -> Theme.colors.foreground
        }
    val state =
        when (count) {
            0 -> if (isToday) "Today, nothing planned" else "Nothing planned"
            1 -> if (isToday) "Today, 1 item" else "1 item"
            else -> if (isToday) "Today, $count items" else "$count items"
        }
    Column(
        Modifier
            .fillMaxWidth()
            .height(CELL_HEIGHT)
            .clickable(onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = label
                stateDescription = state
                selected = isSelected
                role = Role.Button
                onClick { onClick(); true }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val disc =
            when {
                isSelected -> Modifier.background(Theme.colors.accent, CircleShape)
                isToday -> Modifier.background(Theme.colors.accentSoft, CircleShape).border(1.5.dp, Theme.colors.accent, CircleShape)
                else -> Modifier
            }
        Box(Modifier.size(36.dp).then(disc), contentAlignment = Alignment.Center) {
            Text(
                "$number",
                style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = if (isToday || isSelected) FontWeight.SemiBold else FontWeight.Normal,
                color = numberColor,
                maxLines = 1,
            )
        }
        Box(
            Modifier
                .padding(top = 3.dp)
                .size(5.dp)
                .background(if (count > 0) Theme.colors.accent else Color.Transparent, CircleShape),
        )
    }
}
