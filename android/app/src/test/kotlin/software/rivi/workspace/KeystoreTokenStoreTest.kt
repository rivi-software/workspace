package software.rivi.workspace

import java.io.File
import java.net.URI
import java.nio.file.Files
import java.security.GeneralSecurityException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import software.rivi.workspace.app.KeystoreTokenStore
import software.rivi.workspace.app.SealingBox
import software.rivi.workspace.kit.auth.Credentials

/** A stand-in for the Keystore: a mark, then the bytes turned over, so a test can tell sealed from plain. */
private class FakeBox : SealingBox {
    var broken = false

    override fun seal(plain: ByteArray): ByteArray = byteArrayOf(7) + plain.map { (it.toInt() xor 0x5A).toByte() }

    override fun open(sealed: ByteArray): ByteArray {
        if (broken || sealed.firstOrNull() != 7.toByte()) throw GeneralSecurityException("Cannot open")
        return sealed.drop(1).map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
    }
}

class KeystoreTokenStoreTest {
    private val credentials = Credentials("ses_secret_token", URI("https://workspace.example.com"), "ada@example.com")

    private fun file(): File = File(Files.createTempDirectory("store").toFile(), "session.bin")

    @Test fun keepsTheSignInSealedAndReadsItBack() {
        val file = file()
        val store = KeystoreTokenStore(file, FakeBox())
        assertNull(store.load())
        store.save(credentials)
        assertFalse("The token never lies in the file as it is", file.readBytes().decodeToString().contains("ses_secret_token"))
        assertEquals(credentials, KeystoreTokenStore(file, FakeBox()).load())
        store.clear()
        assertNull(store.load())
        assertFalse(file.exists())
    }

    @Test fun forgetsASignInThatNoLongerOpens() {
        val file = file()
        val box = FakeBox()
        val store = KeystoreTokenStore(file, box)
        store.save(credentials)
        box.broken = true
        assertNull(store.load())
        assertFalse(file.exists())

        file.writeBytes(byteArrayOf(7, 1, 2, 3))
        box.broken = false
        assertNull("Damaged bytes count as no sign-in", store.load())
        assertFalse(file.exists())
    }

    @Test fun encodesTheCredentialsAsJson() {
        val text = KeystoreTokenStore.encode(credentials).decodeToString()
        assertTrue(text.contains("\"server\":\"https://workspace.example.com\""))
        assertEquals(credentials, KeystoreTokenStore.decode(text.encodeToByteArray()))
    }
}
