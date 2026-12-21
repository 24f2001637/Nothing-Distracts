package com.example.notification

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import com.example.model.InstalledAppInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Loads launchable apps via MAIN/LAUNCHER intent queries (no QUERY_ALL_PACKAGES needed). */
class InstalledAppsProvider(private val context: Context) {

    suspend fun loadInstalledApps(): List<InstalledAppInfo> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val selfPkg = context.packageName
        val launchIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(
                launchIntent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(launchIntent, PackageManager.MATCH_ALL)
        }

        val result = mutableListOf<InstalledAppInfo>()
        val seen = HashSet<String>()

        for (resolveInfo in resolveInfos) {
            val activityInfo = resolveInfo.activityInfo ?: continue
            val appInfo = activityInfo.applicationInfo ?: continue
            val pkg = activityInfo.packageName ?: continue
            if (pkg == selfPkg || !seen.add(pkg)) continue

            val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
            val isSocial = SocialMediaCatalog.isSocialMediaApp(pkg, appInfo)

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

    suspend fun loadAppIconBitmap(packageName: String, maxSizePx: Int = 96): android.graphics.Bitmap? =
        withContext(Dispatchers.IO) {
            val drawable = loadAppIcon(packageName) ?: return@withContext null
            try {
                if (drawable is android.graphics.drawable.BitmapDrawable &&
                    drawable.bitmap != null &&
                    !drawable.bitmap.isRecycled
                ) {
                    drawable.bitmap
                } else {
                    val w = drawable.intrinsicWidth.takeIf { it > 0 }?.coerceAtMost(maxSizePx) ?: maxSizePx
                    val h = drawable.intrinsicHeight.takeIf { it > 0 }?.coerceAtMost(maxSizePx) ?: maxSizePx
                    val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
                    val canvas = android.graphics.Canvas(bmp)
                    drawable.setBounds(0, 0, w, h)
                    drawable.draw(canvas)
                    bmp
                }
            } catch (_: Throwable) {
                null
            }
        }
}
