package software.rivi.workspace.features.signin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import software.rivi.workspace.app.LocalAppModel
import software.rivi.workspace.app.Server
import software.rivi.workspace.design.Theme
import software.rivi.workspace.design.components.ErrorBanner
import software.rivi.workspace.design.components.PrimaryActionButton
import software.rivi.workspace.design.components.WorkspaceLoader
import software.rivi.workspace.design.components.WorkspaceSymbol
import software.rivi.workspace.design.components.rememberReduceMotion

/**
 * The whole screen before sign-in: Workspace's symbol, the name, and the form. The symbol's tiles come in one by one
 * and the first lights; while a step is on its way, the lit tile walks round the four.
 */
@Composable
fun SignInScreen() {
    val app = LocalAppModel.current
    val context = LocalContext.current
    val model: SignInModel = viewModel { SignInModel(Server.suggestion(context), Server.allowsLocalHttp) }
    val focus = LocalFocusManager.current
    val notice = app.signedOutNotice
    LaunchedEffect(notice) {
        if (notice != null) {
            model.showNotice(notice)
            app.noticeShown()
        }
    }
    val submit = {
        focus.clearFocus()
        model.submit(app::signedIn)
    }

    Box(
        Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(56.dp))
            Symbol(model.busy)
            Text(
                model.workspaceName ?: "Workspace",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 28.dp).semantics { heading() },
            )
            Text(
                if (model.challenge == null) {
                    "Sign in with the address of your workspace and your own."
                } else {
                    "Enter the code from your authenticator app."
                },
                style = MaterialTheme.typography.bodyLarge,
                color = Theme.colors.muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp, start = 8.dp, end = 8.dp),
            )
            Spacer(Modifier.height(32.dp))
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (model.challenge == null) {
                    CredentialFields(model, onSubmit = submit)
                } else {
                    CodeFields(model, onSubmit = submit)
                }
                model.error?.let { ErrorBanner(it) }
                PrimaryActionButton(
                    text = if (model.busy) "Signing in" else if (model.challenge == null) "Sign in" else "Confirm",
                    onClick = submit,
                    enabled = model.canSubmit,
                    busy = model.busy,
                    modifier = Modifier.padding(top = 4.dp),
                )
                if (model.challenge != null) {
                    TextButton(
                        onClick = model::startOver,
                        enabled = !model.busy,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    ) { Text("Use another account") }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** The tiles one by one, then the light; all at once with animations off. */
@Composable
private fun Symbol(busy: Boolean) {
    val reduceMotion = rememberReduceMotion()
    var shown by rememberSaveable { mutableIntStateOf(if (reduceMotion) 4 else 0) }
    var lit by rememberSaveable { mutableStateOf(reduceMotion) }
    LaunchedEffect(Unit) {
        if (shown >= 4) {
            lit = true
            return@LaunchedEffect
        }
        for (tile in 1..4) {
            delay(if (tile == 1) 120 else 70)
            shown = tile
        }
        delay(220)
        lit = true
    }
    val size = 88.dp
    val shadow =
        if (Theme.colors.dark) {
            Modifier
        } else {
            Modifier.shadow(18.dp, RoundedCornerShape(Theme.tileCorner(size)), spotColor = Color.Black.copy(alpha = 0.35f))
        }
    if (busy) {
        WorkspaceLoader(shadow, size = size, tiled = true)
    } else {
        WorkspaceSymbol(shadow, size = size, lit = if (lit) 0 else null, shown = shown)
    }
}
