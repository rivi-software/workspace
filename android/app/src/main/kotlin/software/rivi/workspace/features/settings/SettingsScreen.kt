package software.rivi.workspace.features.settings

import android.content.ActivityNotFoundException
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import software.rivi.workspace.BuildConfig
import software.rivi.workspace.app.LocalAppModel
import software.rivi.workspace.design.Theme
import software.rivi.workspace.design.components.AvatarView
import software.rivi.workspace.features.notifications.NotificationSettingsSection
import software.rivi.workspace.kit.models.Me
import software.rivi.workspace.kit.models.Role

/**
 * The account screen: who is signed in, on which workspace, the notifications, where the rest of the settings live,
 * the app's version, and sign out.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onClose: () -> Unit) {
    val app = LocalAppModel.current
    val context = LocalContext.current
    var confirmingSignOut by rememberSaveable { mutableStateOf(false) }
    var signingOut by rememberSaveable { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, contentDescription = "Close") }
                },
                scrollBehavior = scrollBehavior,
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
            app.me?.let { Header(it) }
            SettingsSection("Workspace") {
                SettingsValueRow("Workspace", app.me?.appName ?: app.host)
                SettingsValueRow("Address", app.host)
            }
            NotificationSettingsSection()
            SettingsSection(
                "Connections",
                footer = {
                    Text(
                        "Passkeys, sessions and mail settings are in the workspace's Settings. To use another " +
                            "workspace, sign out and enter its address.",
                    )
                },
            ) {
                SettingsActionRow(
                    "Open the workspace",
                    onClick = {
                        try {
                            CustomTabsIntent.Builder().build().launchUrl(context, app.client.server.toString().toUri())
                        } catch (_: ActivityNotFoundException) {
                            // No browser on the phone: nothing to open it in.
                        }
                    },
                    icon = Icons.AutoMirrored.Outlined.OpenInNew,
                )
            }
            SettingsSection("About") {
                SettingsValueRow("App", "RIVI Workspace for Android")
                SettingsValueRow("Version", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            }
            SettingsSection(null) {
                SettingsActionRow(
                    if (signingOut) "Signing out" else "Sign out",
                    onClick = { confirmingSignOut = true },
                    icon = Icons.AutoMirrored.Outlined.Logout,
                    color = Theme.colors.red,
                    enabled = !signingOut,
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (confirmingSignOut) {
        AlertDialog(
            onDismissRequest = { confirmingSignOut = false },
            title = { Text("Sign out of RIVI Workspace?") },
            text = { Text("Your mail and files stay in the workspace. Sign in again any time.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmingSignOut = false
                        signingOut = true
                        // In the app's scope, so closing this screen cannot stop a sign-out halfway; the tabs and
                        // this screen go once it is done.
                        app.signOutInBackground()
                    },
                ) { Text("Sign out", color = Theme.colors.red) }
            },
            dismissButton = { TextButton(onClick = { confirmingSignOut = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Header(me: Me) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 16.dp)
            .clearAndSetSemantics { contentDescription = "${me.user.name}, ${me.user.email}, ${roleName(me.user.role)}" },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AvatarView(me.user.name, size = 72.dp, described = false)
        Text(
            me.user.name,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Text(me.user.email, style = MaterialTheme.typography.bodyMedium, color = Theme.colors.muted, textAlign = TextAlign.Center)
        Text(
            roleName(me.user.role),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = Theme.colors.accent,
            modifier = Modifier.background(Theme.colors.accentSoft, CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/** "Admin", "Member", or a newer workspace's role as it comes, capitalized. */
fun roleName(role: Role): String =
    when (role) {
        Role.Admin -> "Admin"
        Role.Member -> "Member"
        else -> role.raw.replaceFirstChar { it.uppercase() }
    }
