package software.rivi.workspace.features.signin

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import software.rivi.workspace.kit.auth.Authenticator
import software.rivi.workspace.kit.auth.Credentials
import software.rivi.workspace.kit.auth.SecondFactor
import software.rivi.workspace.kit.auth.SecondFactorChallenge
import software.rivi.workspace.kit.auth.SignInResult
import software.rivi.workspace.kit.auth.WorkspaceAddress

/** A failure of the sign-in in the person's words. */
class SignInProblem(message: String) : Exception(message)

/**
 * The sign-in's steps: the workspace's address, the person's address and password, then the authenticator's code where
 * the account has one. The address is checked before the password leaves the phone (`/api/health` answers as a
 * workspace), so a typo never sends it elsewhere. Its fields outlive a rotation; the password and the code go once
 * they did their work.
 */
class SignInModel(
    initialAddress: String,
    private val allowsLocalHttp: Boolean,
    private val authenticatorFor: (URI) -> Authenticator = { Authenticator(it) },
) : ViewModel() {
    val address: TextFieldState = TextFieldState(initialAddress)
    val email: TextFieldState = TextFieldState()
    val password: TextFieldState = TextFieldState()
    val code: TextFieldState = TextFieldState()
    var factor: SecondFactor by mutableStateOf(SecondFactor.Authenticator)

    /** The workspace's name once its address was checked. */
    var workspaceName: String? by mutableStateOf(null)
        private set

    /** Waiting for the second step. */
    var challenge: SecondFactorChallenge? by mutableStateOf(null)
        private set

    var busy: Boolean by mutableStateOf(false)
        private set

    var error: String? by mutableStateOf(null)
        private set

    private var authenticator: Authenticator? = null

    val canSubmit: Boolean
        get() {
            if (busy) return false
            if (challenge != null) return code.text.isNotBlank()
            return address.text.isNotEmpty() && email.text.isNotEmpty() && password.text.isNotEmpty()
        }

    /** Either step, whichever is on show; [finish] keeps the session (`AppModel.signedIn`). */
    fun submit(finish: suspend (Credentials) -> Unit) {
        if (!canSubmit) return
        viewModelScope.launch { if (challenge == null) signIn(finish) else verify(finish) }
    }

    /** The first step: the address checked, then the password. */
    suspend fun signIn(finish: suspend (Credentials) -> Unit) {
        if (!canSubmit || challenge != null) return
        step {
            val server = WorkspaceAddress.parse(address.text.toString(), allowsLocalHttp)
            val authenticator = authenticatorFor(server)
            val info = reach(WorkspaceAddress.hostOf(server)) { authenticator.checkWorkspace() }
            workspaceName = info.app
            this.authenticator = authenticator
            when (val result = reach(WorkspaceAddress.hostOf(server)) { authenticator.signIn(email.text.toString(), password.text.toString()) }) {
                is SignInResult.SignedIn -> finishWith(result.credentials, finish)
                is SignInResult.SecondFactorNeeded -> challenge = result.challenge
            }
        }
    }

    /** The second step: the code, then the same finish. */
    suspend fun verify(finish: suspend (Credentials) -> Unit) {
        val challenge = challenge ?: return
        val authenticator = authenticator ?: return
        if (!canSubmit) return
        step {
            val credentials =
                reach(WorkspaceAddress.hostOf(challenge.server)) { authenticator.verify(challenge, code.text.toString(), factor) }
            finishWith(credentials, finish)
        }
    }

    /** Back from the code to the password, as from a fresh start. */
    fun startOver() {
        challenge = null
        code.clearText()
        error = null
    }

    /** Says why the workspace signed the app out, as an error would. */
    fun showNotice(notice: String) {
        error = notice
    }

    private suspend fun finishWith(credentials: Credentials, finish: suspend (Credentials) -> Unit) {
        password.clearText()
        code.clearText()
        finish(credentials)
        challenge = null
    }

    private suspend fun step(work: suspend () -> Unit) {
        busy = true
        error = null
        try {
            work()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message?.takeIf { it.isNotBlank() } ?: "The sign-in failed. Try again."
        } finally {
            busy = false
        }
    }

    /** A step that cannot reach the address says so in the person's words, not the transport's. */
    private suspend fun <T> reach(host: String, step: suspend () -> T): T =
        try {
            step()
        } catch (error: IOException) {
            throw SignInProblem("Couldn’t reach $host. Check the address and your connection.")
        }
}
