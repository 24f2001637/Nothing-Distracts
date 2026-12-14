package com.example

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.example.data.SettingsRepository
import com.example.model.AppOpsMode
import com.example.model.ControlEngineType
import com.example.model.ShizukuCapabilities
import com.example.model.ShizukuStatus
import com.example.notification.NotificationControlEngine
import com.example.notification.SocialMediaCatalog
import com.example.shizuku.PrivilegedNotificationController
import com.example.shizuku.ShizukuNotificationUserService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    private class FakeShizukuController(
        initialStatus: ShizukuStatus = ShizukuStatus.Ready(13, null),
        initialModes: MutableMap<String, AppOpsMode> = mutableMapOf(),
        initialPerms: MutableMap<String, Boolean> = mutableMapOf()
    ) : PrivilegedNotificationController {

        val mutableStatus = MutableStateFlow(initialStatus)
        override val shizukuStatus: StateFlow<ShizukuStatus> = mutableStatus

        val appOpsModes: MutableMap<String, AppOpsMode> = initialModes
        val runtimePermissions: MutableMap<String, Boolean> = initialPerms
        val touchedPackages = mutableSetOf<String>()
        val failingPackages = mutableSetOf<String>()

        override fun refreshStatus() {}
        override fun requestShizukuPermission() {}
        override fun launchShizukuManager(): Boolean = true
        override suspend fun probeCapabilities(): ShizukuCapabilities? = null

        override suspend fun getAppOpsMode(packageName: String): AppOpsMode {
            touchedPackages.add(packageName)
            return appOpsModes[packageName] ?: AppOpsMode.DEFAULT
        }

        override suspend fun setAppOpsMode(packageName: String, mode: AppOpsMode): Boolean {
            touchedPackages.add(packageName)
            if (packageName in failingPackages) return false
            appOpsModes[packageName] = mode
            return true
        }

        override suspend fun getRuntimeNotificationPermission(packageName: String): Boolean? {
            touchedPackages.add(packageName)
            return runtimePermissions[packageName]
        }

        override suspend fun setRuntimeNotificationPermission(
            packageName: String,
            grant: Boolean
        ): Boolean {
            touchedPackages.add(packageName)
            if (packageName in failingPackages) return false
            runtimePermissions[packageName] = grant
            return true
        }

        override fun release() {}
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
    fun `preserves original states accurately and never modifies unselected apps`() = runTest {
        val repo = createRepository()
        val selected = setOf(
            "com.instagram.android",   // originally ALLOW
            "com.whatsapp",            // originally DEFAULT
            "com.reddit.frontpage"     // originally already muted (IGNORE) by user
        )
        val unselectedApp = "com.google.android.gm"
        repo.ensureDefaultProfileInitialized(selected)

        val fakeShizuku = FakeShizukuController(
            initialModes = mutableMapOf(
                "com.instagram.android" to AppOpsMode.ALLOW,
                "com.whatsapp" to AppOpsMode.DEFAULT,
                "com.reddit.frontpage" to AppOpsMode.IGNORE,
                unselectedApp to AppOpsMode.ALLOW
            )
        )
        val engine = NotificationControlEngine(
            repository = repo,
            shizukuController = fakeShizuku,
            isFallbackListenerEnabled = { false },
            nowProvider = { 1_000L }
        )

        // 1. Silence selected packages
        val silenceResult = engine.silenceSelectedPackages()
        assertTrue(silenceResult.isCompleteSuccess)
        assertEquals(3, silenceResult.succeededCount)
        assertEquals(ControlEngineType.SHIZUKU_APPOPS, silenceResult.engineUsed)
        assertTrue(repo.currentState().isSilenced)

        // All selected apps are now effectively blocked
        assertEquals(AppOpsMode.IGNORE, fakeShizuku.appOpsModes["com.instagram.android"])
        assertEquals(AppOpsMode.IGNORE, fakeShizuku.appOpsModes["com.whatsapp"])
        assertEquals(AppOpsMode.IGNORE, fakeShizuku.appOpsModes["com.reddit.frontpage"])

        // Unselected app was NEVER touched
        assertFalse(unselectedApp in fakeShizuku.touchedPackages)
        assertEquals(AppOpsMode.ALLOW, fakeShizuku.appOpsModes[unselectedApp])

        // 2. Restore original settings
        val restoreResult = engine.restoreAllNotifications()
        assertTrue(restoreResult.isCompleteSuccess)
        assertFalse(repo.currentState().isSilenced)
        assertTrue(repo.currentState().originalStates.isEmpty())

        // Verify exact restoration: Reddit stays IGNORE because it was muted before!
        assertEquals(AppOpsMode.ALLOW, fakeShizuku.appOpsModes["com.instagram.android"])
        assertEquals(AppOpsMode.DEFAULT, fakeShizuku.appOpsModes["com.whatsapp"])
        assertEquals(AppOpsMode.IGNORE, fakeShizuku.appOpsModes["com.reddit.frontpage"])
        assertFalse(unselectedApp in fakeShizuku.touchedPackages)
    }

    @Test
    fun `never simulates blocking when neither Shizuku nor fallback listener is ready`() = runTest {
        val repo = createRepository()
        repo.ensureDefaultProfileInitialized(setOf("com.instagram.android", "com.whatsapp"))

        val fakeShizuku = FakeShizukuController(initialStatus = ShizukuStatus.NotRunning)
        val engine = NotificationControlEngine(
            repository = repo,
            shizukuController = fakeShizuku,
            isFallbackListenerEnabled = { false }
        )

        val result = engine.toggleBlocking()
        assertTrue(result.isTotalFailure)
        assertEquals(ControlEngineType.NONE, result.engineUsed)
        assertFalse(repo.currentState().isSilenced)
        assertTrue(fakeShizuku.touchedPackages.isEmpty())
    }

    @Test
    fun `handles partial restore failure by retaining failed snapshots for retry`() = runTest {
        val repo = createRepository()
        repo.ensureDefaultProfileInitialized(setOf("com.instagram.android", "com.snapchat.android"))

        val fakeShizuku = FakeShizukuController(
            initialModes = mutableMapOf(
                "com.instagram.android" to AppOpsMode.ALLOW,
                "com.snapchat.android" to AppOpsMode.ALLOW
            )
        )
        val engine = NotificationControlEngine(
            repository = repo,
            shizukuController = fakeShizuku,
            isFallbackListenerEnabled = { false }
        )

        assertTrue(engine.silenceSelectedPackages().isCompleteSuccess)

        // Simulate Snapchat failing during restore
        fakeShizuku.failingPackages.add("com.snapchat.android")
        val partialRestore = engine.restoreAllNotifications()

        assertTrue(partialRestore.isPartialSuccess)
        assertEquals(1, partialRestore.succeededCount)
        assertEquals(1, partialRestore.failures.size)
        // Instagram restored, Snapchat retained in snapshot so state is never lost
        assertEquals(AppOpsMode.ALLOW, fakeShizuku.appOpsModes["com.instagram.android"])
        assertTrue(repo.currentState().isSilenced)
        assertEquals(setOf("com.snapchat.android"), repo.currentState().originalStates.keys)

        // Retry after transient failure clears
        fakeShizuku.failingPackages.clear()
        val retryRestore = engine.restoreAllNotifications()
        assertTrue(retryRestore.isCompleteSuccess)
        assertFalse(repo.currentState().isSilenced)
        assertEquals(AppOpsMode.ALLOW, fakeShizuku.appOpsModes["com.snapchat.android"])
    }

    @Test
    fun `deselecting an app while silenced immediately restores only that app`() = runTest {
        val repo = createRepository()
        repo.ensureDefaultProfileInitialized(setOf("com.instagram.android", "com.whatsapp"))

        val fakeShizuku = FakeShizukuController(
            initialModes = mutableMapOf(
                "com.instagram.android" to AppOpsMode.ALLOW,
                "com.whatsapp" to AppOpsMode.ALLOW,
                "org.telegram.messenger" to AppOpsMode.DEFAULT
            )
        )
        val engine = NotificationControlEngine(
            repository = repo,
            shizukuController = fakeShizuku,
            isFallbackListenerEnabled = { false }
        )

        engine.silenceSelectedPackages()
        assertEquals(AppOpsMode.IGNORE, fakeShizuku.appOpsModes["com.instagram.android"])
        assertEquals(AppOpsMode.IGNORE, fakeShizuku.appOpsModes["com.whatsapp"])

        // User removes WhatsApp and adds Telegram while blocking is active
        val newSelection = setOf("com.instagram.android", "org.telegram.messenger")
        repo.updateActiveProfilePackages(newSelection)
        engine.syncSelectionChangeWhileSilenced(newSelection)

        assertEquals(AppOpsMode.ALLOW, fakeShizuku.appOpsModes["com.whatsapp"])
        assertEquals(AppOpsMode.IGNORE, fakeShizuku.appOpsModes["com.instagram.android"])
        assertEquals(AppOpsMode.IGNORE, fakeShizuku.appOpsModes["org.telegram.messenger"])
    }

    @Test
    fun `strict mode revokes and accurately restores runtime POST_NOTIFICATIONS permission`() = runTest {
        val repo = createRepository()
        repo.ensureDefaultProfileInitialized(setOf("com.instagram.android", "com.twitter.android"))
        repo.setStrictPermissionMode(true)

        val fakeShizuku = FakeShizukuController(
            initialModes = mutableMapOf(
                "com.instagram.android" to AppOpsMode.ALLOW,
                "com.twitter.android" to AppOpsMode.ALLOW
            ),
            initialPerms = mutableMapOf(
                "com.instagram.android" to true,
                "com.twitter.android" to false // already denied before blocking
            )
        )
        val engine = NotificationControlEngine(
            repository = repo,
            shizukuController = fakeShizuku,
            isFallbackListenerEnabled = { false }
        )

        val silence = engine.silenceSelectedPackages()
        assertTrue(silence.isCompleteSuccess)
        assertEquals(false, fakeShizuku.runtimePermissions["com.instagram.android"])
        assertEquals(false, fakeShizuku.runtimePermissions["com.twitter.android"])

        val restore = engine.restoreAllNotifications()
        assertTrue(restore.isCompleteSuccess)
        // Instagram re-granted; X stays denied because it was originally denied!
        assertEquals(true, fakeShizuku.runtimePermissions["com.instagram.android"])
        assertEquals(false, fakeShizuku.runtimePermissions["com.twitter.android"])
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

    @Test
    fun `shizuku command parser and package validator work reliably`() {
        assertTrue(ShizukuNotificationUserService.isValidPackageName("com.instagram.android"))
        assertFalse(ShizukuNotificationUserService.isValidPackageName("com.bad;rm -rf /"))
        assertFalse(ShizukuNotificationUserService.isValidPackageName("../etc/passwd"))

        assertEquals("ignore", ShizukuNotificationUserService.parseAppOpsOutput("Uid mode: ignore\nPOST_NOTIFICATION: ignore; time=+2m"))
        assertEquals("allow", ShizukuNotificationUserService.parseAppOpsOutput("POST_NOTIFICATION: allow; time=+5m"))
        assertEquals("default", ShizukuNotificationUserService.parseAppOpsOutput("No operations."))
    }
}
