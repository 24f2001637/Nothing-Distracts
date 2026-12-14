package com.example

import android.app.Application
import com.example.data.SettingsRepository
import com.example.notification.FallbackNotificationBlockerService
import com.example.notification.InstalledAppsProvider
import com.example.notification.NotificationControlEngine
import com.example.shizuku.PrivilegedNotificationController
import com.example.shizuku.ShizukuControllerImpl

class NothingDistractsApp : Application() {

    lateinit var settingsRepository: SettingsRepository
        private set

    lateinit var shizukuController: PrivilegedNotificationController
        private set

    lateinit var installedAppsProvider: InstalledAppsProvider
        private set

    lateinit var controlEngine: NotificationControlEngine
        private set

    override fun onCreate() {
        super.onCreate()
        settingsRepository = SettingsRepository.getInstance(this)
        shizukuController = ShizukuControllerImpl(this)
        installedAppsProvider = InstalledAppsProvider(this)
        controlEngine = NotificationControlEngine(
            repository = settingsRepository,
            shizukuController = shizukuController,
            isFallbackListenerEnabled = { FallbackNotificationBlockerService.isEnabled(this) }
        )
    }

    override fun onTerminate() {
        shizukuController.release()
        super.onTerminate()
    }
}
