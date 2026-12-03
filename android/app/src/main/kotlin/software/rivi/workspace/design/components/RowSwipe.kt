package software.rivi.workspace.design.components

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SwipeToDismissBoxDefaults
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/**
 * The swipe state of a row in a lazy list, kept only while the row is composed. `rememberSwipeToDismissBoxState` saves
 * it, and a lazy list keeps what its rows saved by their keys: a row swiped away (to the trash) and brought back (Undo)
 * came back already swiped and ran its action again.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberRowSwipeState(): SwipeToDismissBoxState {
    val threshold = SwipeToDismissBoxDefaults.positionalThreshold
    return remember { SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled, threshold) }
}
