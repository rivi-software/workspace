package software.rivi.workspace.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import software.rivi.workspace.features.assistant.AssistantRootScreen
import software.rivi.workspace.features.calendar.CalendarRoot
import software.rivi.workspace.features.calendar.calendarGraph
import software.rivi.workspace.features.drive.DriveRoot
import software.rivi.workspace.features.drive.driveGraph
import software.rivi.workspace.features.mail.MailRoot
import software.rivi.workspace.features.mail.mailGraph
import software.rivi.workspace.features.mail.openMailThread
import software.rivi.workspace.features.settings.SettingsScreen
import software.rivi.workspace.features.tasks.TasksRoot
import software.rivi.workspace.features.tasks.tasksGraph
import software.rivi.workspace.kit.notifications.NotificationRoute

/**
 * The tabs: a Material navigation bar of four, each tab with a back stack of its own (its own `NavHostController`)
 * that a switch to another tab keeps, with what its screens remembered; the inbox's unread count on Mail. Tapping the
 * tab on show goes back to its root. Each feature adds its destinations to its tab's graph (`mailGraph` and its
 * siblings). The Assistant and Settings cover the tabs full screen; what the create button asks for opens over
 * whichever tab is on show ([CreateFlows]). A tapped notification selects its tab.
 */
@Composable
fun MainScreen(app: AppModel) {
    val state = rememberSaveable(saver = MainScreenState.Saver) { MainScreenState() }
    val create = rememberSaveable(saver = CreateCenterSaver) { CreateCenter() }
    val mailNav = rememberNavController()
    val driveNav = rememberNavController()
    val calendarNav = rememberNavController()
    val tasksNav = rememberNavController()
    val navs = mapOf(AppTab.Mail to mailNav, AppTab.Drive to driveNav, AppTab.Calendar to calendarNav, AppTab.Tasks to tasksNav)
    val tabStates = rememberSaveableStateHolder()

    val route = app.notifications.route
    LaunchedEffect(route) {
        when (route) {
            is NotificationRoute.Mail -> {
                state.select(AppTab.Mail)
                state.closeOverlay()
                mailNav.openMailThread(route.threadId)
                app.notifications.consumeRoute()
            }
            // Calendar's root takes the route from here and opens the event.
            is NotificationRoute.Event -> {
                state.select(AppTab.Calendar)
                state.closeOverlay()
            }
            is NotificationRoute.Tasks -> {
                state.select(AppTab.Tasks)
                state.closeOverlay()
                app.notifications.consumeRoute()
            }
            null -> Unit
        }
    }

    // Back from another tab's root goes to Mail first, as with any app's tabs, rather than out of the app. Composed
    // before the tabs' navigation hosts, so a pushed screen's own back comes first.
    BackHandler(enabled = state.tab != AppTab.Mail && state.overlay == null) { state.select(AppTab.Mail) }

    CompositionLocalProvider(LocalMainScreen provides state, LocalCreateCenter provides create) {
        Box(Modifier.fillMaxSize()) {
            val covered = state.overlay != null
            Scaffold(
                // Under an overlay the tabs are hidden from TalkBack, which would otherwise read through it.
                modifier = if (covered) Modifier.clearAndSetSemantics {} else Modifier,
                contentWindowInsets = WindowInsets(0),
                bottomBar = { TabBar(app, state, navs) },
            ) { padding ->
                Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                    val tab = state.tab
                    tabStates.SaveableStateProvider(tab.name) {
                        CompositionLocalProvider(LocalAppTab provides tab) {
                            TabContent(tab, navs.getValue(tab))
                        }
                    }
                }
            }
            FullScreenSheet(visible = state.overlay == Overlay.Assistant && app.assistantEnabled, onDismiss = state::closeOverlay) {
                AssistantRootScreen(onClose = state::closeOverlay)
            }
            FullScreenSheet(visible = state.overlay == Overlay.Settings, onDismiss = state::closeOverlay) {
                SettingsScreen(onClose = state::closeOverlay)
            }
        }
        CreateFlows(create, app)
    }
}

/** One tab's own navigation host, with the destinations its feature registers. */
@Composable
private fun TabContent(tab: AppTab, nav: NavHostController) {
    when (tab) {
        AppTab.Mail -> NavHost(nav, startDestination = MailRoot) { mailGraph(nav) }
        AppTab.Drive -> NavHost(nav, startDestination = DriveRoot) { driveGraph(nav) }
        AppTab.Calendar -> NavHost(nav, startDestination = CalendarRoot) { calendarGraph(nav) }
        AppTab.Tasks -> NavHost(nav, startDestination = TasksRoot) { tasksGraph(nav) }
    }
}

@Composable
private fun TabBar(app: AppModel, state: MainScreenState, navs: Map<AppTab, NavHostController>) {
    NavigationBar {
        AppTab.entries.forEach { tab ->
            val selected = state.tab == tab
            val unread = if (tab == AppTab.Mail) app.inboxUnread else 0
            NavigationBarItem(
                selected = selected,
                onClick = {
                    if (selected) {
                        // The tab on show again: back to its root.
                        navs.getValue(tab).let { it.popBackStack(it.graph.startDestinationId, inclusive = false) }
                    } else {
                        state.select(tab)
                    }
                },
                icon = {
                    BadgedBox(
                        badge = {
                            if (unread > 0) {
                                Badge { Text(if (unread > 999) "999+" else unread.toString()) }
                            }
                        },
                    ) {
                        Icon(if (selected) tab.selectedIcon else tab.icon, contentDescription = null)
                    }
                },
                // One line at the largest font sizes too: "Calendar" broke over two and pushed the bar out of line.
                label = { Text(tab.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = if (unread > 0) Modifier.semantics { contentDescription = "${tab.title}, $unread unread" } else Modifier,
            )
        }
    }
}
