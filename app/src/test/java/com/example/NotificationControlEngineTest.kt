package com.example

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.example.data.SettingsRepository
import com.example.model.ControlEngineType
import com.example.notification.AndroidDndVibrationController
import com.example.notification.DndVibrationController
import com.example.notification.NotificationControlEngine
import com.example.notification.SocialMediaCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NotificationControlEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeDndController(
        var policyGranted: Boolean = true,
        var currentFilter: Int = AndroidDndVibrationController.FILTER_ALL
    ) : DndVibrationController {
        override fun isPolicyAccessGranted(): Boolean = policyGranted
        override fun getCurrentInterruptionFilter(): Int = currentFilter
        override fun setInterruptionFilter(filter: Int): Boolean {
            if (!policyGranted) return false
            currentFilter = filter
            return true
        }
    }

    private fun createRepository(): SettingsRepository {
        val file = File(tempFolder.newFolder(), "test_prefs.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { file }
        )
        return SettingsRepository(dataStore)
    }

    @Test
    fun `silences only selected packages and restores cleanly without affecting unselected apps`() = runTest {
        val repo = createRepository()
        val selected = setOf(
            "com.instagram.android",
            "com.whatsapp",
            "com.reddit.frontpage"
        )
        val unselectedApp = "com.google.android.gm"
        repo.ensureDefaultProfileInitialized(selected)

        val engine = NotificationControlEngine(
            repository = repo,
            isListenerEnabled = { true },
            nowProvider = { 1_000L }
        )

        // 1. Silence selected packages
        val silenceResult = engine.silenceSelectedPackages()
        assertTrue(silenceResult.isCompleteSuccess)
        assertEquals(3, silenceResult.succeededCount)
        assertEquals(ControlEngineType.NOTIFICATION_LISTENER, silenceResult.engineUsed)
        assertTrue(repo.currentState().isSilenced)
        assertEquals(selected, repo.currentState().originalStates.keys)
        assertFalse(unselectedApp in repo.currentState().originalStates.keys)

        // 2. Restore notifications
        val restoreResult = engine.restoreAllNotifications()
        assertTrue(restoreResult.isCompleteSuccess)
        assertFalse(repo.currentState().isSilenced)
        assertTrue(repo.currentState().originalStates.isEmpty())
    }

    @Test
    fun `mutes vibration via DND when enabled and restores exact prior filter on unmute`() = runTest {
        val repo = createRepository()
        repo.ensureDefaultProfileInitialized(setOf("com.instagram.android"))
        repo.setMuteVibrationWithDnd(true)

        val fakeDnd = FakeDndController(
            policyGranted = true,
            currentFilter = AndroidDndVibrationController.FILTER_ALL
        )
        val engine = NotificationControlEngine(
            repository = repo,
            isListenerEnabled = { true },
            dndController = fakeDnd
        )

        engine.silenceSelectedPackages()
        assertEquals(AndroidDndVibrationController.FILTER_PRIORITY, fakeDnd.currentFilter)
        assertEquals(AndroidDndVibrationController.FILTER_ALL, repo.currentState().previousInterruptionFilter)

        engine.restoreAllNotifications()
        assertEquals(AndroidDndVibrationController.FILTER_ALL, fakeDnd.currentFilter)
        assertNull(repo.currentState().previousInterruptionFilter)
    }

    @Test
    fun `never overwrites or disables user manually active DND mode`() = runTest {
        val repo = createRepository()
        repo.ensureDefaultProfileInitialized(setOf("com.whatsapp"))
        repo.setMuteVibrationWithDnd(true)

        val fakeDnd = FakeDndController(
            policyGranted = true,
            currentFilter = AndroidDndVibrationController.FILTER_PRIORITY
        )
        val engine = NotificationControlEngine(
            repository = repo,
            isListenerEnabled = { true },
            dndController = fakeDnd
        )

        engine.silenceSelectedPackages()
        assertNull(repo.currentState().previousInterruptionFilter)

        engine.restoreAllNotifications()
        // User's manual DND remains untouched
        assertEquals(AndroidDndVibrationController.FILTER_PRIORITY, fakeDnd.currentFilter)
    }

    @Test
    fun `never simulates blocking when Notification Access is not granted`() = runTest {
        val repo = createRepository()
        repo.ensureDefaultProfileInitialized(setOf("com.instagram.android", "com.whatsapp"))

        val engine = NotificationControlEngine(
            repository = repo,
            isListenerEnabled = { false }
        )

        val result = engine.toggleBlocking()
        assertTrue(result.isTotalFailure)
        assertEquals(ControlEngineType.NONE, result.engineUsed)
        assertFalse(repo.currentState().isSilenced)
        assertTrue(repo.currentState().originalStates.isEmpty())
    }

    @Test
    fun `editing selection while silenced updates active package set immediately`() = runTest {
        val repo = createRepository()
        repo.ensureDefaultProfileInitialized(setOf("com.instagram.android", "com.whatsapp"))

        val engine = NotificationControlEngine(
            repository = repo,
            isListenerEnabled = { true }
        )

        engine.silenceSelectedPackages()
        assertEquals(
            setOf("com.instagram.android", "com.whatsapp"),
            repo.currentState().originalStates.keys
        )

        val newSelection = setOf("com.instagram.android", "org.telegram.messenger")
        repo.updateActiveProfilePackages(newSelection)
        engine.syncSelectionChangeWhileSilenced(newSelection)

        assertTrue(repo.currentState().isSilenced)
        assertEquals(newSelection, repo.currentState().originalStates.keys)
        assertFalse("com.whatsapp" in repo.currentState().originalStates.keys)
    }

    @Test
    fun `social media catalog identifies all required major platforms`() {
        val requiredPackages = listOf(
            "com.instagram.android",
            "com.whatsapp",
            "com.facebook.katana",
            "com.snapchat.android",
            "org.telegram.messenger",
            "com.reddit.frontpage",
            "com.twitter.android",
            "com.google.android.youtube"
        )
        requiredPackages.forEach { pkg ->
            assertTrue("Expected $pkg to be detected as social media", SocialMediaCatalog.isSocialMediaApp(pkg))
        }
        assertFalse(SocialMediaCatalog.isSocialMediaApp("com.android.calculator2"))
    }
}
