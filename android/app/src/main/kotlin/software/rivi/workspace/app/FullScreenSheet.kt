package software.rivi.workspace.app

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.CancellationException

/**
 * A screen that slides up over the tabs and covers them (the Assistant, Settings), the iPhone app's sheets as Android
 * draws a full-screen dialog. It lives in the activity's own window, so its Scaffold gets the system bars' insets and
 * the keyboard's as any screen does. Back closes it, and a predictive back gesture shrinks it as the finger moves. Its
 * content composes while it shows and leaves when it closes.
 */
@Composable
fun FullScreenSheet(visible: Boolean, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    var progress by remember { mutableFloatStateOf(0f) }
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically { it / 3 } + fadeIn(),
        exit = slideOutVertically { it / 3 } + fadeOut(),
    ) {
        PredictiveBackHandler(enabled = visible) { events ->
            try {
                events.collect { progress = it.progress }
                onDismiss()
            } catch (error: CancellationException) {
                progress = 0f
                throw error
            }
        }
        Surface(
            modifier =
                Modifier.fillMaxSize().graphicsLayer {
                    val scale = 1f - 0.1f * progress
                    scaleX = scale
                    scaleY = scale
                    translationY = size.height * 0.05f * progress
                },
            color = MaterialTheme.colorScheme.background,
        ) { content() }
    }
    LaunchedEffect(visible) { if (visible) progress = 0f }
}
