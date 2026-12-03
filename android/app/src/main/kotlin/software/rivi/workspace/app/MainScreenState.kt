package software.rivi.workspace.app

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import software.rivi.workspace.kit.models.DayKey

/** What covers the tabs, full screen: the Assistant or Settings. */
enum class Overlay { Assistant, Settings }

/**
 * The tab on show and the overlay over it. A feature reads it through `LocalMainScreen.current` to switch tabs (a link
 * to a file from Mail) or open the Assistant. It survives a rotation.
 */
@Stable
class MainScreenState(tab: AppTab = AppTab.Mail, overlay: Overlay? = null) {
    var tab: AppTab by mutableStateOf(tab)
        private set

    var overlay: Overlay? by mutableStateOf(overlay)
        private set

    fun select(tab: AppTab) {
        this.tab = tab
    }

    fun openAssistant() {
        overlay = Overlay.Assistant
    }

    fun openSettings() {
        overlay = Overlay.Settings
    }

    fun closeOverlay() {
        overlay = null
    }

    companion object {
        val Saver: Saver<MainScreenState, Any> =
            listSaver(
                save = { listOf(it.tab.name, it.overlay?.name.orEmpty()) },
                restore = { saved ->
                    MainScreenState(
                        AppTab.valueOf(saved[0]),
                        saved[1].takeIf { it.isNotEmpty() }?.let(Overlay::valueOf),
                    )
                },
            )
    }
}

/** Keeps the create button's request and its context across a rotation, so an open editor stays open. */
val CreateCenterSaver: Saver<CreateCenter, Any> =
    listSaver(
        save = { center ->
            val request = center.request
            listOf(
                request?.kind?.name.orEmpty(),
                request?.driveFolderId.orEmpty(),
                request?.day?.value.orEmpty(),
                center.driveFolderId ?: NONE,
                center.calendarDay?.value.orEmpty(),
            )
        },
        restore = { saved ->
            CreateCenter().apply {
                driveFolderId = saved[3].takeIf { it != NONE }
                calendarDay = saved[4].takeIf { it.isNotEmpty() }?.let(::DayKey)
                val kind = saved[0].takeIf { it.isNotEmpty() }?.let(CreateKind::valueOf)
                if (kind != null) restore(CreateRequest(kind, saved[1], saved[2].takeIf { it.isNotEmpty() }?.let(::DayKey)))
            }
        },
    )

/** Stands for a null folder in the saved list, since "" is My Drive. */
private const val NONE = "\u0000"
