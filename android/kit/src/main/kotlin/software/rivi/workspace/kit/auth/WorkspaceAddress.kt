package software.rivi.workspace.kit.auth

import java.net.URI
import java.net.URISyntaxException

/** Why an address a person typed is no workspace's address, in words for them. */
public sealed class AddressError(message: String) : Exception(message) {
    public class Empty : AddressError("Enter your workspace's address.") {
        override fun equals(other: Any?): Boolean = other is Empty

        override fun hashCode(): Int = javaClass.hashCode()
    }

    public data class NotAnAddress(val input: String) : AddressError("“$input” is not a web address.")

    public class Credentials : AddressError("Leave the user name and password out of the address.") {
        override fun equals(other: Any?): Boolean = other is Credentials

        override fun hashCode(): Int = javaClass.hashCode()
    }

    public class Insecure : AddressError("The workspace must be served over HTTPS. Start the address with https://.") {
        override fun equals(other: Any?): Boolean = other is Insecure

        override fun hashCode(): Int = javaClass.hashCode()
    }
}

/**
 * The address of a workspace as a person types it on the sign-in screen: every deployment of
 * Workspace has its own. `https://` when no scheme is named, the origin alone kept, so a link
 * pasted from a page of the workspace works; HTTPS only, except plain HTTP to this machine or a
 * private network when [parse] is told to allow it (a debug build: the kit has no build type of
 * its own), for a workspace on the developer's computer.
 */
public object WorkspaceAddress {
    public fun parse(input: String, allowInsecureLocal: Boolean): URI {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) throw AddressError.Empty()
        val address = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        val parsed =
            try {
                URI(address)
            } catch (_: URISyntaxException) {
                throw AddressError.NotAnAddress(trimmed)
            }
        val scheme = parsed.scheme?.lowercase() ?: throw AddressError.NotAnAddress(trimmed)
        val authority = Authority.of(parsed) ?: throw AddressError.NotAnAddress(trimmed)
        if (authority.userInfo != null) throw AddressError.Credentials()
        val host = authority.host.lowercase()
        if (host.isEmpty()) throw AddressError.NotAnAddress(trimmed)

        val local = isLocal(host)
        when (scheme) {
            // A name on the internet; a word alone (`workspace`) is none.
            "https" -> if (!host.contains(".") && !(allowInsecureLocal && local)) throw AddressError.NotAnAddress(trimmed)
            "http" -> {
                if (!host.contains(".") && !local) throw AddressError.NotAnAddress(trimmed)
                if (!allowInsecureLocal || !local) throw AddressError.Insecure()
            }
            else -> throw AddressError.NotAnAddress(trimmed)
        }

        val port = authority.port?.let { ":$it" }.orEmpty()
        return try {
            URI("$scheme://$host$port")
        } catch (_: URISyntaxException) {
            throw AddressError.NotAnAddress(trimmed)
        }
    }

    /**
     * What the sign-in screen shows for a kept address: the host alone over HTTPS, which the app
     * assumes, the whole origin otherwise, so the field takes it back as it was.
     */
    public fun editable(server: URI): String {
        val authority = Authority.of(server) ?: return server.toString()
        if (server.scheme == "https") {
            return authority.port?.let { "${authority.host}:$it" } ?: authority.host
        }
        return server.toString().removeSuffix("/")
    }

    /** The host of an address, also where `java.net.URI` reads none (a name with `_` in it). */
    public fun hostOf(server: URI): String = Authority.of(server)?.host ?: server.toString()

    /**
     * This machine, or a private network (RFC 1918), which an emulator (`10.0.2.2`) and a phone on
     * the developer's Wi-Fi reach a local workspace by.
     */
    internal fun isLocal(host: String): Boolean {
        if (host == "localhost" || host == "[::1]" || host == "::1") return true
        val pieces = host.split(".")
        val octets = pieces.mapNotNull { it.toIntOrNull()?.takeIf { value -> value in 0..255 } }
        if (pieces.size != 4 || octets.size != 4) return false
        val (first, second) = octets
        return first == 127 || first == 10 || (first == 192 && second == 168) || (first == 172 && second in 16..31)
    }

    /**
     * An address's `user@host:port`. `java.net.URI` reads no host from an authority that is not a
     * strict server name (an underscore, a port that is no number), so it is read here by hand.
     */
    private data class Authority(val userInfo: String?, val host: String, val port: Int?) {
        companion object {
            fun of(uri: URI): Authority? {
                val raw = uri.rawAuthority ?: return null
                val at = raw.lastIndexOf('@')
                val userInfo = if (at >= 0) raw.substring(0, at) else null
                val hostPort = raw.substring(at + 1)
                val colon = if (hostPort.startsWith("[")) hostPort.indexOf("]:").let { if (it < 0) -1 else it + 1 } else hostPort.lastIndexOf(':')
                if (colon < 0) return Authority(userInfo, hostPort, null)
                val port = hostPort.substring(colon + 1).toIntOrNull()?.takeIf { it in 0..65535 } ?: return null
                return Authority(userInfo, hostPort.substring(0, colon), port)
            }
        }
    }
}
