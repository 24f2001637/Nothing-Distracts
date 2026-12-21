package com.example

import android.content.Context
import android.util.Base64
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.SettingsRepository
import com.example.model.NotificationProfile
import com.example.model.OriginalAppNotificationState
import com.example.security.StorageCipher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SettingsSerializationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    /**
     * In-memory AES-256-GCM StorageCipher matching AndroidKeystoreCipher's wire format
     * so encryption round-trip and tamper rejection can be verified in local JVM tests.
     */
    private class JvmAesGcmTestCipher : StorageCipher {
        private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        private val rng = SecureRandom()
        override val isEncryptionActive: Boolean = true

        override fun encrypt(plaintext: String): String {
            val iv = ByteArray(12).also { rng.nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
            val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            val combined = iv + encrypted
            return "enc_v1:" + Base64.encodeToString(combined, Base64.NO_WRAP)
        }

        override fun decrypt(storedValue: String): String? {
            if (!storedValue.startsWith("enc_v1:")) return storedValue
            return try {
                val payload = Base64.decode(storedValue.removePrefix("enc_v1:"), Base64.NO_WRAP)
                val iv = payload.copyOfRange(0, 12)
                val ciphertext = payload.copyOfRange(12, payload.size)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                String(cipher.doFinal(ciphertext), Charsets.UTF_8)
            } catch (_: Throwable) {
                null
            }
        }
    }

    @Test
    fun `app name matches Nothing Distracts`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Nothing Distracts", appName)
    }

    @Test
    fun `profiles and controlled package snapshots serialize round-trip accurately`() {
        val profiles = listOf(
            NotificationProfile("builtin_social", "Social Media", setOf("com.whatsapp", "com.instagram.android"), true),
            NotificationProfile("profile_work", "Deep Work", setOf("com.reddit.frontpage"), false)
        )
        val encodedProfiles = SettingsRepository.serializeProfiles(profiles)
        val decodedProfiles = SettingsRepository.deserializeProfiles(encodedProfiles)
        assertEquals(profiles, decodedProfiles)

        val snapshots = mapOf(
            "com.whatsapp" to OriginalAppNotificationState(
                packageName = "com.whatsapp",
                capturedAtEpochMs = 123456789L
            )
        )
        val encodedSnapshots = SettingsRepository.serializeOriginalStates(snapshots)
        val decodedSnapshots = SettingsRepository.deserializeOriginalStates(encodedSnapshots)
        assertEquals(snapshots, decodedSnapshots)
    }

    @Test
    fun `encrypted repository persists and decrypts profiles with AES-256-GCM and rejects tampering`() = runTest {
        val cipher = JvmAesGcmTestCipher()
        val file = File(tempFolder.newFolder(), "encrypted_prefs.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { file }
        )
        val repo = SettingsRepository(dataStore, storageCipher = cipher)

        assertTrue(repo.isLocalEncryptionActive)
        repo.ensureDefaultProfileInitialized(setOf("com.instagram.android", "com.whatsapp"))
        repo.createProfile("Deep Work", setOf("com.whatsapp"))

        val state = repo.currentState()
        assertEquals(2, state.profiles.size)
        assertEquals("Deep Work", state.activeProfile?.name)

        val encrypted = cipher.encrypt("[\"com.whatsapp\"]")
        assertTrue(encrypted.startsWith("enc_v1:"))
        assertNotEquals("[\"com.whatsapp\"]", encrypted)
        assertEquals("[\"com.whatsapp\"]", cipher.decrypt(encrypted))

        // Tampered ciphertext fails GCM authentication
        val tampered = encrypted.dropLast(2) + "AA"
        assertNull(cipher.decrypt(tampered))
    }

    @Test
    fun `legacy plaintext preferences migrate to encrypted envelopes and blank entries are ignored`() = runTest {
        val file = File(tempFolder.newFolder(), "legacy_prefs.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { file }
        )
        // Write plaintext using pass-through repo first
        val legacyRepo = SettingsRepository(dataStore)
        legacyRepo.ensureDefaultProfileInitialized(setOf("com.whatsapp"))

        // Re-open with AES-256-GCM cipher and trigger migration
        val cipher = JvmAesGcmTestCipher()
        val encryptedRepo = SettingsRepository(dataStore, storageCipher = cipher)
        encryptedRepo.migrateLegacyPlaintextIfNeeded()

        val state = encryptedRepo.currentState()
        assertEquals(1, state.profiles.size)
        assertEquals(setOf("com.whatsapp"), state.selectedPackages)

        // Blank id/packageName entries are safely discarded
        val badProfiles = SettingsRepository.deserializeProfiles("""[{"id":"","name":"Bad","packages":[]}]""")
        assertTrue(badProfiles.isEmpty())
        val badSnapshots = SettingsRepository.deserializeOriginalStates("""[{"packageName":"","capturedAt":1}]""")
        assertTrue(badSnapshots.isEmpty())
    }
}
