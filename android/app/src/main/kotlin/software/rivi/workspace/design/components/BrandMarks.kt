package software.rivi.workspace.design.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.sin
import kotlinx.coroutines.delay
import software.rivi.workspace.design.Theme

// RIVI's two marks drawn from their geometry (`@rivi/brand` and the app icon's drawing, `ios/icon/icon.svg`), never
// as images, so they follow the appearance and can move: Workspace's four module tiles with one lit, and the RIVI
// mark's five level bars with the middle one lit. One element lit in the signal green is the identity's grammar; the
// app spends it on what is live.

/** The tiles' top left corners on the mark's 40 grid: top left, top right, bottom left, bottom right. */
private val TILE_ORIGINS = listOf(Offset(9f, 9f), Offset(21.5f, 9f), Offset(9f, 21.5f), Offset(21.5f, 21.5f))

/**
 * Workspace's symbol: four module tiles, one lit, on the mark's ink tile ([tiled], as the app icon) or straight on the
 * page in its tones. [lit] is 0 top left, 1 top right, 2 bottom left, 3 bottom right, or null for none; [shown] is how
 * many tiles show, in reading order, for the entrance, and each one springs in as it comes.
 */
@Composable
fun WorkspaceSymbol(modifier: Modifier = Modifier, size: Dp = 40.dp, lit: Int? = 0, tiled: Boolean = true, shown: Int = 4) {
    val colors = Theme.colors
    val tile = colors.markTile
    val tileColors = (0 until 4).map { index ->
        val target = if (index == lit) (if (tiled) colors.markLit else colors.accent) else (if (tiled) colors.markInk else colors.markUnlit)
        animateColorAsState(target, tween(220), label = "tile").value
    }
    val progress = (0 until 4).map { index ->
        animateFloatAsState(
            if (index < shown) 1f else 0f,
            spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow),
            label = "shown",
        ).value
    }
    Canvas(modifier.size(size).clearAndSetSemantics {}) {
        // The tiled symbol is drawn on the 40 grid; the bare one on the 22 the modules span.
        val grid = if (tiled) 40f else 22f
        val inset = if (tiled) 0f else 9f
        val unit = this.size.minDimension / grid
        if (tiled) drawRoundRect(tile, cornerRadius = CornerRadius(9 * unit))
        TILE_ORIGINS.forEachIndexed { index, origin ->
            val shownBy = progress[index].coerceIn(0f, 1.2f)
            if (shownBy <= 0f) return@forEachIndexed
            val side = 9.5f * unit * (0.4f + 0.6f * shownBy)
            val center = Offset((origin.x - inset + 4.75f) * unit, (origin.y - inset + 4.75f) * unit)
            drawRoundRect(
                tileColors[index],
                topLeft = Offset(center.x - side / 2, center.y - side / 2),
                size = Size(side, side),
                cornerRadius = CornerRadius(3 * unit * side / (9.5f * unit)),
                alpha = shownBy.coerceAtMost(1f),
            )
        }
    }
}

/**
 * The symbol with its lit tile walking round the four, clockwise, while something loads. With animations off it stays
 * still and breathes instead. TalkBack reads "Loading".
 */
@Composable
fun WorkspaceLoader(modifier: Modifier = Modifier, size: Dp = 26.dp, tiled: Boolean = false) {
    val reduceMotion = rememberReduceMotion()
    val described = modifier.clearAndSetSemantics { contentDescription = "Loading" }
    if (reduceMotion) {
        val breath by rememberInfiniteTransition(label = "breath").animateFloat(
            initialValue = 1f,
            targetValue = 0.45f,
            animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
            label = "opacity",
        )
        WorkspaceSymbol(described.alpha(breath), size = size, lit = 0, tiled = tiled)
    } else {
        // Clockwise from the top left: 0, 1, 3, 2.
        val walk = remember { listOf(0, 1, 3, 2) }
        var step by remember { mutableIntStateOf(0) }
        LaunchedEffect(Unit) {
            while (true) {
                delay(320)
                step = (step + 1) % walk.size
            }
        }
        WorkspaceSymbol(described, size = size, lit = walk[step], tiled = tiled)
    }
}

/** The mark's bar heights on its 40 grid, left to right (`MARK_BARS`). */
private val BAR_HEIGHTS = floatArrayOf(8f, 18f, 26f, 16f, 8f)
private val BAR_SPEEDS = floatArrayOf(5.1f, 3.7f, 4.4f, 6.2f, 4.8f)
private const val PEAK = 2

/**
 * The RIVI mark's five bars as a level meter: still, they are the mark; [active], the meter of something at work (the
 * Assistant thinking), each bar swinging between a third and all of its height at its own pace, so it reads as a
 * signal rather than a wave. The middle bar is lit; [bars] colors the others.
 */
@Composable
fun SignalMeter(modifier: Modifier = Modifier, height: Dp = 20.dp, active: Boolean = true, bars: Color = Theme.colors.muted) {
    val accent = Theme.colors.accent
    val moving = active && !rememberReduceMotion()
    val time by produceState(0f, moving) {
        if (!moving) return@produceState
        val start = withFrameNanos { it }
        while (true) withFrameNanos { value = (it - start) / 1_000_000_000f }
    }
    // The bars span 24 units: five 3 wide, four gaps of 2.25.
    Canvas(modifier.size(width = height * (24f / 26f), height = height).clearAndSetSemantics {}) {
        val unit = this.size.height / 26f
        for (index in 0 until 5) {
            val level = if (moving) 0.35f + 0.65f * ((sin(time * BAR_SPEEDS[index] + index * 1.3f) + 1f) / 2f) else 1f
            val barHeight = BAR_HEIGHTS[index] * unit * level
            val width = 3f * unit
            drawRoundRect(
                if (index == PEAK) accent else bars,
                topLeft = Offset(index * 5.25f * unit, (this.size.height - barHeight) / 2),
                size = Size(width, barHeight),
                cornerRadius = CornerRadius(width / 2),
            )
        }
    }
}
