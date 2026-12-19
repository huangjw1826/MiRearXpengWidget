package com.mirear.xpengwidget

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.widget.RemoteViews

/**
 * 可监听 RemoteViews 更新事件的自定义 AppWidgetHostView，用于把小鹏小组件的实时数据
 * 和状态变化同步到参考图同款的解耦极简车控界面。
 */
class ObservingAppWidgetHostView(context: Context) : AppWidgetHostView(context) {
    var onRemoteViewsUpdated: ((ObservingAppWidgetHostView) -> Unit)? = null

    // The invisible host must never receive touches underneath the preview.
    override fun dispatchTouchEvent(event: android.view.MotionEvent) = false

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
    var problem: String? = null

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

    fun cleanupOrphanIds(keepId: Int, pendingId: Int) {
        try {
            for (id in appWidgetHost.appWidgetIds) {
                if (id != keepId && id != pendingId) {
                    deleteWidgetId(id)
                }
            }
        } catch (_: Throwable) {
        }
    }

    fun getBoundProviderInfo(context: Context): AppWidgetProviderInfo? {
        val widgetId = RearPrefs.getWidgetId(context)
        if (widgetId <= 0) return null
        return appWidgetManager.getAppWidgetInfo(widgetId)?.takeIf(::isXpengWidget)
    }

    fun createBoundHostView(context: Context, forRear: Boolean = false): AppWidgetHostView? {
        if (!forRear && isRearOwningWidget()) {
            return null
        }
        startListeningSafe()
        val widgetId = RearPrefs.getWidgetId(context)
        if (widgetId <= 0) return null
        val info = getBoundProviderInfo(context) ?: return null
        val hostCtx = context.createConfigurationContext(context.resources.configuration)
        val view = appWidgetHost.createView(hostCtx, widgetId, info).apply {
            importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        // 幂等触发 startListening，确保系统服务立即把最新 RemoteViews 推送给当前绑定视图
        try {
            appWidgetHost.startListening()
        } catch (_: Throwable) {
        }
        return view
    }

    fun providers() = appWidgetManager.installedProviders.filter(::isXpengWidget)

    internal fun isXpengWidget(info: AppWidgetProviderInfo) =
        info.provider.packageName == "com.xiaopeng.mycarinfo" &&
            info.provider.className == "com.xiaopeng.common.car.widget.provider.WidgetProviderWideV2"
}
