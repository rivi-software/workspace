package software.rivi.workspace.kit.auth

import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import software.rivi.workspace.kit.api.HttpRequest
import software.rivi.workspace.kit.api.HttpResponse
import software.rivi.workspace.kit.api.HttpTransport
import software.rivi.workspace.kit.api.UrlConnectionTransport
import software.rivi.workspace.kit.models.Problem
import software.rivi.workspace.kit.models.WorkspaceJson

/**
 * What `GET /api/health` answers: how the sign-in screen tells a workspace from any other site
 * before it asks for a password, and the name the workspace goes by.
 */
@Serializable
public data class WorkspaceInfo(public val ok: Boolean, public val app: String, public val mailDomain: String)

/** The second step of a sign-in for an account with an authenticator app: the code it shows, or one of the backup codes. */
public enum class SecondFactor(public val raw: String) {
    Authenticator("verify-totp"),
    BackupCode("verify-backup-code"),
}

/**
 * A sign-in waiting for its second step. The workspace keeps the first step in a short-lived
 * cookie, which this carries to the second; nothing keeps it on the phone.
 */
public class SecondFactorChallenge internal constructor(
    public val server: URI,
    public val email: String,
    internal val cookie: String,
) {
    override fun equals(other: Any?): Boolean =
        other is SecondFactorChallenge && other.server == server && other.email == email && other.cookie == cookie

    override fun hashCode(): Int = 31 * (31 * server.hashCode() + email.hashCode()) + cookie.hashCode()

    /** Never the cookie. */
    override fun toString(): String = "SecondFactorChallenge(server=$server, email=$email)"
}

public sealed interface SignInResult {
    public data class SignedIn(val credentials: Credentials) : SignInResult

    public data class SecondFactorNeeded(val challenge: SecondFactorChallenge) : SignInResult
}

/** What went wrong signing in, in words for the person. */
public sealed class SignInError(message: String) : Exception(message) {
    /** Something answers at the address, but not as a workspace. */
    public data class NotAWorkspace(val host: String) : SignInError("$host doesn’t answer as a workspace. Check the address.")

    public class WrongPassword : SignInError("That address and password don't match. Check both and try again.") {
        override fun equals(other: Any?): Boolean = other is WrongPassword

        override fun hashCode(): Int = javaClass.hashCode()
    }

    public class WrongCode : SignInError("That code didn't confirm the sign-in. Check it and try again.") {
        override fun equals(other: Any?): Boolean = other is WrongCode

        override fun hashCode(): Int = javaClass.hashCode()
    }

    /** The workspace refused with its own words (a deactivated account). */
    public data class Refused(val words: String) : SignInError(words)

    public data class Throttled(val retryAfterSeconds: Int?) :
        SignInError(
            if (retryAfterSeconds != null && retryAfterSeconds > 0) {
                "Too many attempts. Try again in ${maxOf(1, retryAfterSeconds / 60)} minutes."
            } else {
                "Too many attempts. Wait a few minutes and try again."
            },
        )

    /**
     * The workspace takes no sign-in on a password alone: it confirms each one with Duo, whose
     * prompt only a browser shows (docs/SSO.md), and answers `404` to the password endpoint.
     */
    public class PasswordClosed :
        SignInError(
            "This workspace confirms each sign-in with Duo, which the app can't show yet. " +
                "Use the workspace in a browser for now.",
        ) {
        override fun equals(other: Any?): Boolean = other is PasswordClosed

        override fun hashCode(): Int = javaClass.hashCode()
    }

    /**
     * The workspace requires two-factor sign-in and the account has no authenticator app yet: the
     * password alone opens nothing, so the app signs that session out again.
     */
    public class SecondFactorRequired :
        SignInError(
            "This workspace requires two-factor sign-in. Open it in a browser, set up an authenticator app " +
                "when it asks, then sign in here with the app's code.",
        ) {
        override fun equals(other: Any?): Boolean = other is SecondFactorRequired

        override fun hashCode(): Int = javaClass.hashCode()
    }

    public data class BadResponse(val status: Int) : SignInError("The workspace answered with status $status.")
}

/**
 * Signing in to a workspace as its API reference says (docs/API.md, Signing in): Better Auth's
 * own endpoints under `/api/auth`, the person's address and password, then the authenticator's
 * code where the account has one; the session token comes back in `set-auth-token` and goes on
 * every API request as a bearer token. A password-only session is checked once against `/me`,
 * since a workspace that requires two-factor sign-in refuses it (`SecondFactorRequired`). The
 * transport keeps no cookies, so the second step's cookie is carried by hand and nothing of a
 * sign-in lingers.
 */
public class Authenticator(
    public val server: URI,
    private val transport: HttpTransport = UrlConnectionTransport(),
) {
    /**
     * Whether a workspace answers at the server: `/api/health` with `ok: true`. Throws the
     * transport's error when nothing answers, `NotAWorkspace` when something else does.
     */
    public suspend fun checkWorkspace(): WorkspaceInfo {
        val response = transport.send(HttpRequest("GET", url("api/health"), mapOf("Accept" to JSON)))
        val info =
            if (response.isSuccess) {
                try {
                    WorkspaceJson.decodeFromString(WorkspaceInfo.serializer(), response.body.decodeToString())
                } catch (_: IllegalArgumentException) {
                    null
                }
            } else {
                null
            }
        if (info == null || !info.ok) throw SignInError.NotAWorkspace(WorkspaceAddress.hostOf(server))
        return info
    }

    /** `POST /api/auth/sign-in/email`: signed in, or the second step to take. */
    public suspend fun signIn(email: String, password: String): SignInResult {
        val address = email.trim()
        // Better Auth checks the origin of its password endpoint only when the request carries a cookie or a
        // `Sec-Fetch-*` header, which the phone sends neither of. A workspace's Vite dev server forwards each request
        // through Node's fetch, which adds `Sec-Fetch-Mode: cors`, and is refused there without one ("Missing or
        // null Origin"), so the workspace's own goes along, the one the second step must send anyway.
        val response = post("api/auth/sign-in/email", mapOf("email" to address, "password" to password), mapOf("Origin" to origin))
        // While Duo is set up, Better Auth's password endpoint is closed (`404`).
        if (response.status == 404) throw SignInError.PasswordClosed()
        check(response, SignInError.WrongPassword())
        // The second step first: its answer holds no session, whatever else it carries.
        if (answer(response)?.twoFactorRedirect == true) {
            val cookie = twoFactorCookie(response) ?: throw SignInError.BadResponse(response.status)
            return SignInResult.SecondFactorNeeded(SecondFactorChallenge(server, address, cookie))
        }
        val token = token(response) ?: throw SignInError.BadResponse(response.status)
        val credentials = Credentials(token, server, address)
        // Signed in with the password alone. A workspace that requires two-factor sign-in hands out
        // that session all the same, for its setup in a browser, and refuses it everywhere else.
        if (owesSecondFactor(credentials)) {
            signOut(credentials)
            throw SignInError.SecondFactorRequired()
        }
        return SignInResult.SignedIn(credentials)
    }

    /**
     * Whether the workspace refuses a fresh session for want of a second factor (docs/API.md,
     * `two_factor_required`). Anything else, a failure included, leaves it to the app's own first
     * request.
     */
    internal suspend fun owesSecondFactor(credentials: Credentials): Boolean {
        val request =
            HttpRequest(
                "GET",
                url("api/v1/me"),
                mapOf("Accept" to JSON, "Authorization" to "Bearer ${credentials.token}"),
            )
        val response =
            try {
                transport.send(request)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                return false
            }
        return Problem.owesSecondFactor(response.body, response.status)
    }

    /** The second step: the authenticator's six digits, or a backup code. */
    public suspend fun verify(challenge: SecondFactorChallenge, code: String, factor: SecondFactor): Credentials {
        val digits = code.filterNot { it.isWhitespace() }
        // Better Auth takes a request that carries cookies only from an origin it trusts: the
        // workspace's own (`APP_URL`), which is the server's origin.
        val response =
            post(
                "api/auth/two-factor/${factor.raw}",
                mapOf("code" to digits),
                mapOf("Cookie" to challenge.cookie, "Origin" to origin),
            )
        check(response, SignInError.WrongCode())
        val token = token(response) ?: throw SignInError.BadResponse(response.status)
        return Credentials(token, server, challenge.email)
    }

    /**
     * `POST /api/auth/sign-out`: ends the session in the workspace. A failure still signs the app
     * out; the session then ends on its own, or under Settings → Account.
     */
    public suspend fun signOut(credentials: Credentials) {
        try {
            post("api/auth/sign-out", emptyMap(), mapOf("Authorization" to "Bearer ${credentials.token}"))
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Signed out here all the same.
        }
    }

    // The wire

    internal val origin: String
        get() {
            val port = if (server.port >= 0) ":${server.port}" else ""
            return "${server.scheme}://${WorkspaceAddress.hostOf(server)}$port"
        }

    private fun url(path: String): URI = URI(server.toString().removeSuffix("/") + "/" + path)

    private suspend fun post(path: String, body: Map<String, String>, headers: Map<String, String> = emptyMap()): HttpResponse {
        val json = JsonObject(body.mapValues { JsonPrimitive(it.value) }).toString().encodeToByteArray()
        val request = HttpRequest("POST", url(path), mapOf("Content-Type" to JSON, "Accept" to JSON) + headers, json)
        return transport.send(request)
    }

    /**
     * Throws for an answer that is no success: [wrong] for a refused password or code, the
     * workspace's words for a refusal it explains (`403`, a deactivated account), the wait for `429`.
     */
    private fun check(response: HttpResponse, wrong: SignInError) {
        if (response.isSuccess) return
        throw when (response.status) {
            400, 401 -> wrong
            403 -> SignInError.Refused(problem(response)?.message ?: "The workspace refused the sign-in.")
            429 -> SignInError.Throttled(response.headers["Retry-After"]?.trim()?.toIntOrNull())
            else -> SignInError.BadResponse(response.status)
        }
    }

    private fun answer(response: HttpResponse): SignInAnswer? =
        try {
            WorkspaceJson.decodeFromString(SignInAnswer.serializer(), response.body.decodeToString())
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun problem(response: HttpResponse): AuthProblem? =
        try {
            WorkspaceJson.decodeFromString(AuthProblem.serializer(), response.body.decodeToString())
        } catch (_: IllegalArgumentException) {
            null
        }

    /** The session token: the `set-auth-token` header (Better Auth's `bearer` plugin), else the body's `token`. */
    private fun token(response: HttpResponse): String? =
        response.headers["set-auth-token"]?.takeIf { it.isNotEmpty() }
            ?: answer(response)?.token?.takeIf { it.isNotEmpty() }

    /**
     * `name=value` of the two-factor cookie the first step set: `workspace.two_factor`, with
     * `__Secure-` before it where the workspace runs on HTTPS.
     */
    internal fun twoFactorCookie(response: HttpResponse): String? =
        response.headers.all("Set-Cookie")
            .map { it.substringBefore(';').trim() }
            .firstOrNull { it.substringBefore('=').trim().endsWith("workspace.two_factor") && it.contains('=') }

    private companion object {
        const val JSON = "application/json"
    }
}

@Serializable
internal data class SignInAnswer(val token: String? = null, val twoFactorRedirect: Boolean? = null)

@Serializable
internal data class AuthProblem(val code: String? = null, val message: String? = null)
