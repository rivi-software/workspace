package software.rivi.workspace.features.calendar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import software.rivi.workspace.app.ChangeSignal
import software.rivi.workspace.app.LocalAppModel
import software.rivi.workspace.app.LocalCreateCenter
import software.rivi.workspace.app.LocalWorkspaceClient
import software.rivi.workspace.app.ReloadOnChange
import software.rivi.workspace.app.ReloadWhileOpen
import software.rivi.workspace.app.TabScaffold
import software.rivi.workspace.design.components.ErrorBanner
import software.rivi.workspace.design.components.LoadState
import software.rivi.workspace.design.components.LoadingRow
import software.rivi.workspace.kit.notifications.NotificationRoute

/** The Calendar tab's start destination. */
@Serializable
data object CalendarRoot

/** An event, as it happens on [day]; [start] (ISO 8601) picks the occurrence of a repeat. */
@Serializable
data class CalendarEventRoute(val id: String, val day: String, val start: String? = null)

/** The editor of an event of the person's own, opened from its screen. */
@Serializable
data class CalendarEditRoute(val id: String, val day: String, val start: String? = null)

/** The Calendar tab's destinations: the month and its agenda, an event, and its editor. */
fun NavGraphBuilder.calendarGraph(nav: NavHostController) {
    composable<CalendarRoot> { CalendarRootScreen(nav) }
    composable<CalendarEventRoute> { entry -> CalendarEventScreen(nav, entry.toRoute()) }
    composable<CalendarEditRoute> { entry -> CalendarEditScreen(nav, entry.toRoute()) }
}

/** Calendar's one model, kept with the tab's root so the event screens pushed over it read the same months. */
@Composable
internal fun calendarModel(nav: NavHostController): CalendarModel {
    // Keyed on the entry on show, so a pushed screen finds the root of the stack it is on.
    val current = nav.currentBackStackEntry
    val root = remember(current) { nav.getBackStackEntry<CalendarRoot>() }
    return viewModel(root) { CalendarModel(createSavedStateHandle()) }
}

/**
 * Takes a tapped reminder's event from `LocalAppModel.current.notifications.route`, whichever Calendar screen is on
 * show: it selects the event's day, opens the event over the root, and consumes the route.
 */
@Composable
internal fun OpenRemindedEvent(nav: NavHostController, model: CalendarModel) {
    val notifications = LocalAppModel.current.notifications
    val route = notifications.route
    LaunchedEffect(route) {
        if (route !is NotificationRoute.Event) return@LaunchedEffect
        notifications.consumeRoute()
        model.select(route.day)
        nav.navigate(CalendarEventRoute(route.id, route.day.value, route.start?.toString())) {
            popUpTo<CalendarRoot>()
            launchSingleTop = true
        }
    }
}

/**
 * Calendar: the month grid, then the selected day's agenda or its week, in one list so the top bar and pull to
 * refresh behave. It tells `LocalCreateCenter.current.calendarDay` the selected day, so a new event starts there.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarRootScreen(nav: NavHostController) {
    val client = LocalWorkspaceClient.current
    val create = LocalCreateCenter.current
    val model = calendarModel(nav)
    val format = rememberPlannerFormat()
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    var refreshing by remember { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    OpenRemindedEvent(nav, model)
    LaunchedEffect(model.selectedDay) { create.calendarDay = model.selectedDay }
    LaunchedEffect(model.shownMonth) { model.load(client) }
    val weekKey = if (model.mode == CalendarModel.Mode.Week) model.selectedDay.value else ""
    LaunchedEffect(weekKey) { if (weekKey.isNotEmpty()) model.loadWeekNeighbors(client) }
    ReloadWhileOpen { model.reloadAfterChange(client) }
    // An event or a task made from the create button, or a task changed in Tasks.
    ReloadOnChange(ChangeSignal.planner) { if (!model.announced(ChangeSignal.planner.version)) model.reloadAfterChange(client) }
    LaunchedEffect(model.actionError) { if (model.actionError != null) list.animateScrollToItem(0) }

    val actions =
        remember(model, nav, client) {
            AgendaActions(
                open = { occurrence, day -> nav.navigate(CalendarEventRoute(occurrence.event.id, day.value, occurrence.start.toString())) },
                toggle = { task -> model.launch { model.setTaskDone(client, task, !task.isDone) } },
            )
        }

    TabScaffold(
        title = { Text("Calendar") },
        actions = { TextButton(onClick = { model.goToToday() }) { Text("Today") } },
        scrollBehavior = scrollBehavior,
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                scope.launch {
                    refreshing = true
                    model.reloadAfterChange(client)
                    refreshing = false
                }
            },
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                model.actionError?.let { error ->
                    item(key = "action-error") { ErrorBanner(error, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
                }
                item(key = "grid", contentType = "grid") {
                    CalendarMonthGrid(
                        month = model.shownMonth,
                        selectedDay = model.selectedDay,
                        items = model.items,
                        format = format,
                        onSelect = model::select,
                        onMove = model::moveMonth,
                    )
                }
                item(key = "mode") { ModePicker(model.mode, model::changeMode) }
                when (val state = model.month) {
                    LoadState.Idle, LoadState.Loading -> item(key = "loading") { LoadingRow() }
                    is LoadState.Failed ->
                        item(key = "failed") {
                            ErrorBanner(
                                state.message,
                                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                                retry = { model.load(client) },
                            )
                        }
                    is LoadState.Loaded -> Unit
                }
                when (model.mode) {
                    CalendarModel.Mode.Day -> calendarDaySections(model.selectedDay, model.selectedItems, format, actions)
                    CalendarModel.Mode.Week -> calendarWeekSections(model.weekDays, model.items, format, actions)
                }
            }
        }
    }
}

@Composable
private fun ModePicker(mode: CalendarModel.Mode, onChange: (CalendarModel.Mode) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        CalendarModel.Mode.entries.forEachIndexed { index, option ->
            SegmentedButton(
                selected = mode == option,
                onClick = { onChange(option) },
                shape = SegmentedButtonDefaults.itemShape(index, CalendarModel.Mode.entries.size),
            ) {
                Text(if (option == CalendarModel.Mode.Day) "Day" else "Week")
            }
        }
    }
}
