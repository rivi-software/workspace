package software.rivi.workspace.kit.auth

import java.net.URI
import kotlinx.serialization.Serializable
import software.rivi.workspace.kit.models.UriSerializer

/**
 * A sign-in: the workspace's session token (Better Auth's, the one its console's cookie carries),
 * the workspace it belongs to, and who signed in. The session lives 14 days from its last use and
 * ends when the person signs out, here or under Settings → Account in the console; there is no
 * refresh, so a `401` means signed out.
 */
@Serializable
public data class Credentials(
    public val token: String,
    @Serializable(with = UriSerializer::class) public val server: URI,
    public val email: String,
) {
    /** Never the token: a credential that reaches a log or a crash report says only whose it is. */
    override fun toString(): String = "Credentials(server=$server, email=$email)"
}

/** Where the sign-in is kept: the Android Keystore in the app, memory in tests. */
public interface TokenStore {
    public fun load(): Credentials?

    public fun save(credentials: Credentials)

    public fun clear()
}

/** A sign-in in memory, for tests and previews. */
public class MemoryTokenStore(credentials: Credentials? = null) : TokenStore {
    private val lock = Any()
    private var credentials: Credentials? = credentials

    override fun load(): Credentials? = synchronized(lock) { credentials }

    override fun save(credentials: Credentials) {
        synchronized(lock) { this.credentials = credentials }
    }

    override fun clear() {
        synchronized(lock) { credentials = null }
    }
}
