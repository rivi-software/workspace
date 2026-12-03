package software.rivi.workspace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/** How often a screen on show reads its data again. */
val RELOAD_INTERVAL: Duration = 60.seconds

/**
 * Keeps a screen's data as current as the console keeps its pages (`useRefresh`): [reload] runs each time the screen
 * comes back to the front after it first showed (the app back from the background, or the screen back from one pushed
 * over it), and once a minute while it is on show. What changed elsewhere (mail archived in the browser, a task done on
 * the Mac, new mail) then shows without a pull. The screen's own first load is its own; a screen in another tab is not
 * composed, so it waits until it shows again. Call it from the destination's composable, whose lifecycle is its back
 * stack entry's.
 */
@Composable
fun ReloadWhileOpen(reload: suspend () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val current by rememberUpdatedState(reload)
    // Saved with the destination: a navigation host composes only the screen on show, so the list a conversation was
    // pushed over is composed anew when it comes back, and a plain `remember` took that for its first showing.
    var shown by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (shown) current() else shown = true
            while (true) {
                delay(RELOAD_INTERVAL)
                current()
            }
        }
    }
}
