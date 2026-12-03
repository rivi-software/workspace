package software.rivi.workspace.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import software.rivi.workspace.design.WorkspaceTheme
import software.rivi.workspace.features.notifications.ReminderReceiver
import software.rivi.workspace.kit.notifications.NotificationRoute

/** The one activity: edge to edge, the workspace's theme, and the root. A tapped reminder's route reaches the tabs. */
class MainActivity : ComponentActivity() {
    private val app: AppModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Server.readLaunch(intent)
        // A recreated activity (a rotation) already followed the intent that launched it.
        if (savedInstanceState == null) follow(intent)
        setContent {
            WorkspaceTheme { WorkspaceRoot(app) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        Server.readLaunch(intent)
        follow(intent)
    }

    private fun follow(intent: Intent?) {
        val extras = intent?.extras ?: return
        val keys =
            extras.keySet()
                .filter { it.startsWith(ReminderReceiver.ROUTE_PREFIX) }
                .mapNotNull { key -> extras.getString(key)?.let { key.removePrefix(ReminderReceiver.ROUTE_PREFIX) to it } }
                .toMap()
        NotificationRoute.from(keys)?.let(app.notifications::open)
    }
}
