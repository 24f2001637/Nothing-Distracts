package com.example.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Local authenticated encryption contract for persisting app configuration at rest.
 * Notification contents themselves are never read or stored anywhere.
 */
interface StorageCipher {
    val isEncryptionActive: Boolean
    fun encrypt(plaintext: String): String
    fun decrypt(storedValue: String): String?
}

/**
 * Hardware-backed Android Keystore AES-256-GCM cipher.
 * - Generates a non-exportable 256-bit AES key inside AndroidKeyStore.
 * - Uses a fresh random 96-bit IV per write and a 128-bit GCM authentication tag.
 * - Transparently reads legacy unencrypted JSON values during first upgrade.
 */
class AndroidKeystoreCipher(
    private val keyAlias: String = DEFAULT_KEY_ALIAS
) : StorageCipher {

    @Volatile
    private var keyReady: Boolean = false

    init {
        keyReady = getOrCreateSecretKey() != null
    }

    override val isEncryptionActive: Boolean
        get() = keyReady

    override fun encrypt(plaintext: String): String {
        val secretKey = getOrCreateSecretKey() ?: return plaintext
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))

            val combined = ByteArray(iv.size + ciphertext.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)

            keyReady = true
            ENVELOPE_PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP)
        } catch (_: Throwable) {
            keyReady = false
            plaintext
        }
    }

    override fun decrypt(storedValue: String): String? {
        if (!storedValue.startsWith(ENVELOPE_PREFIX)) {
            // Backward-compatible read for pre-encryption plaintext JSON
            return storedValue
        }
        val secretKey = getOrCreateSecretKey() ?: return null
        return try {
            val payload = Base64.decode(
                storedValue.removePrefix(ENVELOPE_PREFIX),
                Base64.NO_WRAP
            )
            if (payload.size <= GCM_IV_LENGTH_BYTES) return null

            val iv = payload.copyOfRange(0, GCM_IV_LENGTH_BYTES)
            val ciphertext = payload.copyOfRange(GCM_IV_LENGTH_BYTES, payload.size)

            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            val plainBytes = cipher.doFinal(ciphertext)
            String(plainBytes, Charsets.UTF_8)
        } catch (_: Throwable) {
            null
        }
    }

    @Synchronized
    private fun getOrCreateSecretKey(): SecretKey? {
        return try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = keyStore.getKey(keyAlias, null) as? SecretKey
            if (existing != null) return existing

            val keyGenerator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                ANDROID_KEYSTORE
            )
            val spec = KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()

            keyGenerator.init(spec)
            keyGenerator.generateKey()
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val DEFAULT_KEY_ALIAS = "nothing_distracts_local_vault_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_LENGTH_BYTES = 12
        private const val GCM_TAG_LENGTH_BITS = 128
        internal const val ENVELOPE_PREFIX = "enc_v1:"
    }
}

/**
 * Deterministic pass-through cipher for JVM unit tests without AndroidKeyStore hardware.
 */
object PassThroughStorageCipher : StorageCipher {
    override val isEncryptionActive: Boolean = false
    override fun encrypt(plaintext: String): String = plaintext
    override fun decrypt(storedValue: String): String = storedValue
}
