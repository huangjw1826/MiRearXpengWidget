package com.mirear.xpengwidget

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.RemoteException
import android.util.Log
import android.view.Display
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
            shellService = bound
            isBinding = false
            synchronized(pendingCallbacks) {
                pendingCallbacks.forEach { it(bound) }
                pendingCallbacks.clear()
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            shellService = null
            isBinding = false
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

    fun detectRearDisplayId(context: Context): Int {
        val saved = RearPrefs.getRearDisplayId(context)
        val displays = listDisplays(context)
        if (saved > 0 && displays.any { it.displayId == saved }) {
            return saved
        }
        val nonDefault = displays.filter { it.displayId != Display.DEFAULT_DISPLAY }
        val exactMatch = nonDefault.firstOrNull {
            val maxDim = maxOf(it.width, it.height)
            val minDim = minOf(it.width, it.height)
            maxDim in 800..1100 && minDim in 450..700
        }
        return exactMatch?.displayId ?: nonDefault.firstOrNull()?.displayId ?: 1
    }

    private fun launchWithRetry(
        componentFlatName: String,
        displayId: Int,
        allowPackageFallback: Boolean,
        retried: Boolean = false,
        onResult: (Boolean, String) -> Unit
    ) {
        withShellService { service ->
            if (service == null) {
                onResult(false, "Shizuku 未运行或未授权")
                return@withShellService
            }
            Thread {
                try {
                    if (!service.asBinder().pingBinder()) {
                        throw RemoteException("Binder dead")
                    }
                    val res = service.launchAndMoveToDisplay(componentFlatName, displayId, allowPackageFallback)
                    if (res.startsWith("OK:")) {
                        onResult(true, res)
                    } else {
                        onResult(false, res)
                    }
                } catch (e: RemoteException) {
                    shellService = null
                    isBinding = false
                    if (!retried) {
                        launchWithRetry(componentFlatName, displayId, allowPackageFallback, true, onResult)
                    } else {
                        onResult(false, "Shizuku 连接中断，请重试: ${e.message}")
                    }
                } catch (e: Exception) {
                    onResult(false, "Shizuku 调用异常: ${e.message}")
                }
            }.start()
        }
    }

    /**
     * 将本应用的 RearWidgetActivity 推送到小米 17 Pro 背屏显示。
     */
    fun launchRearWidgetActivity(
        context: Context,
        displayId: Int = detectRearDisplayId(context),
        onResult: (Boolean, String) -> Unit
    ) {
        WidgetHostHolder.isPushingToRear = true
        mainHandler.post { WidgetHostHolder.onRearStateChanged?.invoke() }

        val component = "${context.packageName}/${RearWidgetActivity::class.java.name}"
        launchWithRetry(component, displayId, false) { ok, detail ->
            if (ok) {
                mainHandler.postDelayed({
                    WidgetHostHolder.onRearReloadRequested?.invoke()
                }, 250)
                onResult(true, "已推送小鹏车控至背屏 (Display $displayId)")
            } else {
                if (!WidgetHostHolder.isRearActive) {
                    WidgetHostHolder.isPushingToRear = false
                    mainHandler.post { WidgetHostHolder.onRearStateChanged?.invoke() }
                }
                onResult(false, "背屏推送失败: $detail")
            }
        }
    }
}
