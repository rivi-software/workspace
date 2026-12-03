package software.rivi.workspace.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import software.rivi.workspace.design.components.ErrorBanner
import software.rivi.workspace.design.components.WorkspaceLoader
import software.rivi.workspace.features.signin.SignInScreen

/**
 * Loading, the sign-in screen, or the tabs, by the app's state, with the app model and its client in the composition.
 * Back in the front from the background, the counts are read again and the reminders planned afresh.
 */
@Composable
fun WorkspaceRoot(app: AppModel) {
    // The first start is the launch, which `AppModel` handles; each one after is a return from the background.
    val started = remember { BooleanArray(1) }
    LifecycleStartEffect(app) {
        if (started[0]) app.cameForward() else started[0] = true
        onStopOrDispose {}
    }
    CompositionLocalProvider(LocalAppModel provides app, LocalWorkspaceClient provides app.client) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val screen =
                when (app.state) {
                    AppState.Loading -> 0
                    AppState.SignedOut -> 1
                    is AppState.SignedIn -> 2
                }
            AnimatedContent(screen, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "root") { shown ->
                when (shown) {
                    0 -> LoadingScreen(app)
                    1 -> SignInScreen()
                    else -> MainScreen(app)
                }
            }
        }
    }
}

/** The first `/me` on its way, with its error and a way out when it fails. */
@Composable
private fun LoadingScreen(app: AppModel) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        val error = app.loadError
        if (error != null) {
            ErrorBanner(error, retry = { app.reloadMe() })
            TextButton(onClick = { app.signOutInBackground() }) { Text("Sign out") }
        } else {
            WorkspaceLoader(size = 30.dp)
        }
    }
}
