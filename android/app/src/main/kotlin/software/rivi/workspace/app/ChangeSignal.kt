package software.rivi.workspace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/**
 * Something changed that screens other than the one that changed it show: each of them reads itself again when
 * [version] moves ([ReloadOnChange]). One signal per kind of data, since one screen's change can show on several (the
 * create button makes what Mail, Calendar, Tasks and Drive list).
 */
class ChangeSignal private constructor() {
    var version: Int by mutableIntStateOf(0)
        private set

    fun bump() {
        version += 1
    }

    companion object {
        /** A message sent or a draft kept: Mail's lists. */
        val mail: ChangeSignal = ChangeSignal()

        /** An event or a task made: Calendar shows both, Tasks the tasks. */
        val planner: ChangeSignal = ChangeSignal()

        /**
         * A rename, a move, a trash, a new folder or an upload: every Drive listing, since the root and the folders on
         * the tab's back stack show one tree.
         */
        val drive: ChangeSignal = ChangeSignal()
    }
}

/**
 * Runs [reload] each time [signal] moves after this screen first showed. The version it last saw survives a tab switch
 * and a rotation, so a change made while the screen was away (an event made from Mail's tab) reloads it when it shows
 * again; its first showing does not, since the screen's own first load covers that.
 */
@Composable
fun ReloadOnChange(signal: ChangeSignal, reload: suspend () -> Unit) {
    var seen by rememberSaveable { mutableIntStateOf(signal.version) }
    val current by rememberUpdatedState(reload)
    val version = signal.version
    LaunchedEffect(version) {
        if (version != seen) {
            seen = version
            current()
        }
    }
}
