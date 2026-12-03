package software.rivi.workspace.kit

import java.net.URI
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import software.rivi.workspace.kit.auth.AddressError
import software.rivi.workspace.kit.auth.Authenticator
import software.rivi.workspace.kit.auth.Credentials
import software.rivi.workspace.kit.auth.SecondFactor
import software.rivi.workspace.kit.auth.SignInError
import software.rivi.workspace.kit.auth.SignInResult
import software.rivi.workspace.kit.auth.WorkspaceAddress

class WorkspaceAddressTests {
    private fun parsed(input: String, local: Boolean = false): String? =
        runCatching { WorkspaceAddress.parse(input, allowInsecureLocal = local) }.getOrNull()?.toString()

    private fun refusal(input: String): Throwable? = runCatching { WorkspaceAddress.parse(input, false) }.exceptionOrNull()

    @Test fun takesWhatAPersonTypesAsTheWorkspacesOriginOverHttps() {
        assertEquals("https://workspace.example.com", parsed("workspace.example.com"))
        assertEquals("https://workspace.example.com", parsed("  workspace.example.com  "))
        assertEquals("https://workspace.example.com", parsed("https://workspace.example.com/mail?folder=inbox#top"))
        assertEquals("https://workspace.example.com", parsed("HTTPS://Workspace.Example.COM/"))
        assertEquals("https://workspace.example.com:8443", parsed("workspace.example.com:8443/drive"))
        assertEquals("https://mail.team.workers.dev", parsed("mail.team.workers.dev"))
        assertEquals("https://my_team.example.com", parsed("my_team.example.com"))
    }

    @Test fun refusesWhatIsNoHttpsWorkspace() {
        assertEquals(AddressError.Empty(), refusal("  "))
        assertEquals(AddressError.Insecure(), refusal("http://workspace.example.com"))
        assertEquals(AddressError.Credentials(), refusal("https://ada:secret@workspace.example.com"))
        for (input in listOf("workspace", "localhost:5174", "http://localhost:5174", "ftp://workspace.example.com", "a b.com")) {
            assertNull(input, parsed(input))
        }
        assertEquals("“workspace” is not a web address.", refusal("workspace")?.message)
    }

    @Test fun takesALocalWorkspaceOverHttpOnlyWhenAllowed() {
        assertEquals("http://localhost:5174", parsed("http://localhost:5174/mail", local = true))
        assertEquals("http://192.168.1.20:5174", parsed("http://192.168.1.20:5174", local = true))
        assertEquals("http://10.0.2.2:5174", parsed("http://10.0.2.2:5174", local = true))
        assertEquals("http://172.20.0.4", parsed("http://172.20.0.4", local = true))
        assertNull(parsed("http://workspace.example.com", local = true))
        assertNull(parsed("http://8.8.8.8", local = true))
        assertNull(parsed("http://172.32.0.1", local = true))
    }

    @Test fun showsAKeptAddressAsItWasTyped() {
        assertEquals("workspace.example.com", WorkspaceAddress.editable(URI("https://workspace.example.com")))
        assertEquals("a.example.com:8443", WorkspaceAddress.editable(URI("https://a.example.com:8443")))
        assertEquals("http://localhost:5174", WorkspaceAddress.editable(URI("http://localhost:5174")))
    }
}

class AuthenticatorTests {
    private fun authenticator(handler: (StubTransport.Call) -> StubTransport.Answer): Pair<Authenticator, StubTransport> {
        val transport = StubTransport(handler)
        return Authenticator(SERVER, transport) to transport
    }

    private suspend fun refusal(block: suspend () -> Unit): Throwable? =
        try {
            block()
            null
        } catch (error: SignInError) {
            error
        }

    @Test fun knowsAWorkspaceByItsHealthAnswer() =
        runTest {
            val (auth, _) =
                authenticator { call ->
                    if (call.path == "/api/health") {
                        StubTransport.Answer.json("""{"ok":true,"app":"Acme Workspace","mailDomain":"acme.com","time":"2026-11-26T00:00:00Z"}""")
                    } else {
                        StubTransport.Answer.json("{}", 404)
                    }
                }
            val info = auth.checkWorkspace()
            assertEquals("Acme Workspace", info.app)
            assertEquals("acme.com", info.mailDomain)
            val other = Authenticator(URI("https://other.test"), StubTransport { StubTransport.Answer.bytes("<html>".encodeToByteArray(), "text/html") })
            assertEquals(SignInError.NotAWorkspace("other.test"), refusal { other.checkWorkspace() })
        }

    @Test fun signsInWithThePasswordAndKeepsTheSessionToken() =
        runTest {
            val (auth, transport) =
                authenticator { call ->
                    if (call.path == "/api/v1/me") {
                        StubTransport.Answer.json(Samples.me)
                    } else {
                        StubTransport.Answer.json(
                            """{"token":"ses_body","user":{"id":"usr_1","email":"ada@acme.com"}}""",
                            headers = listOf("set-auth-token" to "ses_header"),
                        )
                    }
                }
            val result = auth.signIn(" ada@acme.com ", "correct horse")
            val call = transport.calls.first()
            assertEquals("/api/auth/sign-in/email", call.path)
            assertEquals("POST", call.method)
            assertEquals(mapOf("email" to "ada@acme.com", "password" to "correct horse"), call.json())
            // Better Auth refuses the password endpoint without a trusted origin ("Missing or null Origin").
            assertEquals("https://$HOST", call.header("Origin"))
            val credentials = (result as SignInResult.SignedIn).credentials
            assertEquals("ses_header", credentials.token)
            assertEquals(HOST, credentials.server.host)
            assertEquals("ada@acme.com", credentials.email)
            assertTrue(!credentials.toString().contains("ses_header"))
        }

    @Test fun takesTheSecondStepWithTheCookieAndTheWorkspacesOrigin() =
        runTest {
            val (auth, _) =
                authenticator { call ->
                    when (call.path) {
                        "/api/auth/sign-in/email" ->
                            StubTransport.Answer.json(
                                """{"twoFactorRedirect":true}""",
                                headers =
                                    listOf(
                                        "Set-Cookie" to "workspace.session_data=x; Path=/",
                                        "Set-Cookie" to
                                            "__Secure-workspace.two_factor=abc.sig%3D; Path=/; HttpOnly; Secure; SameSite=Lax; Max-Age=600",
                                    ),
                            )
                        "/api/auth/two-factor/verify-totp" -> {
                            val cookie = call.header("Cookie")
                            val origin = call.header("Origin")
                            when {
                                cookie != "__Secure-workspace.two_factor=abc.sig%3D" || origin != "https://$HOST" ->
                                    StubTransport.Answer.json("""{"message":"Missing or invalid origin"}""", 403)
                                call.json()["code"] != "123456" ->
                                    StubTransport.Answer.json("""{"code":"INVALID_CODE","message":"Invalid code"}""", 401)
                                else -> StubTransport.Answer.json("""{"token":"ses_2fa"}""", headers = listOf("set-auth-token" to "ses_2fa"))
                            }
                        }
                        else -> StubTransport.Answer.json("{}", 404)
                    }
                }
            val result = auth.signIn("ada@acme.com", "correct horse")
            val challenge = (result as SignInResult.SecondFactorNeeded).challenge
            assertEquals(SignInError.WrongCode(), refusal { auth.verify(challenge, "000000", SecondFactor.Authenticator) })
            val credentials = auth.verify(challenge, "123 456", SecondFactor.Authenticator)
            assertEquals("ses_2fa", credentials.token)
            assertEquals("ada@acme.com", credentials.email)
        }

    @Test fun saysWhyASignInWasRefused() =
        runTest {
            var count = 0
            val (auth, _) =
                authenticator {
                    count += 1
                    when (count) {
                        1 -> StubTransport.Answer.json("""{"code":"INVALID_EMAIL_OR_PASSWORD","message":"Invalid email or password"}""", 401)
                        2 ->
                            StubTransport.Answer.json(
                                """{"code":"ACCOUNT_DEACTIVATED","message":"This account has been deactivated. Ask an admin to reactivate it."}""",
                                403,
                            )
                        3 -> StubTransport.Answer.json("{}", 429, listOf("Retry-After" to "600"))
                        else -> StubTransport.Answer.json("""{"message":"Not found"}""", 404)
                    }
                }
            assertEquals(SignInError.WrongPassword(), refusal { auth.signIn("a@acme.com", "x") })
            assertEquals(
                SignInError.Refused("This account has been deactivated. Ask an admin to reactivate it."),
                refusal { auth.signIn("a@acme.com", "x") },
            )
            assertEquals(SignInError.Throttled(600), refusal { auth.signIn("a@acme.com", "x") })
            // Duo on: the password endpoint is closed, and the app says why rather than a status.
            assertEquals(SignInError.PasswordClosed(), refusal { auth.signIn("a@acme.com", "x") })
            assertEquals("Too many attempts. Try again in 10 minutes.", SignInError.Throttled(600).message)
        }

    @Test fun refusesAPasswordOnlySessionTheWorkspaceRequiresASecondFactorOf() =
        runTest {
            val (auth, transport) =
                authenticator { call ->
                    when (call.path) {
                        "/api/auth/sign-in/email" ->
                            StubTransport.Answer.json("""{"token":"ses_pwd"}""", headers = listOf("set-auth-token" to "ses_pwd"))
                        "/api/v1/me" ->
                            StubTransport.Answer.json(
                                """{"ok":false,"error":"This workspace requires two-factor sign-in.","code":"two_factor_required"}""",
                                403,
                            )
                        else -> StubTransport.Answer.json("""{"success":true}""")
                    }
                }
            assertEquals(SignInError.SecondFactorRequired(), refusal { auth.signIn("ada@acme.com", "correct horse") })
            // The session it was given is ended in the workspace, not kept.
            val calls = transport.calls
            assertEquals(listOf("/api/auth/sign-in/email", "/api/v1/me", "/api/auth/sign-out"), calls.map { it.path })
            assertTrue(calls.drop(1).all { it.bearer == "ses_pwd" })
        }

    @Test fun signsOutWithTheBearerToken() =
        runTest {
            val (auth, transport) = authenticator { StubTransport.Answer.json("""{"success":true}""") }
            auth.signOut(Credentials("ses_1", auth.server, "ada@acme.com"))
            val call = transport.calls.first()
            assertEquals("/api/auth/sign-out", call.path)
            assertEquals("ses_1", call.bearer)
        }

    @Test fun aSignOutThatFailsStillReturns() =
        runTest {
            val auth = Authenticator(SERVER, StubTransport { throw java.io.IOException("offline") })
            try {
                auth.signOut(Credentials("ses_1", auth.server, "ada@acme.com"))
            } catch (error: Exception) {
                fail("Signing out threw $error")
            }
        }
}
