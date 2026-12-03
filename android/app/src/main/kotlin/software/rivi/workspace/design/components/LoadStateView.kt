package software.rivi.workspace.design.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Renders a [LoadState]: the loader, the content, or an error banner with the stale content under it when there is
 * some. The content fills what is left, so a list under the banner scrolls on its own.
 */
@Composable
fun <T> LoadStateView(
    state: LoadState<T>,
    modifier: Modifier = Modifier,
    retry: (suspend () -> Unit)? = null,
    content: @Composable (T) -> Unit,
) {
    when (state) {
        LoadState.Idle, LoadState.Loading ->
            Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { WorkspaceLoader() }
        is LoadState.Loaded -> Box(modifier.fillMaxSize()) { content(state.data) }
        is LoadState.Failed ->
            Column(modifier.fillMaxSize()) {
                ErrorBanner(
                    state.message,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    retry = retry,
                )
                val previous = state.previous
                if (previous != null) {
                    Box(Modifier.weight(1f)) { content(previous) }
                }
            }
    }
}

/** The loader alone as a row, for a screen whose list stays up around its loading data (Calendar's grid). */
@Composable
fun LoadingRow(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
        WorkspaceLoader(size = 22.dp)
    }
}
