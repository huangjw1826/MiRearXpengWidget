package com.mirear.xpengwidget

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.pm.PackageManager
import android.widget.RemoteViews

/**
 * 可监听 RemoteViews 更新事件的自定义 AppWidgetHostView，用于把小鹏小组件的实时数据
 * 和状态变化同步到参考图同款的解耦极简车控界面。
 */
class ObservingAppWidgetHostView(context: Context) : AppWidgetHostView(context) {
    var onRemoteViewsUpdated: ((ObservingAppWidgetHostView) -> Unit)? = null

    override fun updateAppWidget(remoteViews: RemoteViews?) {
        super.updateAppWidget(remoteViews)
        post { onRemoteViewsUpdated?.invoke(this) }
    }
}

class ObservingAppWidgetHost(context: Context, hostId: Int) : AppWidgetHost(context, hostId) {
    override fun onCreateView(
        context: Context,
        appWidgetId: Int,
        appWidget: AppWidgetProviderInfo?
    ): AppWidgetHostView {
        return ObservingAppWidgetHostView(context)
    }
}

/**
 * 全局共享的 AppWidgetHost 管理器。
 * 无需 Root，使用 Android 原生 AppWidgetHost API 承载小鹏汽车桌面小组件并保留全部真实车控 PendingIntent。
 */
object WidgetHostHolder {
    const val HOST_ID = 0x17A0

    private lateinit var appContext: Context
    lateinit var appWidgetManager: AppWidgetManager
        private set
    lateinit var appWidgetHost: AppWidgetHost
        private set

    private var listening = false

    @Volatile
    var isRearActive: Boolean = false

    @Volatile
    var isPushingToRear: Boolean = false

    @Volatile
    var latestCarState: XpengCarState? = null

    var onRearStateChanged: (() -> Unit)? = null
    var onRearReloadRequested: (() -> Unit)? = null
    var onRearLayoutChanged: (() -> Unit)? = null
    var onRearCloseRequested: (() -> Unit)? = null
    var onCarStateUpdated: ((XpengCarState) -> Unit)? = null

    fun isRearOwningWidget(): Boolean = isRearActive || isPushingToRear

    fun updateCarState(state: XpengCarState) {
        latestCarState = state
        onCarStateUpdated?.invoke(state)
    }

    fun init(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        appWidgetManager = AppWidgetManager.getInstance(appContext)
        appWidgetHost = ObservingAppWidgetHost(appContext, HOST_ID)
        startListeningSafe()
    }

    fun startListeningSafe() {
        if (!listening) {
            try {
                appWidgetHost.startListening()
                listening = true
            } catch (_: Throwable) {
            }
        }
    }

    fun allocateWidgetId(): Int = appWidgetHost.allocateAppWidgetId()

    fun deleteWidgetId(widgetId: Int) {
        if (widgetId > 0) {
            try {
                appWidgetHost.deleteAppWidgetId(widgetId)
            } catch (_: Throwable) {
            }
        }
    }

    fun cleanupOrphanIds(keepId: Int) {
        try {
            for (id in appWidgetHost.appWidgetIds) {
                if (id != keepId) {
                    deleteWidgetId(id)
                }
            }
        } catch (_: Throwable) {
        }
    }

    fun getBoundProviderInfo(context: Context): AppWidgetProviderInfo? {
        val widgetId = RearPrefs.getWidgetId(context)
        if (widgetId <= 0) return null
        return appWidgetManager.getAppWidgetInfo(widgetId)
    }

    fun createBoundHostView(context: Context, forRear: Boolean = false): AppWidgetHostView? {
        if (!forRear && isRearOwningWidget()) {
            return null
        }
        startListeningSafe()
        val widgetId = RearPrefs.getWidgetId(context)
        if (widgetId <= 0) return null
        val info = appWidgetManager.getAppWidgetInfo(widgetId) ?: return null
        val hostCtx = context.createConfigurationContext(context.resources.configuration)
        val view = appWidgetHost.createView(hostCtx, widgetId, info).apply {
            setAppWidget(widgetId, info)
        }
        // 幂等触发 startListening，确保系统服务立即把最新 RemoteViews 推送给当前绑定视图
        try {
            appWidgetHost.startListening()
        } catch (_: Throwable) {
        }
        return view
    }

    fun describeProvider(pm: PackageManager, info: AppWidgetProviderInfo): String {
        val simpleName = info.provider.className.substringAfterLast('.')
        return when (simpleName) {
            "WidgetProviderWideV2" -> "车控卡片 V2 (4×2，含车模与4个车控键) ★推荐背屏"
            "WidgetProviderLarge" -> "大号全功能车控卡片 (4×4)"
            "WidgetProviderWide" -> "经典宽条车控卡片 (4×2)"
            "WidgetProviderSmall" -> "小号续航卡片 (2×2)"
            else -> "${info.loadLabel(pm)} ($simpleName)"
        }
    }

    private fun xpengPriority(info: AppWidgetProviderInfo): Int {
        return when (info.provider.className.substringAfterLast('.')) {
            "WidgetProviderWideV2" -> 0
            "WidgetProviderLarge" -> 1
            "WidgetProviderWide" -> 2
            "WidgetProviderSmall" -> 3
            else -> 4
        }
    }

    /**
     * 获取所有已安装的桌面小组件，并将小鹏汽车相关小组件排在最前（优先背屏推荐的 V2 4×2 车控卡片）。
     */
    fun getInstalledProvidersSorted(): List<AppWidgetProviderInfo> {
        val all = appWidgetManager.installedProviders
        return all.sortedWith(
            compareByDescending<AppWidgetProviderInfo> { isXpengWidget(it) }
                .thenBy { if (isXpengWidget(it)) xpengPriority(it) else 99 }
                .thenBy { it.provider.packageName }
                .thenBy { it.provider.className }
        )
    }

    fun isXpengWidget(info: AppWidgetProviderInfo): Boolean {
        val pkg = info.provider.packageName.lowercase()
        return pkg.contains("xiaopeng") || pkg.contains("xpeng")
    }
}
