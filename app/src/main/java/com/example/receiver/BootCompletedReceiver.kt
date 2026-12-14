package com.example.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.NothingDistractsApp
import com.example.widget.WidgetUpdater
import com.example.worker.FocusTimerScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Restores persisted focus timer schedules and synchronizes Glance home screen widgets
 * across device reboots and app updates.
 */
class BootCompletedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as? NothingDistractsApp ?: return@launch
                val state = app.settingsRepository.currentState()
                val timerEnd = state.focusTimerEndEpochMs

                if (state.isSilenced && timerEnd != null) {
                    val remainingMs = timerEnd - System.currentTimeMillis()
                    if (remainingMs <= 0L) {
                        // Timer expired while device was off — attempt immediate restoration
                        app.controlEngine.restoreAllNotifications()
                        app.settingsRepository.setFocusTimerEnd(null)
                    } else {
                        FocusTimerScheduler.scheduleRestoreIn(context, remainingMs)
                    }
                }

                WidgetUpdater.updateAllWidgets(context)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
