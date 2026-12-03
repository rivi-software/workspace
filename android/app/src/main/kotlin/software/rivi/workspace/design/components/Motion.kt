package software.rivi.workspace.design.components

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * Whether the person turned animations off (Developer options or Accessibility, "Remove animations"): the animator
 * scale is then zero. Android's counterpart of Reduce Motion; the marks stay still or breathe instead of moving.
 */
@Composable
fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}
