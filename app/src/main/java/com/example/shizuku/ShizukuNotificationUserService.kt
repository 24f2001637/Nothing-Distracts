package com.example.shizuku

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import androidx.annotation.Keep
import java.io.BufferedReader
import java.io.InputStreamReader
import kotlin.system.exitProcess

/**
 * Privileged Shizuku UserService executed inside Shizuku's UID 2000 (ADB shell) or UID 0 (root) process.
 *
 * Uses Android's `cmd appops` (API 28+) / `appops` (API 24-27) for POST_NOTIFICATION control so
 * existing notification channels and per-channel user preferences are strictly preserved without
 * killing target applications. Optionally supports `pm revoke`/`pm grant` for POST_NOTIFICATIONS
 * on Android 13+ (API 33+) when Strict Mode is enabled.
 */
@Keep
class ShizukuNotificationUserService : IShizukuNotificationService.Stub {

    private val context: Context?

    @Keep
    constructor() {
        this.context = null
    }

    @Keep
    constructor(context: Context) {
        this.context = context
    }

    override fun destroy() {
        exitProcess(0)
    }

    override fun getUid(): Int = Process.myUid()

    override fun getSdkInt(): Int = Build.VERSION.SDK_INT

    override fun probeCapabilities(samplePackage: String): String {
        val sdk = Build.VERSION.SDK_INT
        val uid = Process.myUid()
        val pkg = if (isValidPackageName(samplePackage)) samplePackage else "android"

        // Verify read access to AppOps POST_NOTIFICATION
        val appOpsResult = executeCommand(buildAppOpsGetCommand(pkg, currentUserId()))
        val appOpsSupported = appOpsResult.exitCode == 0 &&
            !appOpsResult.output.contains("SecurityException", ignoreCase = true) &&
            !appOpsResult.output.contains("Permission Denial", ignoreCase = true)

        // Verify pm grant/revoke availability on Android 13+ (API 33+)
        val runtimePermSupported = if (sdk >= Build.VERSION_CODES.TIRAMISU) {
            val pmCheck = executeCommand(listOf("pm", "list", "permissions", "-g"))
            pmCheck.exitCode == 0
        } else {
            false
        }

        val privilegeLabel = when (uid) {
            0 -> "ROOT (UID 0)"
            2000 -> "ADB SHELL (UID 2000)"
            else -> "UID $uid"
        }

        val summary = buildString {
            append("Android API $sdk • $privilegeLabel • ")
            append(if (appOpsSupported) "AppOps POST_NOTIFICATION verified" else "AppOps unavailable")
            if (sdk >= Build.VERSION_CODES.TIRAMISU) {
                append(if (runtimePermSupported) " • API 33+ Runtime Perm available" else " • Runtime Perm unavailable")
            }
        }

        return "$appOpsSupported|$runtimePermSupported|$summary"
    }

    override fun getAppOpsMode(packageName: String, userId: Int): String {
        if (!isValidPackageName(packageName)) return "unknown"
        val safeUserId = userId.coerceAtLeast(0)
        val result = executeCommand(buildAppOpsGetCommand(packageName, safeUserId))
        if (result.exitCode != 0) return "unknown"
        return parseAppOpsOutput(result.output)
    }

    override fun setAppOpsMode(packageName: String, userId: Int, mode: String): Boolean {
        if (!isValidPackageName(packageName)) return false
        val normalizedMode = mode.trim().lowercase()
        if (normalizedMode !in ALLOWED_APPOPS_MODES) return false
        val safeUserId = userId.coerceAtLeast(0)

        val setCmd = buildAppOpsSetCommand(packageName, safeUserId, normalizedMode)
        val result = executeCommand(setCmd)
        if (result.exitCode != 0) return false

        // Genuine read-back verification: never report success if OS ignored or rejected the change
        val readBack = getAppOpsMode(packageName, safeUserId)
        return when (normalizedMode) {
            "ignore" -> readBack == "ignore"
            "deny" -> readBack == "deny"
            "allow" -> readBack == "allow" || readBack == "default"
            "default" -> readBack == "default" || readBack == "allow"
            else -> false
        }
    }

    override fun getRuntimeNotificationPermissionState(packageName: String): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return -1
        if (!isValidPackageName(packageName)) return -1

        val ctx = context
        if (ctx != null) {
            return try {
                val pm = ctx.packageManager
                val pkgInfo = pm.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS)
                val requested = pkgInfo.requestedPermissions ?: emptyArray()
                if (POST_NOTIFICATIONS_PERMISSION !in requested) {
                    -1
                } else {
                    val granted = pm.checkPermission(POST_NOTIFICATIONS_PERMISSION, packageName)
                    if (granted == PackageManager.PERMISSION_GRANTED) 1 else 0
                }
            } catch (_: Exception) {
                -1
            }
        }

        // Fallback via dumpsys if context is unavailable
        val dump = executeCommand(listOf("dumpsys", "package", packageName))
        if (dump.exitCode != 0) return -1
        val line = dump.output.lineSequence()
            .firstOrNull { it.contains("$POST_NOTIFICATIONS_PERMISSION: granted=") }
            ?: return -1
        return when {
            line.contains("granted=true") -> 1
            line.contains("granted=false") -> 0
            else -> -1
        }
    }

    override fun setRuntimeNotificationPermission(
        packageName: String,
        userId: Int,
        grant: Boolean
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        if (!isValidPackageName(packageName)) return false
        val safeUserId = userId.coerceAtLeast(0)
        val subCommand = if (grant) "grant" else "revoke"

        val result = executeCommand(
            listOf(
                "pm",
                subCommand,
                "--user",
                safeUserId.toString(),
                packageName,
                POST_NOTIFICATIONS_PERMISSION
            )
        )
        if (result.exitCode != 0) return false

        val verify = getRuntimeNotificationPermissionState(packageName)
        return if (grant) verify == 1 else verify == 0
    }

    private fun buildAppOpsGetCommand(packageName: String, userId: Int): List<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            listOf("cmd", "appops", "get", "--user", userId.toString(), packageName, "POST_NOTIFICATION")
        } else {
            listOf("appops", "get", "--user", userId.toString(), packageName, "POST_NOTIFICATION")
        }
    }

    private fun buildAppOpsSetCommand(packageName: String, userId: Int, mode: String): List<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            listOf("cmd", "appops", "set", "--user", userId.toString(), packageName, "POST_NOTIFICATION", mode)
        } else {
            listOf("appops", "set", "--user", userId.toString(), packageName, "POST_NOTIFICATION", mode)
        }
    }

    private fun currentUserId(): Int = Process.myUserHandle().hashCode().coerceAtLeast(0)

    private data class CommandResult(val exitCode: Int, val output: String)

    private fun executeCommand(args: List<String>): CommandResult {
        return try {
            val process = ProcessBuilder(args)
                .redirectErrorStream(true)
                .start()
            val output = BufferedReader(InputStreamReader(process.inputStream)).use { it.readText() }
            val code = process.waitFor()
            CommandResult(code, output)
        } catch (e: Exception) {
            CommandResult(-1, e.message ?: "Command execution failed")
        }
    }

    companion object {
        private const val POST_NOTIFICATIONS_PERMISSION = "android.permission.POST_NOTIFICATIONS"
        private val PACKAGE_NAME_REGEX = Regex("^[a-zA-Z0-9._]{2,200}$")
        private val ALLOWED_APPOPS_MODES = setOf("allow", "ignore", "deny", "default")

        internal fun isValidPackageName(packageName: String): Boolean =
            PACKAGE_NAME_REGEX.matches(packageName) && !packageName.contains("..")

        internal fun parseAppOpsOutput(output: String): String {
            val lower = output.lowercase()
            // Inspect specific op line first if present (e.g. "POST_NOTIFICATION: ignore; ...")
            val opLine = lower.lineSequence().firstOrNull {
                it.contains("post_notification") || it.contains("uid mode:")
            } ?: lower

            return when {
                opLine.contains(": ignore") || opLine.contains("mode=ignore") -> "ignore"
                opLine.contains(": deny") || opLine.contains("mode=deny") -> "deny"
                opLine.contains(": allow") || opLine.contains("mode=allow") -> "allow"
                opLine.contains(": default") || opLine.contains("mode=default") -> "default"
                lower.contains("no operations") -> "default"
                else -> "unknown"
            }
        }
    }
}
