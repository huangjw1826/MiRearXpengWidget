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
        binding.root.setOnApplyWindowInsetsListener { view, insets ->
            val safe = insets.getInsets(android.view.WindowInsets.Type.systemBars() or
                android.view.WindowInsets.Type.displayCutout())
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            insets
        }

        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(shizukuPermListener)

        WidgetHostHolder.onRearStateChanged = {
            runOnUiThread { refreshStatusUI(); syncDataHostAndPreview() }
        }
        WidgetHostHolder.onCarStateUpdated = { state ->
            runOnUiThread { renderMainPreview(state) }
        }

        pendingWidgetId = savedInstanceState?.getInt("pendingId", -1) ?: -1
        pendingProviderInfo = savedInstanceState?.let {
            androidx.core.os.BundleCompat.getParcelable(it, "pendingInfo", AppWidgetProviderInfo::class.java)
        }
        WidgetHostHolder.cleanupOrphanIds(RearPrefs.getWidgetId(this), pendingWidgetId)
        setupControls()
        onBackPressedDispatcher.addCallback(this, settingsBack)
        showOptions(savedInstanceState?.getBoolean("options") == true)
        refreshStatusUI()
        syncDataHostAndPreview()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("options", settingsBack.isEnabled)
        outState.putInt("pendingId", pendingWidgetId)
        outState.putParcelable("pendingInfo", pendingProviderInfo)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        refreshStatusUI()
        syncDataHostAndPreview()
    }

    override fun onDestroy() {
        (binding.hiddenDataHostContainer.getChildAt(0) as? ObservingAppWidgetHostView)
            ?.onRemoteViewsUpdated = null
        WidgetHostHolder.onRearStateChanged = null
        WidgetHostHolder.onCarStateUpdated = null
        Shizuku.removeBinderReceivedListener(binderReceivedListener)
        Shizuku.removeBinderDeadListener(binderDeadListener)
        Shizuku.removeRequestPermissionResultListener(shizukuPermListener)
        super.onDestroy()
    }

    private val routes = arrayOf("自动选择", "仅原生", "仅 Shizuku")
    private val presses = arrayOf("车锁和后备箱长按", "全部单击", "全部车控长按")

    private val settingsBack = object : androidx.activity.OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = showOptions(false)
    }

    private fun showOptions(open: Boolean) {
        settingsBack.isEnabled = open
        binding.pageTitle.text = if (open) "背屏设置" else "小鹏背屏"
        binding.settings.text = if (open) "完成" else "设置"
        binding.options.visibility = if (open) android.view.View.VISIBLE else android.view.View.GONE
        listOf(binding.previewSection, binding.status, binding.btnPushWidgetToRear).forEach {
            it.visibility = if (open) android.view.View.GONE else android.view.View.VISIBLE
        }
        binding.root.scrollTo(0, 0)
    }

    private fun setupControls() {
        binding.settings.setOnClickListener { showOptions(!settingsBack.isEnabled) }
        binding.launchMode.setOnClickListener { chooseMode(true) }
        binding.pressMode.setOnClickListener { chooseMode(false) }
        binding.cardInfo.setOnClickListener { showCardCheck() }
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
            WidgetHostHolder.onRearCloseRequested?.invoke()
            WidgetHostHolder.problem = null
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
            WidgetHostHolder.onRearLayoutChanged?.invoke()
        }

        binding.switchRealCarImage.isChecked = RearPrefs.isUseRealCarImage(this)
        binding.switchRealCarImage.setOnCheckedChangeListener { _, isChecked ->
            RearPrefs.setUseRealCarImage(this, isChecked)
            renderMainPreview(WidgetHostHolder.latestCarState)
            WidgetHostHolder.onRearLayoutChanged?.invoke()
        }

        binding.btnPushWidgetToRear.setOnClickListener {
            if (!WidgetHostHolder.isRearActive && WidgetHostHolder.getBoundProviderInfo(this) == null) showWidgetPickerDialog()
            else ShizukuRearBridge.toggle(this) { _, msg ->
                if (!isDestroyed) {
                    refreshStatusUI()
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun chooseMode(launch: Boolean) {
        val route = RearPrefs.launchMode(this)
        val press = RearPrefs.pressMode(this)
        AlertDialog.Builder(this).setTitle(if (launch) "背屏启动方式" else "车控防误触")
            .setSingleChoiceItems(if (launch) routes else presses, if (launch) route else press) { dialog, index ->
                RearPrefs.setModes(this, if (launch) index else route, if (launch) press else index)
                WidgetHostHolder.onRearLayoutChanged?.invoke()
                refreshStatusUI()
                dialog.dismiss()
            }.setNegativeButton("取消", null).show()
    }

    private fun showCardCheck() {
        val target = ShizukuRearBridge.detectRearDisplayId(this)
        val screen = if (target > 0) "已识别背屏 $target" else "尚未确认背屏"
        val provider = if (WidgetHostHolder.providers().isEmpty()) "未检测到小鹏 V2" else "检测到小鹏 V2"
        val direct = if (target < 1) null else ShizukuRearBridge.directAllowed(this, target)
        val status = when (direct) {
            true -> "系统允许尝试直接启动"
            false -> "系统限制直接启动"
            null -> "尚未确认启动权限"
        }
        val dialog = AlertDialog.Builder(this).setTitle("背屏环境")
            .setMessage("$screen · $provider\n$status\n系统卡片接入尚未验证。当前使用独立页面，不会替换任何系统卡片。")
            .setPositiveButton("知道了", null)
        dialog.setNegativeButton("只读检查卡片") { _, _ -> inspectCards() }
        if (BuildConfig.DEBUG) dialog.setNeutralButton("模拟选卡") { _, _ -> CardRehearsal(this).show() }
        dialog.show()
    }

    private fun inspectCards() {
        ShizukuRearBridge.withShellService { service ->
            kotlin.concurrent.thread {
                val cards = runCatching { service?.listCardCandidates() }.getOrNull()
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    val message = when {
                        service == null -> "检查本地卡片需要已授权的 Shizuku。独立页面仍可使用原生启动。"
                        cards == null -> "无法完成检查，请确认 Shizuku 连接。"
                        cards.isEmpty() -> "未发现可读取的本地智能卡片。系统快捷功能不能直接用作卡片。"
                        else -> "以下是候选卡片编号，尚未验证是否可以还原。\n" + cards.joinToString("\n")
                    }
                    AlertDialog.Builder(this).setTitle("卡片检查 · 只读")
                        .setMessage(message).setPositiveButton("完成", null).show()
                }
            }
        }
    }

    private fun refreshStatusUI() {
        binding.launchMode.text = "启动方式  ·  " + routes[RearPrefs.launchMode(this)]
        binding.pressMode.text = "防误触  ·  " + presses[RearPrefs.pressMode(this)]
        val hasPerm = ShizukuRearBridge.hasShizukuPermission()
        val available = ShizukuRearBridge.isShizukuAvailable()
        when {
            hasPerm -> {
                binding.tvShizukuPill.text = "Shizuku 已就绪"
                binding.tvShizukuPill.setTextColor(getColor(R.color.action_blue))
                binding.tvShizukuPill.setBackgroundResource(R.drawable.bg_status_pill_ok)
            }
            available -> {
                binding.tvShizukuPill.text = "点击授权 Shizuku"
                binding.tvShizukuPill.setTextColor(getColor(R.color.service_warning))
                binding.tvShizukuPill.setBackgroundResource(R.drawable.bg_status_pill_warn)
            }
            else -> {
                binding.tvShizukuPill.text = "Shizuku 未运行"
                binding.tvShizukuPill.setTextColor(getColor(R.color.service_warning))
                binding.tvShizukuPill.setBackgroundResource(R.drawable.bg_status_pill_warn)
            }
        }

        val displayId = ShizukuRearBridge.detectRearDisplayId(this)
        val displays = ShizukuRearBridge.listDisplays(this)
        val matched = displays.firstOrNull { it.displayId == displayId }
        binding.tvDisplayStatus.text = if (matched != null) {
            "目标背屏：Display ${matched.displayId} · ${matched.width}×${matched.height}"
        } else {
            "未确认目标背屏"
        }

        val boundInfo = WidgetHostHolder.getBoundProviderInfo(this)
        val active = WidgetHostHolder.isRearActive
        val busy = WidgetHostHolder.isPushingToRear
        binding.status.text = when {
            busy -> "正在连接背屏…"
            active -> "背屏已开启"
            boundInfo == null -> "连接小鹏官方车控卡片后即可使用"
            WidgetHostHolder.problem != null -> WidgetHostHolder.problem
            matched == null -> "暂未识别到背屏"
            else -> "背屏已就绪"
        }
        binding.btnPickWidget.text = if (boundInfo == null) "绑定" else "重绑"
        binding.btnPickWidget.isEnabled = !busy && !active
        binding.btnClearWidget.isEnabled = !busy && boundInfo != null
        binding.btnPushWidgetToRear.isEnabled = !busy
        binding.btnPushWidgetToRear.text = when {
            busy -> "正在开启"
            active -> "关闭背屏"
            boundInfo == null -> "绑定小鹏车控"
            else -> "开启背屏"
        }
        val label = RearPrefs.getWidgetLabel(this)
        binding.tvBoundWidget.text = if (boundInfo != null) {
            label.ifBlank { boundInfo.provider.shortClassName }
        } else {
            "未绑定小鹏小组件"
        }
    }

    private fun showDisplayPickerDialog() {
        val displays = ShizukuRearBridge.candidates(this)
        if (displays.isEmpty()) {
            Toast.makeText(this, "未找到匹配的小米背屏", Toast.LENGTH_SHORT).show()
            return
        }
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
        val providers = WidgetHostHolder.providers()
        when (providers.size) {
            0 -> Toast.makeText(this, "请安装或更新小鹏汽车，未找到车控卡片 V2", Toast.LENGTH_LONG).show()
            1 -> startBindWidget(providers.single())
            else -> AlertDialog.Builder(this).setTitle("选择小鹏车控所在空间")
                .setItems(providers.map { it.profile.toString() }.toTypedArray()) { _, which ->
                    startBindWidget(providers[which])
                }.show()
        }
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
                WidgetHostHolder.deleteWidgetId(widgetId)
                pendingWidgetId = -1
                pendingProviderInfo = null
                Toast.makeText(this, "无法打开小鹏组件配置", Toast.LENGTH_LONG).show()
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
        val label = info.loadLabel(packageManager) ?: "小鹏车控 V2"
        WidgetHostHolder.problem = null
        RearPrefs.setWidgetId(this, widgetId, label)
        WidgetHostHolder.latestCarState = null
        refreshStatusUI()
        syncDataHostAndPreview()
        WidgetHostHolder.onRearReloadRequested?.invoke()
        Toast.makeText(this, "已绑定：$label", Toast.LENGTH_SHORT).show()
    }

    private fun syncDataHostAndPreview() {
        val previous = binding.hiddenDataHostContainer.getChildAt(0) as? ObservingAppWidgetHostView
        if (previous != null && !WidgetHostHolder.isRearOwningWidget() &&
            previous.appWidgetId == RearPrefs.getWidgetId(this) && WidgetHostHolder.getBoundProviderInfo(this) != null) return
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
                        val state = XpengWidgetDataExtractor.extract(updated).state
                        WidgetHostHolder.updateCarState(state)
                    }
                }
                hostView.layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                binding.hiddenDataHostContainer.addView(hostView)
                binding.hiddenDataHostContainer.post {
                    if (hostView.parent !== binding.hiddenDataHostContainer) return@post
                    val state = XpengWidgetDataExtractor.extract(hostView).state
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
