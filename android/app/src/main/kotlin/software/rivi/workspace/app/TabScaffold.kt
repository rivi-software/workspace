package software.rivi.workspace.app

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import software.rivi.workspace.design.Theme
import software.rivi.workspace.design.components.AvatarView
import software.rivi.workspace.design.components.SignalMeter

/**
 * A tab's root screen: the top bar every tab carries (the Assistant at the left, hidden while the workspace's AI is
 * off; the screen's own [actions]; the avatar that opens Settings at the right), the create button floating at the
 * bottom right, and the content. The tab's bottom bar sits below it, outside, so the content's padding already clears
 * it. Pass a [scrollBehavior] (`TopAppBarDefaults.pinnedScrollBehavior()`) for the bar to tint as the list scrolls
 * under it. A screen that needs a bar of its own (a search mode) builds it from [AssistantButton], [AccountButton] and
 * [CreateButton].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TabScaffold(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    scrollBehavior: TopAppBarScrollBehavior? = null,
    bottomBar: @Composable () -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = { CreateButton() },
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        modifier = if (scrollBehavior != null) modifier.nestedScroll(scrollBehavior.nestedScrollConnection) else modifier,
        topBar = {
            TopAppBar(
                title = title,
                navigationIcon = { AssistantButton() },
                actions = {
                    actions()
                    AccountButton()
                },
                scrollBehavior = scrollBehavior,
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
            )
        },
        bottomBar = bottomBar,
        snackbarHost = snackbarHost,
        floatingActionButton = floatingActionButton,
        containerColor = MaterialTheme.colorScheme.background,
        content = content,
    )
}

/**
 * The Assistant's entry, whose face is the RIVI mark's bars: it opens the Assistant full screen over whichever tab is
 * on show. Nothing while the workspace's AI is off (`AI_FEATURES`), as the console hides its module.
 */
@Composable
fun AssistantButton() {
    val app = LocalAppModel.current
    if (!app.assistantEnabled) return
    val main = LocalMainScreen.current
    IconButton(onClick = { main.openAssistant() }, modifier = Modifier.semantics { contentDescription = "Assistant" }) {
        SignalMeter(height = 17.dp, active = false, bars = Theme.colors.foreground)
    }
}

/** The person's avatar, which opens Settings. */
@Composable
fun AccountButton() {
    val app = LocalAppModel.current
    val main = LocalMainScreen.current
    IconButton(
        onClick = { main.openSettings() },
        modifier = Modifier.semantics { contentDescription = "Account and settings" },
    ) {
        AvatarView(app.me?.user?.name ?: "?", size = 30.dp, described = false)
    }
}
