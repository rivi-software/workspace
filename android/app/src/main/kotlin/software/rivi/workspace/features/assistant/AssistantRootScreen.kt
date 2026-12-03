package software.rivi.workspace.features.assistant

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import kotlinx.serialization.Serializable

/** The conversations. */
@Serializable
data object AssistantList

/** A stored conversation, or a new one ([conversationId] null), with its first question or without. */
@Serializable
data class AssistantChat(val conversationId: String? = null, val opening: String? = null)

/**
 * The Assistant, full screen over the tabs (`MainScreen` shows it while the workspace's AI is on): the conversations,
 * and a conversation pushed over them in a navigation host of its own. [onClose] goes back to the tabs; the system's
 * back closes it too from the list, and goes back to the list from a conversation.
 */
@Composable
fun AssistantRootScreen(onClose: () -> Unit) {
    val nav = rememberNavController()
    NavHost(
        nav,
        startDestination = AssistantList,
        enterTransition = { slideInHorizontally { it / 4 } + fadeIn() },
        exitTransition = { fadeOut() },
        popEnterTransition = { fadeIn() },
        popExitTransition = { slideOutHorizontally { it / 4 } + fadeOut() },
    ) {
        composable<AssistantList> {
            AssistantListScreen(
                model = viewModel(),
                onClose = onClose,
                onOpen = { id -> nav.navigate(AssistantChat(conversationId = id)) },
                onAsk = { opening -> nav.navigate(AssistantChat(opening = opening)) },
            )
        }
        composable<AssistantChat> { entry ->
            val route = entry.toRoute<AssistantChat>()
            AssistantChatScreen(
                model = viewModel { AssistantChatModel(createSavedStateHandle()) },
                opening = route.opening,
                onBack = { nav.popBackStack() },
            )
        }
    }
}
