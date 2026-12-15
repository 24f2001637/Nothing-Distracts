package com.example.notification

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings

/**
 * Abstraction over Android's official Do Not Disturb (Notification Policy) API to completely
 * suppress notification vibration & sound while silencing is active, and restore the user's
 * exact prior interruption filter when silencing ends.
 */
interface DndVibrationController {
    fun isPolicyAccessGranted(): Boolean
    fun getCurrentInterruptionFilter(): Int
    fun setInterruptionFilter(filter: Int): Boolean
}

class AndroidDndVibrationController(
    private val context: Context
) : DndVibrationController {

    private val notificationManager: NotificationManager?
        get() = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

    override fun isPolicyAccessGranted(): Boolean {
        return try {
            notificationManager?.isNotificationPolicyAccessGranted == true
        } catch (_: Throwable) {
            false
        }
    }

    override fun getCurrentInterruptionFilter(): Int {
        return try {
            notificationManager?.currentInterruptionFilter
                ?: NotificationManager.INTERRUPTION_FILTER_UNKNOWN
        } catch (_: Throwable) {
            NotificationManager.INTERRUPTION_FILTER_UNKNOWN
        }
    }

    override fun setInterruptionFilter(filter: Int): Boolean {
        val nm = notificationManager ?: return false
        if (!isPolicyAccessGranted()) return false
        return try {
            nm.setInterruptionFilter(filter)
            true
        } catch (_: SecurityException) {
            false
        } catch (_: Throwable) {
            false
        }
    }

    companion object {
        const val FILTER_ALL = NotificationManager.INTERRUPTION_FILTER_ALL
        const val FILTER_PRIORITY = NotificationManager.INTERRUPTION_FILTER_PRIORITY
        const val FILTER_UNKNOWN = NotificationManager.INTERRUPTION_FILTER_UNKNOWN

        fun createPolicySettingsIntent(): Intent {
            return Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }
}
