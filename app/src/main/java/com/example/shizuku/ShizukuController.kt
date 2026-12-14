package com.example.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import android.os.Process
import com.example.BuildConfig
import com.example.model.AppOpsMode
import com.example.model.ShizukuCapabilities
import com.example.model.ShizukuStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku

/**
 * Abstraction for privileged notification control so state restoration and failure scenarios
 * can be rigorously verified in JVM/Robolectric unit tests without requiring a rooted device.
 */
interface PrivilegedNotificationController {
    val shizukuStatus: StateFlow<ShizukuStatus>

    fun refreshStatus()
    fun requestShizukuPermission()
    fun launchShizukuManager(): Boolean

    suspend fun probeCapabilities(): ShizukuCapabilities?
    suspend fun getAppOpsMode(packageName: String): AppOpsMode
    suspend fun setAppOpsMode(packageName: String, mode: AppOpsMode): Boolean
    suspend fun getRuntimeNotificationPermission(packageName: String): Boolean?
    suspend fun setRuntimeNotificationPermission(packageName: String, grant: Boolean): Boolean
    fun release()
}

class ShizukuControllerImpl(
    private val context: Context
) : PrivilegedNotificationController {

    private val _shizukuStatus = MutableStateFlow<ShizukuStatus>(ShizukuStatus.NotRunning)
    override val shizukuStatus: StateFlow<ShizukuStatus> = _shizukuStatus.asStateFlow()

    private val bindMutex = Mutex()
    @Volatile
    private var boundService: IShizukuNotificationService? = null
    private var pendingBind: CompletableDeferred<IShizukuNotificationService?>? = null
    private var cachedCapabilities: ShizukuCapabilities? = null

    private val userServiceArgs: Shizuku.UserServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(context.packageName, ShizukuNotificationUserService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("shizuku_notif")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val iface = if (service != null && service.pingBinder()) {
                IShizukuNotificationService.Stub.asInterface(service)
            } else {
                null
            }
            boundService = iface
            pendingBind?.complete(iface)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            boundService = null
            pendingBind?.complete(null)
            refreshStatus()
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshStatus()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        boundService = null
        cachedCapabilities = null
        refreshStatus()
    }

    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == SHIZUKU_PERMISSION_REQUEST_CODE) {
                if (grantResult == PackageManager.PERMISSION_GRANTED) {
                    refreshStatus()
                } else {
                    _shizukuStatus.value = ShizukuStatus.PermissionRequired
                }
            }
        }

    init {
        try {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
        } catch (_: Throwable) {
            // Safe guard for unit test environments where Shizuku binder is unavailable
        }
        refreshStatus()
    }

    override fun refreshStatus() {
        if (!isShizukuAppInstalled()) {
            _shizukuStatus.value = ShizukuStatus.NotInstalled
            return
        }

        val binderAlive = try {
            Shizuku.pingBinder()
        } catch (_: Throwable) {
            false
        }

        if (!binderAlive) {
            _shizukuStatus.value = ShizukuStatus.NotRunning
            return
        }

        val version = try {
            Shizuku.getVersion()
        } catch (_: Throwable) {
            -1
        }

        if (version < 11) {
            _shizukuStatus.value = ShizukuStatus.Error(
                "Shizuku v11+ is required (detected v$version). Update Shizuku Manager."
            )
            return
        }

        val granted = try {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }

        _shizukuStatus.value = if (granted) {
            ShizukuStatus.Ready(
                shizukuVersion = version,
                capabilities = cachedCapabilities
            )
        } else {
            ShizukuStatus.PermissionRequired
        }
    }

    override fun requestShizukuPermission() {
        try {
            if (!Shizuku.pingBinder()) {
                _shizukuStatus.value = ShizukuStatus.NotRunning
                return
            }
            if (Shizuku.isPreV11()) {
                _shizukuStatus.value = ShizukuStatus.Error("Shizuku v11+ required.")
                return
            }
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                refreshStatus()
            } else {
                Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST_CODE)
            }
        } catch (e: Throwable) {
            _shizukuStatus.value = ShizukuStatus.Error(
                e.localizedMessage ?: "Failed to request Shizuku permission."
            )
        }
    }

    override fun launchShizukuManager(): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE_NAME)
            ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(launchIntent)
            true
        } catch (_: Exception) {
            false
        }
    }

    override suspend fun probeCapabilities(): ShizukuCapabilities? = withContext(Dispatchers.IO) {
        val service = getOrBindService() ?: return@withContext null
        try {
            val uid = service.uid
            val sdk = service.sdkInt
            val raw = service.probeCapabilities(context.packageName) ?: ""
            val parts = raw.split("|", limit = 3)
            val appOpsOk = parts.getOrNull(0)?.toBooleanStrictOrNull() ?: false
            val runtimePermOk = parts.getOrNull(1)?.toBooleanStrictOrNull() ?: false
            val summary = parts.getOrNull(2) ?: "Verified Shizuku UID $uid on API $sdk"

            val caps = ShizukuCapabilities(
                sdkInt = sdk,
                uid = uid,
                isRoot = uid == 0,
                appOpsSupported = appOpsOk,
                runtimePermissionSupported = runtimePermOk,
                diagnosticSummary = summary
            )
            cachedCapabilities = caps
            refreshStatus()
            caps
        } catch (_: Throwable) {
            boundService = null
            refreshStatus()
            null
        }
    }

    override suspend fun getAppOpsMode(packageName: String): AppOpsMode = withContext(Dispatchers.IO) {
        val service = getOrBindService() ?: return@withContext AppOpsMode.UNKNOWN
        try {
            val raw = service.getAppOpsMode(packageName, currentUserId())
            AppOpsMode.fromCliOutput(raw)
        } catch (_: Throwable) {
            boundService = null
            AppOpsMode.UNKNOWN
        }
    }

    override suspend fun setAppOpsMode(packageName: String, mode: AppOpsMode): Boolean =
        withContext(Dispatchers.IO) {
            if (mode == AppOpsMode.UNKNOWN) return@withContext false
            val service = getOrBindService() ?: return@withContext false
            try {
                service.setAppOpsMode(packageName, currentUserId(), mode.cliValue)
            } catch (_: Throwable) {
                boundService = null
                false
            }
        }

    override suspend fun getRuntimeNotificationPermission(packageName: String): Boolean? =
        withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@withContext null
            val service = getOrBindService() ?: return@withContext null
            try {
                when (service.getRuntimeNotificationPermissionState(packageName)) {
                    1 -> true
                    0 -> false
                    else -> null
                }
            } catch (_: Throwable) {
                boundService = null
                null
            }
        }

    override suspend fun setRuntimeNotificationPermission(
        packageName: String,
        grant: Boolean
    ): Boolean = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@withContext false
        val service = getOrBindService() ?: return@withContext false
        try {
            service.setRuntimeNotificationPermission(packageName, currentUserId(), grant)
        } catch (_: Throwable) {
            boundService = null
            false
        }
    }

    override fun release() {
        try {
            Shizuku.removeBinderReceivedListener(binderReceivedListener)
            Shizuku.removeBinderDeadListener(binderDeadListener)
            Shizuku.removeRequestPermissionResultListener(permissionResultListener)
            if (boundService != null) {
                Shizuku.unbindUserService(userServiceArgs, serviceConnection, true)
            }
        } catch (_: Throwable) {
            // Ignore cleanup errors when binder is already dead
        }
        boundService = null
    }

    private suspend fun getOrBindService(): IShizukuNotificationService? = bindMutex.withLock {
        val current = boundService
        if (current != null && current.asBinder().pingBinder()) {
            return@withLock current
        }

        refreshStatus()
        if (_shizukuStatus.value !is ShizukuStatus.Ready) {
            return@withLock null
        }

        val deferred = CompletableDeferred<IShizukuNotificationService?>()
        pendingBind = deferred
        try {
            Shizuku.bindUserService(userServiceArgs, serviceConnection)
        } catch (_: Throwable) {
            pendingBind = null
            return@withLock null
        }

        val connected = withTimeoutOrNull(SERVICE_BIND_TIMEOUT_MS) {
            deferred.await()
        }
        pendingBind = null
        connected
    }

    private fun isShizukuAppInstalled(): Boolean {
        return try {
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE_NAME, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    private fun currentUserId(): Int {
        // UserHandle.myUserId() equivalent using Process.myUid() / 100000
        return Process.myUid() / 100000
    }

    companion object {
        const val SHIZUKU_PACKAGE_NAME = "moe.shizuku.privileged.api"
        private const val SHIZUKU_PERMISSION_REQUEST_CODE = 4091
        private const val SERVICE_BIND_TIMEOUT_MS = 6_000L
    }
}
