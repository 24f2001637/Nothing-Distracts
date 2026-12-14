package com.example.notification

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import com.example.model.InstalledAppInfo
import com.example.shizuku.ShizukuControllerImpl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class InstalledAppsProvider(private val context: Context) {

    private val excludedPackages = setOf(
        context.packageName,
        ShizukuControllerImpl.SHIZUKU_PACKAGE_NAME
    )

    suspend fun loadInstalledApps(): List<InstalledAppInfo> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val launchIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

        // Combine launcher activities and installed user apps to ensure reliable discovery across OEMs
        val launcherPackages = pm.queryIntentActivities(launchIntent, PackageManager.MATCH_ALL)
            .mapNotNull { it.activityInfo?.packageName }
            .toSet()

        val installedApps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
        val result = mutableListOf<InstalledAppInfo>()
        val seen = HashSet<String>()

        for (appInfo in installedApps) {
            val pkg = appInfo.packageName
            if (pkg in excludedPackages || !seen.add(pkg)) continue

            val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
            val isLauncherApp = pkg in launcherPackages
            val isSocial = SocialMediaCatalog.isSocialMediaApp(pkg, appInfo)

            // Show all launchable apps + known social apps (even if pre-installed like YouTube)
            if (!isLauncherApp && !isSocial) continue

            val label = try {
                pm.getApplicationLabel(appInfo).toString().ifBlank { pkg }
            } catch (_: Exception) {
                pkg
            }

            result.add(
                InstalledAppInfo(
                    packageName = pkg,
                    label = label,
                    isSocialMedia = isSocial,
                    isSystemApp = isSystem
                )
            )
        }

        result.sortedWith(
            compareByDescending<InstalledAppInfo> { it.isSocialMedia }
                .thenBy { it.label.lowercase() }
        )
    }

    fun loadAppIcon(packageName: String): Drawable? {
        return try {
            context.packageManager.getApplicationIcon(packageName)
        } catch (_: Exception) {
            null
        }
    }
}
