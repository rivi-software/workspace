package software.rivi.workspace.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp

/**
 * The console's tokens (`app/app.css`) as colors, the same values as the iPhone app's `Theme`. Text and fills read a
 * semantic token, never a raw hue. Type is the system's.
 */
@Immutable
data class WorkspaceColors(
    /** RIVI green: the deep green on light surfaces, the signal green on dark ones. */
    val accent: Color,
    val canvas: Color,
    val sidebar: Color,
    val elevated: Color,
    val selected: Color,
    val border: Color,
    val foreground: Color,
    val muted: Color,
    val subtle: Color,
    val faint: Color,
    val accentSoft: Color,
    val amber: Color,
    val amberSoft: Color,
    val red: Color,
    val redSoft: Color,
    val star: Color,
    /** Text and symbols on the accent fill: white on the deep green, ink on the signal green. */
    val onAccent: Color,
    /** The RIVI mark's tile: ink in the light reading, near white in the dark one. */
    val markTile: Color,
    /** What sits on the mark's tile: paper on the ink tile, ink on the paper one. */
    val markInk: Color,
    /** The mark's lit element: the signal green on ink, the cue green on paper. */
    val markLit: Color,
    /** An element of the mark that is not lit, drawn on the page rather than on its tile. */
    val markUnlit: Color,
    val dark: Boolean,
)

private val Light = WorkspaceColors(
    accent = Color(0xFF0A7F43),
    canvas = Color(0xFFFCFCFC),
    sidebar = Color(0xFFF7F7F8),
    elevated = Color(0xFFFFFFFF),
    selected = Color(0xFFEBF3EF),
    border = Color(0xFFE6E6E9),
    foreground = Color(0xFF1F2023),
    muted = Color(0xFF5F636C),
    subtle = Color(0xFF6F737C),
    faint = Color(0xFFB4B7BE),
    accentSoft = Color(0xFFE7FBF1),
    amber = Color(0xFFD9800C),
    amberSoft = Color(0xFFFBEFDC),
    red = Color(0xFFD8453D),
    redSoft = Color(0xFFFBE6E4),
    star = Color(0xFFE2A416),
    onAccent = Color(0xFFFFFFFF),
    markTile = Color(0xFF15171A),
    markInk = Color(0xFFF5F6F7),
    markLit = Color(0xFF3BE08A),
    markUnlit = Color(0xFFD4D4D9),
    dark = false,
)

private val Dark = WorkspaceColors(
    accent = Color(0xFF3BE08A),
    canvas = Color(0xFF191A1B),
    sidebar = Color(0xFF141516),
    elevated = Color(0xFF222326),
    selected = Color(0xFF1C2A24),
    border = Color(0xFF292A2F),
    foreground = Color(0xFFE6E7EA),
    muted = Color(0xFF9A9EA7),
    subtle = Color(0xFF868A94),
    faint = Color(0xFF4D5058),
    accentSoft = Color(0xFF1E362B),
    amber = Color(0xFFF2A33A),
    amberSoft = Color(0xFF3A2A12),
    red = Color(0xFFEB5757),
    redSoft = Color(0xFF3C1F1F),
    star = Color(0xFFF2C14E),
    onAccent = Color(0xFF08090A),
    markTile = Color(0xFFF7F8F8),
    markInk = Color(0xFF08090A),
    markLit = Color(0xFF0E9F55),
    markUnlit = Color(0xFF37393F),
    dark = true,
)

val LocalWorkspaceColors = staticCompositionLocalOf { Light }

/** The app's tokens for the appearance on show: `Theme.colors.muted`, `Theme.label("green")`. */
object Theme {
    val colors: WorkspaceColors
        @Composable @ReadOnlyComposable get() = LocalWorkspaceColors.current

    /** The brand's signal green, as on the mark's peak and the dark accent. */
    val signal = Color(0xFF3BE08A)
    val ink = Color(0xFF1F2023)

    /**
     * The corner of a tile as a share of its side: the mark's 9 on its 40 grid. Tiles that echo the mark (a file's
     * kind, the symbol) round their corners by it.
     */
    const val TILE_CORNER_RATIO = 9f / 40f

    fun tileCorner(side: Dp): Dp = side * TILE_CORNER_RATIO

    /** A label's text color, by the color's wire name (`LabelColor.raw`); an unknown one reads as gray. */
    @Composable
    @ReadOnlyComposable
    fun label(color: String): Color {
        val pair = LABEL[color] ?: LABEL.getValue("gray")
        return if (colors.dark) pair.second else pair.first
    }

    /** The soft fill behind a label's text. */
    @Composable
    @ReadOnlyComposable
    fun labelSoft(color: String): Color {
        val pair = LABEL_SOFT[color] ?: LABEL_SOFT.getValue("gray")
        return if (colors.dark) pair.second else pair.first
    }

    private val LABEL = mapOf(
        "gray" to (Color(0xFF5F636C) to Color(0xFFA3A7B0)),
        "red" to (Color(0xFFD8453D) to Color(0xFFEB5757)),
        "orange" to (Color(0xFFD9661A) to Color(0xFFF08A4B)),
        "amber" to (Color(0xFFC27A0A) to Color(0xFFF2A33A)),
        "green" to (Color(0xFF0A7F43) to Color(0xFF3BE08A)),
        "teal" to (Color(0xFF0F8F85) to Color(0xFF2FC4B6)),
        "blue" to (Color(0xFF2F6FD1) to Color(0xFF6AA6F5)),
        "violet" to (Color(0xFF7C4FE0) to Color(0xFFA98CF8)),
        "pink" to (Color(0xFFC9378F) to Color(0xFFEF7FC5)),
    )

    private val LABEL_SOFT = mapOf(
        "gray" to (Color(0xFFEEF0F3) to Color(0xFF2A2C31)),
        "red" to (Color(0xFFFBE6E4) to Color(0xFF3C1F1F)),
        "orange" to (Color(0xFFFDEADC) to Color(0xFF3A2515)),
        "amber" to (Color(0xFFFBEFDC) to Color(0xFF3A2A12)),
        "green" to (Color(0xFFE7FBF1) to Color(0xFF1E362B)),
        "teal" to (Color(0xFFDCF3F1) to Color(0xFF163230)),
        "blue" to (Color(0xFFE4EEFB) to Color(0xFF1A2A40)),
        "violet" to (Color(0xFFEFE8FE) to Color(0xFF2A2140)),
        "pink" to (Color(0xFFFBE4F2) to Color(0xFF3A1E30)),
    )
}

/**
 * The workspace's own colors laid over Material 3, in the light or the dark reading. Dynamic color stays off, so the
 * workspace looks like itself on every phone.
 */
@Composable
fun WorkspaceTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (dark) Dark else Light

    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = colors.accent,
        onPrimary = colors.onAccent,
        primaryContainer = colors.accentSoft,
        // The snackbar's action sits on the inverse surface: the other reading's green, never Material's purple.
        inversePrimary = (if (dark) Light else Dark).accent,
        onPrimaryContainer = colors.foreground,
        secondary = colors.accent,
        onSecondary = colors.onAccent,
        secondaryContainer = colors.selected,
        onSecondaryContainer = colors.foreground,
        tertiary = colors.amber,
        tertiaryContainer = colors.amberSoft,
        onTertiaryContainer = colors.foreground,
        background = colors.canvas,
        onBackground = colors.foreground,
        surface = colors.canvas,
        onSurface = colors.foreground,
        surfaceVariant = colors.sidebar,
        onSurfaceVariant = colors.muted,
        surfaceContainerLowest = colors.canvas,
        surfaceContainerLow = colors.sidebar,
        surfaceContainer = colors.sidebar,
        surfaceContainerHigh = colors.elevated,
        surfaceContainerHighest = colors.elevated,
        surfaceTint = colors.canvas,
        outline = colors.faint,
        outlineVariant = colors.border,
        error = colors.red,
        errorContainer = colors.redSoft,
        onErrorContainer = colors.foreground,
    )

    CompositionLocalProvider(LocalWorkspaceColors provides colors) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
