package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.SettingsRepository
import com.example.model.AppOpsMode
import com.example.model.NotificationProfile
import com.example.model.OriginalAppNotificationState
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `app name matches Nothing Distracts`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Nothing Distracts", appName)
    }

    @Test
    fun `profiles and original state snapshots serialize round-trip accurately`() {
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
                originalAppOpsMode = AppOpsMode.ALLOW,
                originalRuntimePermissionGranted = true,
                strictPermissionRevoked = false,
                usedFallbackListener = false,
                capturedAtEpochMs = 123456789L
            )
        )
        val encodedSnapshots = SettingsRepository.serializeOriginalStates(snapshots)
        val decodedSnapshots = SettingsRepository.deserializeOriginalStates(encodedSnapshots)
        assertEquals(snapshots, decodedSnapshots)
    }
}
