package software.rivi.workspace.app

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import software.rivi.workspace.design.components.failureMessage
import software.rivi.workspace.features.notifications.NotificationsModel
import software.rivi.workspace.kit.api.ApiError
import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.api.endpoints.me
import software.rivi.workspace.kit.auth.Authenticator
import software.rivi.workspace.kit.auth.Credentials
import software.rivi.workspace.kit.auth.MemoryTokenStore
import software.rivi.workspace.kit.auth.TokenStore
import software.rivi.workspace.kit.auth.WorkspaceAddress
import software.rivi.workspace.kit.models.FolderCounts
import software.rivi.workspace.kit.models.LabelRef
import software.rivi.workspace.kit.models.Me
import software.rivi.workspace.kit.models.SharedMailbox

/** Loading, signed out, or signed in with the last `/me`. */
sealed interface AppState {
    data object Loading : AppState

    data object SignedOut : AppState

    data class SignedIn(val me: Me) : AppState
}

/**
 * The app's state: who is signed in, to which workspace, and the client that talks to it. The workspace is the one the
 * person named on the sign-in screen, so the client is made for it at sign-in, and again for another workspace after
 * the next. One per activity; read it in a composable through `LocalAppModel.current`.
 */
class AppModel(application: Application) : AndroidViewModel(application) {
    private val tokenStore: TokenStore = KeystoreTokenStore(File(application.noBackupFilesDir, "session.bin"))

    var state: AppState by mutableStateOf(AppState.Loading)
        private set

    /** The client every feature talks through; a placeholder that reaches nothing until the kept sign-in is read. */
    var client: WorkspaceClient by mutableStateOf(WorkspaceClient(Server.NONE, MemoryTokenStore()))
        private set

    /** The reminders, and where a tapped notification opens the app. */
    val notifications: NotificationsModel = NotificationsModel(application)

    /** What the last `/me` said went wrong, shown while loading. */
    var loadError: String? by mutableStateOf(null)
        private set

    /** Why the workspace signed the app out, for the sign-in screen to say once; null when the person signed out. */
    var signedOutNotice: String? by mutableStateOf(null)
        private set

    /** The shared inbox Mail shows, by id; null for the person's own mailbox. */
    private var mailboxId: String? by mutableStateOf(null)

    init {
        viewModelScope.launch { start() }
    }

    val me: Me? get() = (state as? AppState.SignedIn)?.me

    /** The host of the workspace signed in to, as the person reads it. */
    val host: String get() = WorkspaceAddress.hostOf(client.server)

    /** Whether the workspace's Assistant is on (`AI_FEATURES`); off, the app shows none of it. */
    val assistantEnabled: Boolean get() = me?.assistant?.enabled ?: false

    val inboxUnread: Int get() = me?.counts?.inboxUnread ?: 0

    /** The shared group inbox Mail shows, as the last `/me` described it; null for the person's own mailbox. */
    val mailbox: SharedMailbox? get() = mailboxId?.let { id -> me?.mailboxes?.firstOrNull { it.id == id } }

    /** The `box` every Mail call takes: the shared inbox on show, or null for the person's own. */
    val box: String? get() = mailbox?.id

    /** The counts and labels of the mailbox Mail shows. */
    val mailCounts: FolderCounts? get() = mailbox?.counts ?: me?.counts
    val mailLabels: List<LabelRef> get() = mailbox?.labels ?: me?.labels.orEmpty()

    /** Mail shows another mailbox: the person's own (null) or one of their shared inboxes. */
    fun showMailbox(id: String?) {
        mailboxId = id?.takeIf { wanted -> me?.mailboxes?.any { it.id == wanted } == true }
    }

    /** On launch: a kept session means signed in, pending the first `/me`. The Keystore is read off the main thread. */
    private suspend fun start() {
        val made =
            withContext(Dispatchers.IO) {
                val kept =
                    try {
                        tokenStore.load()
                    } catch (_: Exception) {
                        null
                    }
                WorkspaceClient(kept?.server ?: Server.remembered(getApplication()) ?: Server.NONE, tokenStore)
            }
        adopt(made)
        if (!made.isSignedIn) {
            state = AppState.SignedOut
            return
        }
        reloadMe()
        if (me != null) notifications.plan(client)
    }

    /**
     * Reads `/me` again: the counts, the labels, the colleagues. A failure keeps what is shown; without anything shown
     * yet it stays on the loading screen with the words.
     */
    suspend fun reloadMe() {
        loadError = null
        try {
            val fresh = client.me()
            state = AppState.SignedIn(fresh)
            // The shared inbox on show stays, with its new counts; it goes when the person left the group.
            if (fresh.mailboxes.none { it.id == mailboxId }) mailboxId = null
        } catch (error: CancellationException) {
            throw error
        } catch (error: ApiError.Unauthenticated) {
            signedOutHere(null)
        } catch (error: ApiError.SecondFactorRequired) {
            signedOutHere(error.message)
        } catch (error: Exception) {
            loadError = failureMessage(error)
            if (me == null) state = AppState.Loading
        }
    }

    /** [reloadMe] without waiting, for a change whose counts the screen need not hold for (an upload, a read). */
    fun refreshMe() {
        viewModelScope.launch { reloadMe() }
    }

    /** Back in the front: the counts, and the reminders planned again from the coming days. */
    fun cameForward() {
        if (me == null) return
        viewModelScope.launch {
            reloadMe()
            if (me != null) notifications.plan(client)
        }
    }

    /** The sign-in screen's steps are done: keep the session, with a client for its workspace. */
    suspend fun signedIn(credentials: Credentials) {
        mailboxId = null
        signedOutNotice = null
        withContext(Dispatchers.IO) {
            val current = if (credentials.server == client.server) client else WorkspaceClient(credentials.server, tokenStore)
            current.setCredentials(credentials)
            withContext(Dispatchers.Main) { adopt(current) }
        }
        Server.remember(getApplication(), credentials.server)
        reloadMe()
        if (me != null) notifications.plan(client)
    }

    /**
     * Ends the session in the workspace and forgets it here; a sign-out the workspace does not hear still signs out
     * here, and the session then ends on its own.
     */
    suspend fun signOut() {
        client.currentCredentials?.let { Authenticator(it.server).signOut(it) }
        withContext(Dispatchers.IO) { client.setCredentials(null) }
        signedOutNotice = null
        signedOutHere(null)
    }

    fun signOutInBackground() {
        viewModelScope.launch { signOut() }
    }

    /** The sign-in screen has said why the workspace signed the app out. */
    fun noticeShown() {
        signedOutNotice = null
    }

    private fun signedOutHere(notice: String?) {
        if (notice != null) signedOutNotice = notice
        notifications.signedOut()
        mailboxId = null
        loadError = null
        state = AppState.SignedOut
    }

    /**
     * Uses [made] from now on, and hears when the workspace ends its session (signed out in the console, a new
     * password): the sign-in screen. Only for the client in use; one replaced since says nothing.
     */
    private fun adopt(made: WorkspaceClient) {
        client = made
        made.onAuthenticationLost {
            viewModelScope.launch(Dispatchers.Main) {
                if (client === made && state != AppState.SignedOut) signedOutHere(null)
            }
        }
    }
}
