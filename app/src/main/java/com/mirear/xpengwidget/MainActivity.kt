package com.mirear.xpengwidget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.mirear.xpengwidget.databinding.ActivityMainBinding
import rikka.shizuku.Shizuku
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var pendingWidgetId: Int = -1
    private var pendingProviderInfo: AppWidgetProviderInfo? = null

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        runOnUiThread { refreshStatusUI() }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        runOnUiThread { refreshStatusUI() }
    }

    private val shizukuPermListener = Shizuku.OnRequestPermissionResultListener { _, grantResult ->
        runOnUiThread {
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "Shizuku 授权成功", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Shizuku 授权被拒绝", Toast.LENGTH_SHORT).show()
            }
            refreshStatusUI()
        }
    }

    private val bindWidgetLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val widgetId = pendingWidgetId
            val info = pendingProviderInfo
            if (result.resultCode == Activity.RESULT_OK && widgetId > 0 && info != null) {
                finishWidgetBinding(widgetId, info)
            } else {
                WidgetHostHolder.deleteWidgetId(widgetId)
                pendingWidgetId = -1
                pendingProviderInfo = null
                Toast.makeText(this, "已取消绑定小组件", Toast.LENGTH_SHORT).show()
            }
        }

    private val configureWidgetLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val widgetId = pendingWidgetId
            val info = pendingProviderInfo
            if (result.resultCode == Activity.RESULT_OK && widgetId > 0 && info != null) {
                saveBoundWidget(widgetId, info)
            } else {
                WidgetHostHolder.deleteWidgetId(widgetId)
                Toast.makeText(this, "小组件配置未完成", Toast.LENGTH_SHORT).show()
            }
            pendingWidgetId = -1
            pendingProviderInfo = null
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(shizukuPermListener)

        WidgetHostHolder.onRearStateChanged = {
            runOnUiThread { syncDataHostAndPreview() }
        }
        WidgetHostHolder.onCarStateUpdated = { state ->
            runOnUiThread { renderMainPreview(state) }
        }

        setupControls()
        refreshStatusUI()
        syncDataHostAndPreview()
    }

    override fun onResume() {
        super.onResume()
        refreshStatusUI()
        syncDataHostAndPreview()
    }

    override fun onDestroy() {
        WidgetHostHolder.onRearStateChanged = null
        WidgetHostHolder.onCarStateUpdated = null
        Shizuku.removeBinderReceivedListener(binderReceivedListener)
        Shizuku.removeBinderDeadListener(binderDeadListener)
        Shizuku.removeRequestPermissionResultListener(shizukuPermListener)
        super.onDestroy()
    }

    private fun setupControls() {
        binding.tvShizukuPill.setOnClickListener {
            val msg = ShizukuRearBridge.requestShizukuPermission()
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            refreshStatusUI()
        }

        binding.llDisplayRow.setOnClickListener {
            showDisplayPickerDialog()
        }

        binding.btnPickWidget.setOnClickListener {
            showWidgetPickerDialog()
        }

        binding.btnClearWidget.setOnClickListener {
            val oldId = RearPrefs.getWidgetId(this)
            if (oldId > 0) {
                WidgetHostHolder.deleteWidgetId(oldId)
            }
            RearPrefs.setWidgetId(this, -1, "")
            WidgetHostHolder.latestCarState = null
            refreshStatusUI()
            syncDataHostAndPreview()
            Toast.makeText(this, "已解绑小组件", Toast.LENGTH_SHORT).show()
        }

        binding.switchClockPill.isChecked = RearPrefs.isShowClockPill(this)
        binding.switchClockPill.setOnCheckedChangeListener { _, isChecked ->
            RearPrefs.setShowClockPill(this, isChecked)
            renderMainPreview(WidgetHostHolder.latestCarState)
            WidgetHostHolder.onRearLayoutChanged?.invoke()
        }

        binding.switchKeepScreenOn.isChecked = RearPrefs.isKeepScreenOn(this)
        binding.switchKeepScreenOn.setOnCheckedChangeListener { _, isChecked ->
            RearPrefs.setKeepScreenOn(this, isChecked)
        }

        binding.switchRealCarImage.isChecked = RearPrefs.isUseRealCarImage(this)
        binding.switchRealCarImage.setOnCheckedChangeListener { _, isChecked ->
            RearPrefs.setUseRealCarImage(this, isChecked)
            renderMainPreview(WidgetHostHolder.latestCarState)
            WidgetHostHolder.onRearLayoutChanged?.invoke()
        }

        binding.previewStudio.llMetaRefresh.setOnClickListener {
            WidgetHostHolder.latestCarState?.refreshView?.performClick()
        }

        binding.btnPushWidgetToRear.setOnClickListener {
            ShizukuRearBridge.launchRearWidgetActivity(this) { _, msg ->
                runOnUiThread {
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun refreshStatusUI() {
        val hasPerm = ShizukuRearBridge.hasShizukuPermission()
        val available = ShizukuRearBridge.isShizukuAvailable()
        when {
            hasPerm -> {
                binding.tvShizukuPill.text = "Shizuku 已就绪"
                binding.tvShizukuPill.setTextColor(0xFF32D74B.toInt())
                binding.tvShizukuPill.setBackgroundResource(R.drawable.bg_status_pill_ok)
            }
            available -> {
                binding.tvShizukuPill.text = "点击授权 Shizuku"
                binding.tvShizukuPill.setTextColor(0xFFFF9F0A.toInt())
                binding.tvShizukuPill.setBackgroundResource(R.drawable.bg_status_pill_warn)
            }
            else -> {
                binding.tvShizukuPill.text = "Shizuku 未运行"
                binding.tvShizukuPill.setTextColor(0xFFFF9F0A.toInt())
                binding.tvShizukuPill.setBackgroundResource(R.drawable.bg_status_pill_warn)
            }
        }

        val displayId = ShizukuRearBridge.detectRearDisplayId(this)
        val displays = ShizukuRearBridge.listDisplays(this)
        val matched = displays.firstOrNull { it.displayId == displayId }
        binding.tvDisplayStatus.text = if (matched != null) {
            "目标背屏：Display ${matched.displayId} · ${matched.width}×${matched.height}"
        } else {
            "目标背屏：Display $displayId（共检测到 ${displays.size} 块屏幕）"
        }

        val boundInfo = WidgetHostHolder.getBoundProviderInfo(this)
        val label = RearPrefs.getWidgetLabel(this)
        binding.tvBoundWidget.text = if (boundInfo != null) {
            label.ifBlank { boundInfo.provider.shortClassName }
        } else {
            "未绑定小鹏小组件"
        }
    }

    private fun showDisplayPickerDialog() {
        val displays = ShizukuRearBridge.listDisplays(this)
        val items = displays.map {
            "Display ${it.displayId} - ${it.name} (${it.width}×${it.height})"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("选择小米 17 Pro 背屏 Display ID")
            .setItems(items) { _, which ->
                val picked = displays[which]
                RearPrefs.setRearDisplayId(this, picked.displayId)
                refreshStatusUI()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showWidgetPickerDialog() {
        val providers = WidgetHostHolder.getInstalledProvidersSorted()
        if (providers.isEmpty()) {
            Toast.makeText(this, "未找到可用的桌面小组件", Toast.LENGTH_SHORT).show()
            return
        }

        val pm = packageManager
        val labels = providers.map { info ->
            if (WidgetHostHolder.isXpengWidget(info)) {
                "★ [小鹏] ${WidgetHostHolder.describeProvider(pm, info)}"
            } else {
                val appName = try {
                    val appInfo = pm.getApplicationInfo(info.provider.packageName, 0)
                    pm.getApplicationLabel(appInfo).toString()
                } catch (_: Exception) {
                    info.provider.packageName
                }
                val widgetTitle = info.loadLabel(pm)
                "$appName - $widgetTitle"
            }
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("选择小鹏车控数据源（V2 已置顶）")
            .setItems(labels) { _, which ->
                startBindWidget(providers[which])
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun startBindWidget(info: AppWidgetProviderInfo) {
        val newWidgetId = WidgetHostHolder.allocateWidgetId()
        pendingWidgetId = newWidgetId
        pendingProviderInfo = info

        val allowed = WidgetHostHolder.appWidgetManager.bindAppWidgetIdIfAllowed(
            newWidgetId,
            info.profile,
            info.provider,
            null
        )

        if (allowed) {
            finishWidgetBinding(newWidgetId, info)
        } else {
            val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, newWidgetId)
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
            }
            bindWidgetLauncher.launch(intent)
        }
    }

    private fun finishWidgetBinding(widgetId: Int, info: AppWidgetProviderInfo) {
        if (info.configure != null) {
            val configIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE).apply {
                component = info.configure
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            }
            try {
                configureWidgetLauncher.launch(configIntent)
            } catch (_: Exception) {
                saveBoundWidget(widgetId, info)
            }
        } else {
            saveBoundWidget(widgetId, info)
            pendingWidgetId = -1
            pendingProviderInfo = null
        }
    }

    private fun saveBoundWidget(widgetId: Int, info: AppWidgetProviderInfo) {
        val oldId = RearPrefs.getWidgetId(this)
        if (oldId > 0 && oldId != widgetId) {
            WidgetHostHolder.deleteWidgetId(oldId)
        }
        val label = if (WidgetHostHolder.isXpengWidget(info)) {
            WidgetHostHolder.describeProvider(packageManager, info)
        } else {
            info.loadLabel(packageManager)
        }
        RearPrefs.setWidgetId(this, widgetId, label)
        WidgetHostHolder.latestCarState = null
        refreshStatusUI()
        syncDataHostAndPreview()
        WidgetHostHolder.onRearReloadRequested?.invoke()
        Toast.makeText(this, "已绑定：$label", Toast.LENGTH_SHORT).show()
    }

    private fun syncDataHostAndPreview() {
        for (i in 0 until binding.hiddenDataHostContainer.childCount) {
            (binding.hiddenDataHostContainer.getChildAt(i) as? ObservingAppWidgetHostView)
                ?.onRemoteViewsUpdated = null
        }
        binding.hiddenDataHostContainer.removeAllViews()

        val isBound = WidgetHostHolder.getBoundProviderInfo(this) != null
        if (!WidgetHostHolder.isRearOwningWidget() && isBound) {
            val hostView = WidgetHostHolder.createBoundHostView(this, forRear = false)
            if (hostView != null) {
                if (hostView is ObservingAppWidgetHostView) {
                    hostView.onRemoteViewsUpdated = { updated ->
                        val state = XpengWidgetDataExtractor.extract(updated)
                        WidgetHostHolder.updateCarState(state)
                    }
                }
                hostView.layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                binding.hiddenDataHostContainer.addView(hostView)
                binding.hiddenDataHostContainer.post {
                    val state = XpengWidgetDataExtractor.extract(hostView)
                    WidgetHostHolder.updateCarState(state)
                }
            }
        }

        renderMainPreview(WidgetHostHolder.latestCarState)
    }

    private fun renderMainPreview(state: XpengCarState?) {
        val isBound = WidgetHostHolder.getBoundProviderInfo(this) != null
        RearStudioRenderer.bind(
            binding = binding.previewStudio,
            state = state,
            useRealCarImage = RearPrefs.isUseRealCarImage(this),
            showClockPill = RearPrefs.isShowClockPill(this),
            isBound = isBound
        )
        binding.previewFrame.post { updatePreviewDimensions() }
    }

    private fun updatePreviewDimensions() {
        val totalW = binding.previewFrame.width
        if (totalW <= 0) return

        // 按小米 17 Pro 物理背屏挖孔比例 (296 / 904 ≈ 32.7%) 固定对齐双摄模组与前景安全区
        val cutoutW = (totalW * 0.327f).roundToInt()
        val lp = binding.previewCameraOverlay.layoutParams
        if (lp.width != cutoutW) {
            lp.width = cutoutW
            binding.previewCameraOverlay.layoutParams = lp
        }
        RearStudioRenderer.applyCutoutPadding(binding.previewStudio, cutoutW)
    }
}
