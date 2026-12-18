package dev.splicer.josjis.system

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import moe.shizuku.server.IRemoteProcess
import moe.shizuku.server.IShizukuApplication
import moe.shizuku.server.IShizukuService

data class ShizukuRuntimeState(
    val binderAlive: Boolean = false,
    val serverVersion: Int = -1,
    val serverUid: Int = -1,
    val serverSeContext: String = "",
    val permissionGranted: Boolean = false
) {
    val isReady: Boolean get() = binderAlive && permissionGranted
}

data class ShizukuManagerInfo(
    val installed: Boolean = false,
    val packageName: String = "",
    val versionName: String = "",
    val isHiddenNext: Boolean = false
)

/**
 * Direct zero-dependency Shizuku & Shizuku-Next (v11-v14) Binder IPC client.
 * Handles `attachApplication`, `requestPermission`, `checkSelfPermission`, `REQUEST_BINDER`
 * broadcast discovery (including hidden/renamed Shizuku-Next managers), and `newProcess`.
 */
object ShizukuShellClient {

    private const val API_VERSION = 13
    private const val REQ_CODE = 27182
    private const val ATTACH_PKG = "shizuku:attach-package-name"
    private const val ATTACH_VER = "shizuku:attach-api-version"
    private const val REPLY_VER = "shizuku:attach-reply-version"
    private const val REPLY_UID = "shizuku:attach-reply-uid"
    private const val REPLY_SECONTEXT = "shizuku:attach-reply-secontext"
    private const val REPLY_PERM = "shizuku:attach-reply-permission-granted"
    private const val REQ_PERM_ALLOWED = "shizuku:request-permission-reply-allowed"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(ShizukuRuntimeState())
    val state: StateFlow<ShizukuRuntimeState> = _state.asStateFlow()

    @Volatile
    private var raw: IBinder? = null

    @Volatile
    private var service: IShizukuService? = null

    @Volatile
    private var permCallback: ((Boolean, String) -> Unit)? = null

    private val appCallback = object : IShizukuApplication.Stub() {
        override fun bindApplication(data: Bundle?) {
            if (data == null) return
            val ver = data.getInt(REPLY_VER, -1)
            val uid = data.getInt(REPLY_UID, -1)
            val se = data.getString(REPLY_SECONTEXT).orEmpty()
            val granted = data.getBoolean(REPLY_PERM, false)
            _state.update { cur ->
                cur.copy(
                    binderAlive = rawBinderAlive(),
                    serverVersion = if (ver >= 0) ver else cur.serverVersion,
                    serverUid = if (uid >= 0) uid else cur.serverUid,
                    serverSeContext = se.ifBlank { cur.serverSeContext },
                    permissionGranted = granted
                )
            }
        }

        override fun dispatchRequestPermissionResult(requestCode: Int, data: Bundle?) {
            if (requestCode != REQ_CODE) return
            val allowed = data?.getBoolean(REQ_PERM_ALLOWED, false) ?: refreshSelfPermission()
            if (allowed) probeServerIdentity(grantedHint = true)
            else _state.update { it.copy(permissionGranted = false) }
            val cb = permCallback
            permCallback = null
            if (cb != null) {
                val msg = if (allowed) {
                    val uid = _state.value.serverUid
                    if (uid == 0) "Shizuku Root (UID 0) granted" else "Shizuku (UID $uid) granted"
                } else {
                    "Shizuku permission denied"
                }
                mainHandler.post { cb(allowed, msg) }
            }
        }

        override fun showPermissionConfirmation(
            requestUid: Int,
            requestPid: Int,
            requestPackageName: String?,
            requestCode: Int
        ) = Unit
    }

    fun rawBinder(): IBinder? = raw

    fun rawBinderAlive(): Boolean = runCatching { raw?.pingBinder() == true }.getOrDefault(false)

    fun isPreV11(): Boolean {
        val v = _state.value.serverVersion
        return v in 1..10
    }

    @Synchronized
    fun onBinderReceived(binder: IBinder, packageName: String) {
        if (raw === binder && rawBinderAlive()) return
        val srv = IShizukuService.Stub.asInterface(binder) ?: return
        raw = binder
        service = srv
        runCatching {
            binder.linkToDeath({
                if (raw === binder) {
                    raw = null
                    service = null
                    _state.value = ShizukuRuntimeState()
                }
            }, 0)
        }
        val pkg = packageName.ifBlank { "dev.splicer.josjis" }
        _state.update { it.copy(binderAlive = runCatching { binder.pingBinder() }.getOrDefault(true)) }
        runCatching {
            val args = Bundle().apply {
                putString(ATTACH_PKG, pkg)
                putInt(ATTACH_VER, API_VERSION)
            }
            srv.attachApplication(appCallback, args)
        }
        probeServerIdentity()
    }

    fun refreshSelfPermission(): Boolean {
        if (service == null || !rawBinderAlive()) {
            raw = null
            service = null
            _state.value = ShizukuRuntimeState()
            return false
        }
        probeServerIdentity()
        return _state.value.permissionGranted
    }

    private fun probeServerIdentity(grantedHint: Boolean? = null) {
        val srv = service ?: return
        val alive = rawBinderAlive()
        val ver = runCatching { srv.version }.getOrDefault(-1)
        val granted = grantedHint ?: runCatching {
            if (ver in 1..10 || isPreV11()) srv.checkPermission(SplicerShizukuProvider.SHIZUKU_PERMISSION) == 0
            else srv.checkSelfPermission()
        }.getOrDefault(_state.value.permissionGranted)
        val uid = if (granted) runCatching { srv.uid }.getOrDefault(-1) else -1
        val se = if (granted) runCatching { srv.seLinuxContext }.getOrDefault("") else ""
        _state.update { cur ->
            cur.copy(
                binderAlive = alive,
                serverVersion = if (ver >= 0) ver else cur.serverVersion,
                serverUid = if (uid >= 0) uid else cur.serverUid,
                serverSeContext = se.ifBlank { cur.serverSeContext },
                permissionGranted = granted
            )
        }
    }

    fun discoverManager(context: Context): ShizukuManagerInfo {
        val pm = context.packageManager
        val directPkg = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(SplicerShizukuProvider.SHIZUKU_PACKAGE, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(SplicerShizukuProvider.SHIZUKU_PACKAGE, 0)
            }
        }.getOrNull()
        if (directPkg != null) {
            return ShizukuManagerInfo(
                installed = true,
                packageName = directPkg.packageName,
                versionName = directPkg.versionName.orEmpty(),
                isHiddenNext = false
            )
        }
        val intent = Intent(SplicerShizukuProvider.ACTION_REQUEST_BINDER)
        val receivers = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryBroadcastReceivers(intent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryBroadcastReceivers(intent, 0)
            }
        }.getOrDefault(emptyList())
        val match = receivers.firstOrNull { it.activityInfo?.packageName?.isNotBlank() == true }
        if (match != null) {
            val hiddenPkg = match.activityInfo.packageName
            val ver = runCatching {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(hiddenPkg, 0).versionName.orEmpty()
            }.getOrDefault("next-hidden")
            return ShizukuManagerInfo(installed = true, packageName = hiddenPkg, versionName = ver, isHiddenNext = true)
        }
        if (rawBinderAlive()) {
            return ShizukuManagerInfo(installed = true, packageName = SplicerShizukuProvider.SHIZUKU_PACKAGE, versionName = "binder-only")
        }
        return ShizukuManagerInfo()
    }

    fun requestBinderFromManager(context: Context) {
        val mgr = discoverManager(context)
        val replyBinder = object : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                if (code == 1) {
                    val received = runCatching { data.readStrongBinder() }.getOrNull()
                    if (received != null) onBinderReceived(received, context.packageName)
                    return true
                }
                return super.onTransact(code, data, reply, flags)
            }
        }
        val data = Bundle().apply { putBinder("binder", replyBinder) }
        val intent = Intent(SplicerShizukuProvider.ACTION_REQUEST_BINDER)
            .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            .putExtra("data", data)
        if (mgr.packageName.isNotBlank()) intent.`package` = mgr.packageName
        runCatching { context.sendBroadcast(intent) }
    }

    fun requestPermission(context: Context, onResult: (Boolean, String) -> Unit) {
        if (!rawBinderAlive()) requestBinderFromManager(context)
        val srv = service
        if (srv == null || !rawBinderAlive()) {
            val mgr = discoverManager(context)
            if (mgr.installed && mgr.packageName.isNotBlank()) {
                context.packageManager.getLaunchIntentForPackage(mgr.packageName)
                    ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    ?.let { runCatching { context.startActivity(it) } }
            }
            onResult(false, "Shizuku service is not running — start Shizuku / Shizuku-Next first")
            return
        }
        if (refreshSelfPermission()) {
            val uid = _state.value.serverUid
            onResult(true, if (uid == 0) "Shizuku Root (UID 0) granted" else "Shizuku (UID $uid) granted")
            return
        }
        permCallback = onResult
        val sent = runCatching {
            srv.requestPermission(REQ_CODE)
            true
        }.getOrDefault(false)
        if (!sent) {
            permCallback = null
            onResult(false, "Failed to invoke Shizuku requestPermission dialog")
        }
    }

    fun openRemoteProcess(cmd: Array<String>, env: Array<String>? = null, dir: String? = null): IRemoteProcess? {
        val srv = service ?: return null
        if (!_state.value.isReady && !refreshSelfPermission()) return null
        return runCatching { srv.newProcess(cmd, env, dir) }.getOrNull()
    }
}
