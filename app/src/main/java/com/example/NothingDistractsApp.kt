package com.example

import android.app.Application
import com.example.data.SettingsRepository
import com.example.notification.AndroidDndVibrationController
import com.example.notification.DndVibrationController
import com.example.notification.FallbackNotificationBlockerService
import com.example.notification.InstalledAppsProvider
import com.example.notification.NotificationControlEngine

class NothingDistractsApp : Application() {

    lateinit var settingsRepository: SettingsRepository
        private set

    lateinit var installedAppsProvider: InstalledAppsProvider
        private set

    lateinit var dndVibrationController: DndVibrationController
        private set

    lateinit var controlEngine: NotificationControlEngine
        private set

    override fun onCreate() {
        super.onCreate()
        settingsRepository = SettingsRepository.getInstance(this)
        installedAppsProvider = InstalledAppsProvider(this)
        dndVibrationController = AndroidDndVibrationController(this)
        controlEngine = NotificationControlEngine(
            repository = settingsRepository,
            isListenerEnabled = { FallbackNotificationBlockerService.isEnabled(this) },
            dndController = dndVibrationController
        )
    }
}
