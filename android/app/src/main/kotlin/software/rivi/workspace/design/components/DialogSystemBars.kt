package software.rivi.workspace.design.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import software.rivi.workspace.design.Theme

/**
 * A full-screen dialog draws under the status bar in a window of its own, whose bars start with light icons: on the
 * light reading they vanish into the background. Call it first inside the dialog's content, so the bars read as the
 * activity's do and the window dims nothing behind it.
 */
@Composable
fun DialogSystemBars() {
    val view = LocalView.current
    val dark = Theme.colors.dark
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        window.setDimAmount(0f)
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
}
