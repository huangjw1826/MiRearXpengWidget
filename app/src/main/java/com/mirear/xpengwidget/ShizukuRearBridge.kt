package com.mirear.xpengwidget

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.app.ActivityOptions
import android.content.Intent
import android.os.Build
import android.util.Log
import rikka.shizuku.Shizuku

data class DisplayInfoItem(
    val displayId: Int,
    val name: String,
    val width: Int,
    val height: Int
)

/**
 * 封装 Shizuku 权限检查、UserService 绑定与背屏任务迁移逻辑。
 */
object ShizukuRearBridge {

    private const val TAG = "ShizukuRearBridge"
    const val SHIZUKU_REQ_CODE = 1001

    @Volatile
    private var shellService: IRearShellService? = null

    @Volatile
    private var isBinding = false

    private val mainHandler = Handler(Looper.getMainLooper())
    private val pendingCallbacks = mutableListOf<(IRearShellService?) -> Unit>()

    private val serviceArgs: Shizuku.UserServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(BuildConfig.APPLICATION_ID, RearShellService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("rear_shell")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val bound = if (service != null && service.pingBinder()) {
                IRearShellService.Stub.asInterface(service)
            } else {
                null
            }
            mainHandler.removeCallbacks(bindTimeout)
            shellService = bound
            isBinding = false
            synchronized(pendingCallbacks) {
                pendingCallbacks.forEach { it(bound) }
                pendingCallbacks.clear()
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            shellService = null
            failBinding()
        }
    }

    fun isShizukuAvailable(): Boolean {
        return try {
            Shizuku.pingBinder()
        } catch (t: Throwable) {
            Log.w(TAG, "pingBinder failed", t)
            false
        }
    }

    fun hasShizukuPermission(): Boolean {
        if (!isShizukuAvailable()) return false
        return try {
            if (Shizuku.isPreV11()) {
                false
            } else {
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            }
        } catch (t: Throwable) {
            Log.w(TAG, "checkSelfPermission failed", t)
            false
        }
    }

    fun requestShizukuPermission(): String {
        if (!isShizukuAvailable()) {
            return "未检测到 Shizuku 服务，请先在 Shizuku 中通过无线调试启动"
        }
        return try {
            when {
                Shizuku.isPreV11() -> "当前 Shizuku 版本过低，请升级至 v13.6.0+"
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> "Shizuku 已授权，无需重复操作"
                Shizuku.shouldShowRequestPermissionRationale() -> {
                    "之前拒绝过 Shizuku 授权，请打开 Shizuku -> 已授权应用 手动开启"
                }
                else -> {
                    Shizuku.requestPermission(SHIZUKU_REQ_CODE)
                    "已发送 Shizuku 授权请求（若无弹窗，请开启 Shizuku 的通知与后台弹出界面权限）"
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "requestPermission failed", t)
            "请求 Shizuku 权限异常: ${t.message}"
        }
    }

    fun withShellService(callback: (IRearShellService?) -> Unit) {
        if (!hasShizukuPermission()) {
            callback(null)
            return
        }
        val current = shellService
        if (current != null && current.asBinder().pingBinder()) {
            callback(current)
            return
        }
        synchronized(pendingCallbacks) {
            pendingCallbacks.add(callback)
            if (!isBinding) {
                isBinding = true
                mainHandler.postDelayed(bindTimeout, 4500)
                try {
                    Shizuku.bindUserService(serviceArgs, connection)
                } catch (t: Throwable) {
                    Log.e(TAG, "bindUserService failed", t)
                    isBinding = false
                    pendingCallbacks.forEach { it(null) }
                    pendingCallbacks.clear()
                }
            }
        }
    }

    fun listDisplays(context: Context): List<DisplayInfoItem> {
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        return dm.displays.map { display ->
            val mode = display.mode
            DisplayInfoItem(
                displayId = display.displayId,
                name = display.name ?: "Display ${display.displayId}",
                width = mode?.physicalWidth ?: 0,
                height = mode?.physicalHeight ?: 0
            )
        }
    }

    private val bindTimeout = Runnable { if (isBinding) failBinding() }

    private fun failBinding() {
        mainHandler.removeCallbacks(bindTimeout)
        isBinding = false
        val callbacks = synchronized(pendingCallbacks) {
            pendingCallbacks.toList().also { pendingCallbacks.clear() }
        }
        callbacks.forEach { it(null) }
    }

    fun candidates(context: Context) = listDisplays(context).filter {
        it.displayId > 0 && maxOf(it.width, it.height) == 904 && minOf(it.width, it.height) == 572
    }

    fun detectRearDisplayId(context: Context): Int {
        val candidates = candidates(context)
        val saved = RearPrefs.getRearDisplayId(context)
        return candidates.singleOrNull { it.displayId == saved }?.displayId
            ?: candidates.singleOrNull()?.displayId ?: -1
    }

    private var pending: ((Boolean, String) -> Unit)? = null
    private var target = -1
    private var viaShell = false
    private val timeout = Runnable { complete(false, "未确认背屏已打开，请重试") }

    private fun complete(ok: Boolean, message: String) {
        val callback = pending ?: return
        pending = null
        mainHandler.removeCallbacks(timeout)
        WidgetHostHolder.isPushingToRear = false
        if (!ok) {
            target = -1
            WidgetHostHolder.onRearCloseRequested?.invoke()
        }
        WidgetHostHolder.onRearStateChanged?.invoke()
        callback(ok, message)
    }

    fun isRequestedDisplay(id: Int) = id > 0 && id == target

    fun onDisplayed(context: Context, id: Int) {
        if (pending == null || !isRequestedDisplay(id)) return
        context.getSharedPreferences("rear_route", 0).edit()
            .putString("system", Build.FINGERPRINT).putBoolean("shell", viaShell).apply()
        complete(true, "背屏已打开")
    }

    fun directAllowed(context: Context, id: Int): Boolean? = runCatching {
        context.getSystemService(android.app.ActivityManager::class.java)?.isActivityStartAllowedOnDisplay(
            context, id, Intent(context, RearWidgetActivity::class.java)
        )
    }.getOrNull()

    fun toggle(context: Context, result: (Boolean, String) -> Unit) {
        if (pending != null) return result(false, "正在开启背屏")
        if (WidgetHostHolder.isRearActive) {
            WidgetHostHolder.onRearCloseRequested?.invoke()
            return result(false, "正在关闭背屏")
        }
        if (WidgetHostHolder.getBoundProviderInfo(context) == null)
            return result(false, "请在主屏绑定小鹏车控 V2")
        target = detectRearDisplayId(context)
        if (target < 1) return result(false, "未确认 904 × 572 背屏，请检查显示设备")
        val app = context.applicationContext
        val mode = RearPrefs.launchMode(app)
        val last = app.getSharedPreferences("rear_route", 0)
        pending = result
        WidgetHostHolder.isPushingToRear = true
        WidgetHostHolder.problem = null
        WidgetHostHolder.onRearStateChanged?.invoke()
        mainHandler.postDelayed(timeout, 12000)
        viaShell = mode == 2 || (mode == 0 && last.getString("system", "") == Build.FINGERPRINT &&
            last.getBoolean("shell", false) && hasShizukuPermission())
        if (!viaShell && directAllowed(context, target) == false) {
            if (mode == 1) return complete(false, "系统未允许直接启动背屏")
            viaShell = true
        }
        if (!viaShell) {
            try {
                val options = ActivityOptions.makeBasic().setLaunchDisplayId(target)
                context.startActivity(Intent(context, RearWidgetActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), options.toBundle())
                return // Wait for the actual display, never start twice on an ambiguous timeout.
            } catch (e: RuntimeException) {
                if (mode != 0 || (e !is SecurityException && e !is IllegalArgumentException))
                    return complete(false, "系统未允许直接启动背屏")
            }
        }
        moveWithShizuku(result)
    }

    // HyperOS can accept the launch but place the task on the main screen.
    // Move that task only after the Activity confirms where it actually landed.
    fun onWrongDisplay(context: Context, actualId: Int) {
        val result = pending ?: return
        if (viaShell || actualId < 0 || actualId == target) return
        if (actualId != 0 || RearPrefs.launchMode(context) != 0 ||
            detectRearDisplayId(context) != target) {
            complete(false, "系统未将页面打开到指定背屏")
            return
        }
        moveWithShizuku(result)
    }

    private fun moveWithShizuku(result: (Boolean, String) -> Unit) {
        viaShell = true
        val id = target
        withShellService { service ->
            if (pending !== result) return@withShellService
            if (service == null) return@withShellService complete(false, "请启动并授权 Shizuku")
            kotlin.concurrent.thread {
                val response = runCatching { service.launchAndMoveToDisplay(id) }.getOrNull()
                mainHandler.post {
                    if (pending === result && response?.startsWith("OK:") != true)
                        complete(false, "背屏启动失败，请检查 Shizuku")
                }
            }
        }
    }
}
