package com.mirear.xpengwidget

import android.animation.ObjectAnimator
import android.appwidget.AppWidgetHostView
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.view.Display
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import com.mirear.xpengwidget.databinding.ActivityRearWidgetBinding
import kotlin.math.roundToInt

/**
 * 小米 17 Pro 妙享背屏专用界面：
 * - 暗夜棚拍背景 100% 铺满整个 904×572 背屏（包含左侧双摄周围区域）
 * - 前景内容自动读取系统 DisplayCutout safeInsetLeft 精确避让双摄挖孔（296px）
 * - 通过共享 RearStudioRenderer 与主屏预览保持 100% 实时同步
 */
class RearWidgetActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRearWidgetBinding
    private var currentHostView: AppWidgetHostView? = null
    private var latestCarState: XpengCarState? = null
    private var frame: WidgetFrame? = null
    private val incompatible = Runnable {
        if (!isFinishing && !isDestroyed) {
            WidgetHostHolder.problem = "无法确认小鹏组件兼容性，背屏已停止"
            WidgetHostHolder.latestCarState = null
            finish()
        }
    }

    private val screens by lazy { getSystemService(DisplayManager::class.java)!! }
    private var watchedId = -1
    private var watcher: IRearShellService? = null
    private var sleeping = false
    private var wakeSequence = 0

    private fun canRestore(id: Int) = !isFinishing && !isDestroyed &&
        !WidgetHostHolder.isPushingToRear && !hasWindowFocus() &&
        ShizukuRearBridge.isRequestedDisplay(id) && display?.displayId == id &&
        screens.getDisplay(id)?.state == Display.STATE_ON && RearPrefs.launchMode(this) != 1

    private val restoreAfterWake = Runnable {
        val id = watchedId
        val task = taskId
        val sequence = wakeSequence
        if (!canRestore(id)) return@Runnable
        ShizukuRearBridge.withShellService { service ->
            if (service != null) mainHandler.post {
                if (sequence == wakeSequence && canRestore(id)) {
                    kotlin.concurrent.thread {
                        runCatching { service.restoreRearTask(id, task) }
                    }
                }
            }
        }
    }

    private val screenListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) = Unit
        override fun onDisplayRemoved(id: Int) {
            if (id == watchedId) finish()
        }
        override fun onDisplayChanged(id: Int) {
            if (id != watchedId || isFinishing || isDestroyed) return
            val state = screens.getDisplay(id)?.state ?: return
            if (state == Display.STATE_OFF || state == Display.STATE_DOZE ||
                state == Display.STATE_DOZE_SUSPEND) {
                sleeping = true
                wakeSequence++
                mainHandler.removeCallbacks(restoreAfterWake)
            } else if (sleeping && state == Display.STATE_ON) {
                sleeping = false
                mainHandler.postDelayed(restoreAfterWake, 450)
            }
        }
    }

    private val verifyPlacement = Runnable {
        if (!isFinishing && !isDestroyed)
            ShizukuRearBridge.onWrongDisplay(this, display?.displayId ?: -1)
    }
    private val displayCheck = Runnable { checkDisplay() }

    private fun checkDisplay() {
        mainHandler.removeCallbacks(displayCheck)
        if (isFinishing || isDestroyed) return
        val id = display?.displayId ?: -1
        if (ShizukuRearBridge.isRequestedDisplay(id)) {
            if (watchedId != id) {
                watchedId = id
                screens.registerDisplayListener(screenListener, mainHandler)
                screenListener.onDisplayChanged(id)
                if (RearPrefs.launchMode(this) != 1 && ShizukuRearBridge.hasShizukuPermission()) {
                    ShizukuRearBridge.withShellService { service ->
                        if (service != null && !isFinishing && !isDestroyed &&
                            runCatching { service.watchRear(id, taskId) }.getOrDefault(false)) {
                            watcher = service
                            screens.unregisterDisplayListener(screenListener)
                            mainHandler.removeCallbacks(restoreAfterWake)
                        }
                    }
                }
            }
            mainHandler.removeCallbacks(verifyPlacement)
            binding.root.visibility = View.VISIBLE
            ShizukuRearBridge.onDisplayed(this, id)
        } else {
            binding.root.visibility = View.INVISIBLE
            if (WidgetHostHolder.isPushingToRear) {
                if (!mainHandler.hasCallbacks(verifyPlacement)) mainHandler.postDelayed(verifyPlacement, 650)
                mainHandler.postDelayed(displayCheck, 120)
            } else finish()
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var refreshSpinAnimator: ObjectAnimator? = null
    private var activePendingButton: ImageButton? = null
    private var isClickPending = false
    private var pendingTimeoutRunnable: Runnable? = null
    private var detectedCutoutLeftPx: Int = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureRearWindow()

        binding = ActivityRearWidgetBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.root.setOnApplyWindowInsetsListener { _, insets ->
            val safeLeft = insets.displayCutout?.safeInsetLeft ?: 0
            if (safeLeft > 0) {
                detectedCutoutLeftPx = safeLeft
            }
            applySafeCutoutPadding()
            insets
        }

        WidgetHostHolder.isRearActive = true
        WidgetHostHolder.onRearReloadRequested = {
            runOnUiThread {
                applyLayoutPreferences()
                attachBoundWidget()
            }
        }
        WidgetHostHolder.onRearLayoutChanged = {
            runOnUiThread { configureRearWindow(); applyLayoutPreferences(); setupStudioControls() }
        }
        WidgetHostHolder.onRearCloseRequested = {
            runOnUiThread { finish() }
        }
        WidgetHostHolder.onRearStateChanged?.invoke()

        binding.root.visibility = View.INVISIBLE
        setupGesturesAndQuickMenu()
        setupStudioControls()
        applyLayoutPreferences()
        attachBoundWidget()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        applyLayoutPreferences()
        attachBoundWidget()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        checkDisplay()
        hideSystemBars()
        applyLayoutPreferences()
        attachBoundWidget()
    }

    override fun onDestroy() {
        runCatching { watcher?.stopWatching(taskId) }
        if (watchedId > 0 && watcher == null) screens.unregisterDisplayListener(screenListener)
        mainHandler.removeCallbacksAndMessages(null)
        clearPendingFeedback()
        (currentHostView as? ObservingAppWidgetHostView)?.onRemoteViewsUpdated = null
        WidgetHostHolder.isRearActive = false
        WidgetHostHolder.onRearReloadRequested = null
        WidgetHostHolder.onRearLayoutChanged = null
        WidgetHostHolder.onRearCloseRequested = null
        WidgetHostHolder.onRearStateChanged?.invoke()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        checkDisplay()
        hideSystemBars()
        WidgetHostHolder.startListeningSafe()
        applyLayoutPreferences()
        if (currentHostView == null) {
            attachBoundWidget()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun configureRearWindow() {
        setShowWhenLocked(true)
        setTurnScreenOn(false)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (RearPrefs.isKeepScreenOn(this)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        window.attributes = window.attributes.apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun hideSystemBars() {
        window.insetsController?.let { controller ->
            controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
            controller.systemBarsBehavior =
                WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun setupGesturesAndQuickMenu() {
        binding.studioCard.clockPill.setOnLongClickListener {
            toggleQuickMenu(true)
            true
        }
        binding.studioCard.clockPill.setOnClickListener {
            toggleQuickMenu(!binding.quickMenuOverlay.isVisible)
        }
        binding.studioCard.pageDot.setOnClickListener {
            toggleQuickMenu(!binding.quickMenuOverlay.isVisible)
        }

        binding.btnReloadWidget.setOnClickListener {
            toggleQuickMenu(false)
            attachBoundWidget()
        }

        binding.btnCloseRear.setOnClickListener {
            finish()
        }

        binding.quickMenuOverlay.setOnClickListener {
            toggleQuickMenu(false)
        }

    }

    private fun setupStudioControls() {
        binding.studioCard.llMetaRefresh.setOnClickListener {
            if (!isClickPending && frame?.refreshView?.performClick() == true) startRefreshSpin()
        }
        val card = binding.studioCard
        val mode = RearPrefs.pressMode(this)
        listOf(card.btnCarLock, card.btnCarAc, card.btnCarTrunk, card.btnCarFind)
            .forEachIndexed { index, button ->
                val hold = ControlPolicy.needsHold(mode, index)
                button.setOnClickListener {
                    if (hold) Toast.makeText(this, "长按以操作", Toast.LENGTH_SHORT).show()
                    else dispatchAction(button, index)
                }
                button.setOnLongClickListener {
                    if (hold) dispatchAction(button, index)
                    hold
                }
                button.isLongClickable = hold
                button.stateDescription = if (hold) "长按操作" else "点按操作"
            }
    }

    private fun dispatchAction(button: ImageButton, index: Int) {
        if (isFinishing || isClickPending || !hasWindowFocus() ||
            !ShizukuRearBridge.isRequestedDisplay(display?.displayId ?: -1)) return
        val host = currentHostView ?: return
        if (host.appWidgetId != RearPrefs.getWidgetId(this)) return
        val current = frame ?: return
        val target = current.actionViews[index] ?: return
        if (!target.isAttachedToWindow || !target.isEnabled || !target.isShown ||
            !target.hasOnClickListeners()) return
        if (target.performClick()) triggerButtonPulse(button)
    }

    private fun startRefreshSpin() {
        clearPendingFeedback()
        isClickPending = true
        refreshSpinAnimator = ObjectAnimator.ofFloat(
            binding.studioCard.ivStudioRefresh,
            View.ROTATION,
            0f,
            360f
        ).apply {
            duration = 700L
            repeatCount = ObjectAnimator.INFINITE
            interpolator = LinearInterpolator()
            start()
        }
        schedulePendingTimeout()
    }

    private fun triggerButtonPulse(button: ImageButton) {
        clearPendingFeedback()
        isClickPending = true
        activePendingButton = button

        button.animate().cancel()
        button.scaleX = 0.82f
        button.scaleY = 0.82f
        button.alpha = 0.65f
        button.animate()
            .scaleX(1.0f)
            .scaleY(1.0f)
            .alpha(1.0f)
            .setDuration(220L)
            .start()
        button.imageTintList = ColorStateList.valueOf(0xFF90CAF9.toInt())
        schedulePendingTimeout()
    }

    private fun schedulePendingTimeout() {
        val runnable = Runnable { clearPendingFeedback() }
        pendingTimeoutRunnable = runnable
        mainHandler.postDelayed(runnable, 4000L)
    }

    private fun clearPendingFeedback() {
        pendingTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingTimeoutRunnable = null

        refreshSpinAnimator?.cancel()
        refreshSpinAnimator = null
        binding.studioCard.ivStudioRefresh.rotation = 0f

        val btn = activePendingButton
        activePendingButton = null
        isClickPending = false

        btn?.imageTintList = null
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            binding.root.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            showTouchFeedback(ev.rawX, ev.rawY)
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun showTouchFeedback(rawX: Float, rawY: Float) {
        val container = binding.root
        val loc = IntArray(2)
        container.getLocationOnScreen(loc)
        val localX = rawX - loc[0]
        val localY = rawY - loc[1]
        if (localX < 0 || localX > container.width || localY < 0 || localY > container.height) {
            return
        }
        val dot = binding.touchFeedbackDot
        val halfW = (dot.layoutParams.width / 2f).coerceAtLeast(17f)
        val halfH = (dot.layoutParams.height / 2f).coerceAtLeast(17f)
        dot.animate().cancel()
        dot.translationX = localX - halfW
        dot.translationY = localY - halfH
        dot.scaleX = 0.6f
        dot.scaleY = 0.6f
        dot.alpha = 0.85f
        dot.isVisible = true
        dot.animate()
            .scaleX(1.4f)
            .scaleY(1.4f)
            .alpha(0f)
            .setDuration(250)
            .withEndAction { dot.isVisible = false }
            .start()
    }

    private fun toggleQuickMenu(show: Boolean) {
        binding.quickMenuOverlay.isVisible = show
    }

    private fun applySafeCutoutPadding() {
        val insetLeft = binding.root.rootWindowInsets?.displayCutout?.safeInsetLeft ?: 0
        if (insetLeft > 0) {
            detectedCutoutLeftPx = insetLeft
        }
        val totalW = binding.root.width
        val safeLeft = when {
            detectedCutoutLeftPx > 0 -> detectedCutoutLeftPx
            totalW > 0 -> (totalW * 0.327f).roundToInt()
            else -> 0
        }
        if (safeLeft > 0) {
            RearStudioRenderer.applyCutoutPadding(binding.studioCard, safeLeft)
            val quickPadStart = (safeLeft + 16).coerceAtLeast(24)
            binding.quickMenuOverlay.setPaddingRelative(quickPadStart, 16, 20, 16)
        }
    }

    private fun applyLayoutPreferences() {
        // 立即同步渲染，确保主屏切换时钟/车模开关时零延迟生效
        RearStudioRenderer.bind(
            binding = binding.studioCard,
            state = latestCarState ?: WidgetHostHolder.latestCarState,
            useRealCarImage = RearPrefs.isUseRealCarImage(this),
            showClockPill = RearPrefs.isShowClockPill(this),
            isBound = currentHostView != null || WidgetHostHolder.getBoundProviderInfo(this) != null
        )

        binding.root.post {
            applySafeCutoutPadding()
            updateHostSize()
        }
    }

    private fun attachBoundWidget() {
        (currentHostView as? ObservingAppWidgetHostView)?.onRemoteViewsUpdated = null
        binding.widgetHostContainer.removeAllViews()
        frame = null
        mainHandler.removeCallbacks(incompatible)
        currentHostView = null
        latestCarState = null

        val hostView = WidgetHostHolder.createBoundHostView(this, forRear = true)
        if (hostView == null) {
            WidgetHostHolder.latestCarState = null
            finish()
            RearStudioRenderer.bind(
                binding = binding.studioCard,
                state = null,
                useRealCarImage = RearPrefs.isUseRealCarImage(this),
                showClockPill = RearPrefs.isShowClockPill(this),
                isBound = false
            )
            return
        }

        if (hostView is ObservingAppWidgetHostView) {
            hostView.onRemoteViewsUpdated = { updatedView ->
                syncStudioFromHostView(updatedView, fromRemoteUpdate = true)
            }
        }

        hostView.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        binding.widgetHostContainer.addView(hostView)
        currentHostView = hostView

        binding.widgetHostContainer.post {
            applySafeCutoutPadding()
            updateHostSize()
            syncStudioFromHostView(hostView, fromRemoteUpdate = false)
        }
    }

    private fun syncStudioFromHostView(hostView: ViewGroup, fromRemoteUpdate: Boolean) {
        if (hostView !== currentHostView || isDestroyed || isFinishing) return
        val update = XpengWidgetDataExtractor.extract(hostView)
        val state = update.state
        val valid = ControlPolicy.complete(update.actionViews.keys)
        frame = update.takeIf { valid && !state.isReloading }
        if (valid) mainHandler.removeCallbacks(incompatible)
        else {
            latestCarState = null
            WidgetHostHolder.latestCarState = null
            if (state.isReloading) mainHandler.removeCallbacks(incompatible)
            else if (!mainHandler.hasCallbacks(incompatible)) mainHandler.postDelayed(incompatible, 8000)
            RearStudioRenderer.bind(binding.studioCard, null, false, RearPrefs.isShowClockPill(this))
            return
        }
        latestCarState = state
        WidgetHostHolder.updateCarState(state)

        RearStudioRenderer.bind(
            binding = binding.studioCard,
            state = state,
            useRealCarImage = RearPrefs.isUseRealCarImage(this),
            showClockPill = RearPrefs.isShowClockPill(this),
            isBound = true
        )

        if (fromRemoteUpdate && isClickPending && !state.isReloading) {
            clearPendingFeedback()
        }
    }

    private fun updateHostSize() {
        val hostView = currentHostView ?: return
        val containerW = binding.widgetHostContainer.width
        val containerH = binding.widgetHostContainer.height
        if (containerW <= 0 || containerH <= 0) return

        val density = resources.displayMetrics.density
        val widthDp = (containerW / density).roundToInt().coerceAtLeast(100)
        val heightDp = (containerH / density).roundToInt().coerceAtLeast(80)

        try {
            @Suppress("DEPRECATION")
            hostView.updateAppWidgetSize(null, widthDp, heightDp, widthDp, heightDp)
        } catch (_: Throwable) {
        }
    }
}
