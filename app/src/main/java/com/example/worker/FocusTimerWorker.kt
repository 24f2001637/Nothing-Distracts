package com.example.worker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.NothingDistractsApp
import com.example.R
import com.example.widget.WidgetUpdater
import java.util.concurrent.TimeUnit

class FocusTimerWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? NothingDistractsApp ?: return Result.failure()
        val state = app.settingsRepository.currentState()

        if (!state.isSilenced) {
            app.settingsRepository.setFocusTimerEnd(null)
            WidgetUpdater.updateAllWidgets(applicationContext)
            return Result.success()
        }

        val result = app.controlEngine.restoreAllNotifications()
        app.settingsRepository.setFocusTimerEnd(null)
        WidgetUpdater.updateAllWidgets(applicationContext)

        if (result.succeededCount > 0 || result.isCompleteSuccess) {
            postTimerCompleteNotification(applicationContext, result.succeededCount)
        }

        return if (result.isTotalFailure && result.totalRequested > 0) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    private fun postTimerCompleteNotification(context: Context, restoredCount: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.timer_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.timer_channel_desc)
            }
            manager.createNotificationChannel(channel)
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_bell_active)
            .setContentTitle(context.getString(R.string.timer_finished_title))
            .setContentText(context.getString(R.string.timer_finished_body, restoredCount))
            .setAutoCancel(true)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Permission revoked concurrently
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "nothing_distracts_focus_timer"
        private const val CHANNEL_ID = "focus_timer_status"
        private const val NOTIFICATION_ID = 7192
    }
}

object FocusTimerScheduler {

    fun scheduleRestoreIn(context: Context, delayMillis: Long) {
        val safeDelay = delayMillis.coerceAtLeast(1_000L)
        val request = OneTimeWorkRequestBuilder<FocusTimerWorker>()
            .setInitialDelay(safeDelay, TimeUnit.MILLISECONDS)
            .build()

        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            FocusTimerWorker.UNIQUE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(FocusTimerWorker.UNIQUE_WORK_NAME)
    }
}
