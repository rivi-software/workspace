package software.rivi.workspace

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import software.rivi.workspace.features.signin.SignInModel
import software.rivi.workspace.kit.auth.Authenticator
import software.rivi.workspace.kit.auth.Credentials
import software.rivi.workspace.kit.auth.SecondFactor

class SignInModelTest {
    private val health = StubTransport.Answer(body = """{"ok":true,"app":"Acme Workspace","mailDomain":"acme.com"}""")

    private fun model(transport: StubTransport, address: String = "workspace.test"): SignInModel =
        SignInModel(address, allowsLocalHttp = false) { Authenticator(it, transport) }.apply {
            email.setTextAndPlaceCursorAtEnd("ada@acme.com")
            password.setTextAndPlaceCursorAtEnd("secret")
        }

    @Test fun signsInWithThePasswordAndForgetsIt() =
        runTest {
            val transport =
                StubTransport { request ->
                    when (request.url.path) {
                        "/api/health" -> health
                        "/api/auth/sign-in/email" -> StubTransport.Answer(body = """{"token":"ses_1"}""", headers = listOf("set-auth-token" to "ses_1"))
                        else -> StubTransport.Answer(body = """{"user":{}}""")
                    }
                }
            val model = model(transport)
            var kept: Credentials? = null
            assertTrue(model.canSubmit)
            model.signIn { kept = it }
            assertEquals("ses_1", kept?.token)
            assertEquals("https://workspace.test", kept?.server.toString())
            assertEquals("Acme Workspace", model.workspaceName)
            assertEquals("", model.password.text.toString())
            assertNull(model.error)
            assertFalse(model.busy)
        }

    @Test fun asksForTheCodeThenFinishesWithIt() =
        runTest {
            val transport =
                StubTransport { request ->
                    when (request.url.path) {
                        "/api/health" -> health
                        "/api/auth/sign-in/email" ->
                            StubTransport.Answer(
                                body = """{"twoFactorRedirect":true}""",
                                headers = listOf("Set-Cookie" to "__Secure-workspace.two_factor=abc; Path=/; HttpOnly"),
                            )
                        "/api/auth/two-factor/verify-backup-code" -> StubTransport.Answer(headers = listOf("set-auth-token" to "ses_2"))
                        else -> StubTransport.Answer(status = 404)
                    }
                }
            val model = model(transport)
            var kept: Credentials? = null
            model.signIn { kept = it }
            assertNull(kept)
            assertNotNull(model.challenge)
            assertFalse("No code yet", model.canSubmit)
            model.factor = SecondFactor.BackupCode
            model.code.setTextAndPlaceCursorAtEnd("abcd-efgh")
            model.verify { kept = it }
            assertEquals("ses_2", kept?.token)
            assertNull(model.challenge)
            assertEquals("__Secure-workspace.two_factor=abc", transport.requests.last().header("Cookie"))
        }

    @Test fun startingOverLeavesTheCode() =
        runTest {
            val transport =
                StubTransport { request ->
                    if (request.url.path == "/api/health") {
                        health
                    } else {
                        StubTransport.Answer(body = """{"twoFactorRedirect":true}""", headers = listOf("Set-Cookie" to "workspace.two_factor=x"))
                    }
                }
            val model = model(transport)
            model.signIn {}
            model.code.setTextAndPlaceCursorAtEnd("123")
            model.startOver()
            assertNull(model.challenge)
            assertEquals("", model.code.text.toString())
        }

    @Test fun saysWhatWentWrongInThePersonsWords() =
        runTest {
            val wrong =
                model(StubTransport { request -> if (request.url.path == "/api/health") health else StubTransport.Answer(status = 401) })
            wrong.signIn {}
            assertEquals("That address and password don't match. Check both and try again.", wrong.error)

            val unreachable = model(StubTransport { throw IOException("Failed to connect") })
            unreachable.signIn {}
            assertEquals("Couldn’t reach workspace.test. Check the address and your connection.", unreachable.error)

            val notAWorkspace = model(StubTransport { StubTransport.Answer(status = 200, body = "<html>") })
            notAWorkspace.signIn {}
            assertEquals("workspace.test doesn’t answer as a workspace. Check the address.", notAWorkspace.error)

            val insecure = model(StubTransport { health }, address = "http://workspace.example.com")
            insecure.signIn {}
            assertEquals("The workspace must be served over HTTPS. Start the address with https://.", insecure.error)
        }

    @Test fun waitsForEveryField() {
        val model = SignInModel("", allowsLocalHttp = false)
        assertFalse(model.canSubmit)
        model.address.setTextAndPlaceCursorAtEnd("workspace.test")
        model.email.setTextAndPlaceCursorAtEnd("ada@acme.com")
        assertFalse(model.canSubmit)
        model.password.setTextAndPlaceCursorAtEnd("secret")
        assertTrue(model.canSubmit)
    }
}
