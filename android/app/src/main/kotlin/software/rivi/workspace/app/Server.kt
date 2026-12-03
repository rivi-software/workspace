package software.rivi.workspace.app

import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import java.net.URI
import java.net.URISyntaxException
import software.rivi.workspace.BuildConfig
import software.rivi.workspace.kit.auth.WorkspaceAddress

/**
 * Which workspace the app signs in to. Every deployment of Workspace has its own address, so the person names theirs
 * on the sign-in screen; the app remembers the last one it signed in to and offers it again. A debug build launched
 * with the `WORKSPACE_URL` extra (`adb shell am start -n software.rivi.workspace/.app.MainActivity -e WORKSPACE_URL
 * http://10.0.2.2:5174`) or built with `-PworkspaceUrl=...` offers that address instead, for a local workspace; a
 * release build reads neither.
 */
object Server {
    /** The client's address before anyone signed in: no workspace, and nothing is sent there. */
    val NONE: URI = URI("https://workspace.invalid")

    /** Whether the sign-in takes plain HTTP to this machine or a private network: in a debug build alone. */
    val allowsLocalHttp: Boolean get() = BuildConfig.DEBUG

    private const val PREFERENCES = "workspace"
    private const val REMEMBERED_KEY = "workspace.server"
    const val LAUNCH_KEY: String = "WORKSPACE_URL"

    /** The address a debug build was launched with; set by `MainActivity` from its intent. */
    @Volatile
    private var launchAddress: String? = null

    /** Notes a debug launch's `WORKSPACE_URL` extra; a release build ignores it. */
    fun readLaunch(intent: Intent?) {
        if (!BuildConfig.DEBUG) return
        intent?.getStringExtra(LAUNCH_KEY)?.takeIf { it.isNotBlank() }?.let { launchAddress = it }
    }

    /** The address the sign-in screen starts with, as the person would type it. */
    fun suggestion(context: Context): String {
        if (BuildConfig.DEBUG) {
            launchAddress?.let { return it }
            BuildConfig.WORKSPACE_URL.takeIf { it.isNotBlank() }?.let { return it }
        }
        return remembered(context)?.let(WorkspaceAddress::editable).orEmpty()
    }

    /** The workspace the app last signed in to, kept on the phone (no secret: the session is sealed apart). */
    fun remembered(context: Context): URI? {
        val raw = preferences(context).getString(REMEMBERED_KEY, null) ?: return null
        return try {
            URI(raw)
        } catch (_: URISyntaxException) {
            null
        }
    }

    fun remember(context: Context, server: URI) {
        preferences(context).edit { putString(REMEMBERED_KEY, server.toString()) }
    }

    private fun preferences(context: Context) = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
}
