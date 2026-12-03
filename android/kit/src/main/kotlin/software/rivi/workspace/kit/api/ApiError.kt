package software.rivi.workspace.kit.api

/**
 * What a request can fail with, beyond the transport's own errors (an `IOException`), which pass
 * through as they are. Each one's [message] is in words for the person: the workspace's own for
 * [Server].
 */
public sealed class ApiError : Exception() {
    /** The answer's status, where there was one. */
    public abstract val status: Int?

    abstract override val message: String

    /** The server refused with its own words: `{ ok: false, error }` and its status. */
    public data class Server(override val status: Int, override val message: String) : ApiError()

    /** No usable session: nobody is signed in, or the workspace ended the session and the person signs in again. */
    public class Unauthenticated : ApiError() {
        override val status: Int get() = 401
        override val message: String get() = "Sign in again to continue."

        override fun equals(other: Any?): Boolean = other is Unauthenticated

        override fun hashCode(): Int = status
    }

    /**
     * The workspace requires two-factor sign-in and this session had one factor: signed out, as
     * for [Unauthenticated], with the reason.
     */
    public class SecondFactorRequired : ApiError() {
        override val status: Int get() = 403
        override val message: String
            get() =
                "This workspace now requires two-factor sign-in. Set up an authenticator app in the workspace " +
                    "in a browser, then sign in again with its code."

        override fun equals(other: Any?): Boolean = other is SecondFactorRequired

        override fun hashCode(): Int = status
    }

    /** An answer without the contract's shape. */
    public data class BadResponse(override val status: Int) : ApiError() {
        override val message: String get() = "The workspace answered with status $status."
    }

    /** The answer's JSON did not decode as the contract says; [detail] says where, for a report. */
    public data class Decoding(val detail: String) : ApiError() {
        override val status: Int? get() = null
        override val message: String get() = "The workspace answered something this version of the app does not read."
    }
}
