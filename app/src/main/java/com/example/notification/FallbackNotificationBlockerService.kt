package com.example.notification

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import com.example.data.SettingsRepository
import com.example.model.ControlEngineType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Content-blind Android NotificationListenerService that silences notifications from the user's
 * selected applications using only standard Android APIs.
 *
 * Privacy guarantee:
 * - Strictly inspects ONLY `sbn.packageName` and `sbn.key`.
 * - NEVER reads, logs, stores, or transmits notification titles, text, icons, or extras.
 */
class FallbackNotificationBlockerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var fallbackActive: Boolean = false

    @Volatile
    private var muteEffectsActive: Boolean = false

    @Volatile
    private var silencedPackages: Set<String> = emptySet()

    @Volatile
    private var isConnected: Boolean = false

    override fun onCreate() {
        super.onCreate()
        val repository = SettingsRepository.getInstance(applicationContext)
        serviceScope.launch {
            repository.stateFlow.collectLatest { state ->
                val shouldBlockViaFallback =
                    state.isSilenced && state.activeEngine == ControlEngineType.FALLBACK_LISTENER
                val shouldMuteEffects = shouldBlockViaFallback && state.muteVibrationWithDnd
                fallbackActive = shouldBlockViaFallback
                muteEffectsActive = shouldMuteEffects
                silencedPackages = if (shouldBlockViaFallback) state.selectedPackages else emptySet()

                if (isConnected) {
                    applyNotificationEffectsHint(shouldMuteEffects)
                    if (shouldBlockViaFallback) {
                        dismissCurrentNotificationsFor(silencedPackages)
                    }
                }
            }
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        isConnected = true
        applyNotificationEffectsHint(muteEffectsActive)
        if (fallbackActive && silencedPackages.isNotEmpty()) {
            dismissCurrentNotificationsFor(silencedPackages)
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        isConnected = false
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn ?: return
        if (!fallbackActive) return
        // Inspect ONLY packageName and key; never read notification content
        if (notification.packageName in silencedPackages) {
            try {
                cancelNotification(notification.key)
            } catch (_: SecurityException) {
                // Listener access revoked concurrently
            }
        }
    }

    /**
     * Uses Android's official `requestListenerHints(HINT_HOST_DISABLE_NOTIFICATION_EFFECTS)` API
     * (API 24+) to ask the OS to suppress notification vibration and sound while leaving calls intact.
     */
    private fun applyNotificationEffectsHint(disableEffects: Boolean) {
        try {
            val desiredHints = if (disableEffects) {
                HINT_HOST_DISABLE_NOTIFICATION_EFFECTS
            } else {
                0
            }
            if (currentListenerHints != desiredHints) {
                requestListenerHints(desiredHints)
            }
        } catch (_: Throwable) {
            // Safe guard if system binder is temporarily unavailable
        }
    }

    private fun dismissCurrentNotificationsFor(packages: Set<String>) {
        if (packages.isEmpty()) return
        try {
            val active = activeNotifications ?: return
            for (sbn in active) {
                if (sbn.packageName in packages) {
                    cancelNotification(sbn.key)
                }
            }
        } catch (_: Exception) {
            // Safe guard if system binder temporarily unavailable
        }
    }

    override fun onDestroy() {
        if (isConnected && muteEffectsActive) {
            applyNotificationEffectsHint(false)
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        fun isEnabled(context: Context): Boolean {
            val enabledPackages = NotificationManagerCompat.getEnabledListenerPackages(context)
            if (context.packageName in enabledPackages) return true

            val flat = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ) ?: return false
            val componentName = ComponentName(context, FallbackNotificationBlockerService::class.java)
            return flat.contains(componentName.flattenToString()) ||
                flat.contains(componentName.flattenToShortString())
        }

        fun createSettingsIntent(): Intent {
            return Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }
}
