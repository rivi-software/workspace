package software.rivi.workspace.app

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.SerializationException
import software.rivi.workspace.kit.auth.Credentials
import software.rivi.workspace.kit.auth.TokenStore
import software.rivi.workspace.kit.models.WorkspaceJson

/** Seals and opens bytes; the Keystore's AES-GCM in the app, a stand-in in tests. */
interface SealingBox {
    fun seal(plain: ByteArray): ByteArray

    fun open(sealed: ByteArray): ByteArray
}

/**
 * The sign-in kept on the phone: the credentials as JSON, sealed by [box], in one file of the app's private storage
 * that no backup takes. Nothing else holds the token. A file that no longer opens (the key went with a reset of the
 * lock screen, or the bytes are damaged) counts as no sign-in and is removed, so the person simply signs in again.
 */
class KeystoreTokenStore(private val file: File, private val box: SealingBox = KeystoreBox()) : TokenStore {
    private val lock = Any()

    override fun load(): Credentials? =
        synchronized(lock) {
            if (!file.exists()) return null
            try {
                decode(box.open(file.readBytes()))
            } catch (_: GeneralSecurityException) {
                forget()
            } catch (_: IOException) {
                forget()
            } catch (_: SerializationException) {
                forget()
            } catch (_: IllegalArgumentException) {
                forget()
            }
        }

    override fun save(credentials: Credentials) {
        synchronized(lock) {
            val sealed = box.seal(encode(credentials))
            // Written beside, then moved over, so a crash mid-write never leaves half a file.
            val next = File(file.parentFile, file.name + ".new")
            next.writeBytes(sealed)
            if (!next.renameTo(file)) {
                next.delete()
                throw IOException("The sign-in could not be kept on this phone.")
            }
        }
    }

    override fun clear() {
        synchronized(lock) { file.delete() }
    }

    private fun forget(): Credentials? {
        file.delete()
        return null
    }

    companion object {
        fun encode(credentials: Credentials): ByteArray =
            WorkspaceJson.encodeToString(Credentials.serializer(), credentials).encodeToByteArray()

        fun decode(bytes: ByteArray): Credentials = WorkspaceJson.decodeFromString(Credentials.serializer(), bytes.decodeToString())
    }
}

/**
 * AES-256-GCM under a key the Android Keystore makes and keeps: the key never leaves it, so the sealed file is useless
 * off this phone. Each seal draws a fresh IV, written before the ciphertext with its length.
 */
class KeystoreBox(private val alias: String = "software.rivi.workspace.session") : SealingBox {
    override fun seal(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        val sealed = cipher.doFinal(plain)
        return ByteBuffer.allocate(1 + iv.size + sealed.size).put(iv.size.toByte()).put(iv).put(sealed).array()
    }

    override fun open(sealed: ByteArray): ByteArray {
        if (sealed.isEmpty()) throw GeneralSecurityException("Nothing sealed")
        val ivLength = sealed[0].toInt()
        if (ivLength !in 12..16 || sealed.size <= 1 + ivLength) throw GeneralSecurityException("Not a sealed sign-in")
        val existing = existingKey() ?: throw GeneralSecurityException("The key is gone")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, existing, GCMParameterSpec(TAG_BITS, sealed, 1, ivLength))
        return cipher.doFinal(sealed, 1 + ivLength, sealed.size - 1 - ivLength)
    }

    private fun existingKey(): SecretKey? {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        return (store.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey
    }

    private fun key(): SecretKey =
        existingKey()
            ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
                init(
                    KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build(),
                )
                generateKey()
            }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
    }
}
