package com.mirear.xpengwidget

import android.animation.ObjectAnimator
import android.appwidget.AppWidgetHostView
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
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
import kotlin.math.abs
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
    private lateinit var gestureDetector: GestureDetector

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
        WidgetHostHolder.isPushingToRear = false
        WidgetHostHolder.onRearReloadRequested = {
            runOnUiThread {
                applyLayoutPreferences()
                attachBoundWidget()
            }
        }
        WidgetHostHolder.onRearLayoutChanged = {
            runOnUiThread { applyLayoutPreferences() }
        }
        WidgetHostHolder.onRearCloseRequested = {
            runOnUiThread { finish() }
        }
        WidgetHostHolder.onRearStateChanged?.invoke()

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
        hideSystemBars()
        applyLayoutPreferences()
        attachBoundWidget()
    }

    override fun onDestroy() {
        clearPendingFeedback(flashSuccess = false)
        (currentHostView as? ObservingAppWidgetHostView)?.onRemoteViewsUpdated = null
        WidgetHostHolder.isRearActive = false
        WidgetHostHolder.isPushingToRear = false
        WidgetHostHolder.onRearReloadRequested = null
        WidgetHostHolder.onRearLayoutChanged = null
        WidgetHostHolder.onRearCloseRequested = null
        WidgetHostHolder.onRearStateChanged?.invoke()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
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
        setTurnScreenOn(true)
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

        gestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float
            ): Boolean {
                if (e1 == null) return false
                val dx = e2.x - e1.x
                val dy = e2.y - e1.y
                if (abs(dx) > abs(dy) && abs(dx) > 80) {
                    if (dx < 0) {
                        toggleQuickMenu(true)
                        return true
                    } else if (binding.quickMenuOverlay.isVisible) {
                        toggleQuickMenu(false)
                        return true
                    }
                }
                return false
            }
        })
    }

    private fun setupStudioControls() {
        binding.studioCard.llMetaRefresh.setOnClickListener {
            val refreshTarget = latestCarState?.refreshView
            if (refreshTarget == null) {
                Toast.makeText(this, "请先在主屏绑定小鹏车控卡片 V2", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            startRefreshSpin()
            refreshTarget.performClick()
        }

        val actionButtons = listOf(
            binding.studioCard.btnCarLock,
            binding.studioCard.btnCarAc,
            binding.studioCard.btnCarTrunk,
            binding.studioCard.btnCarFind
        )
        actionButtons.forEachIndexed { index, button ->
            button.setOnClickListener {
                val target = latestCarState?.actionViews?.getOrNull(index)
                if (target == null) {
                    Toast.makeText(this, "请先在主屏绑定小鹏车控卡片 V2", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                triggerButtonPulse(button)
                target.performClick()
            }
        }
    }

    private fun startRefreshSpin() {
        clearPendingFeedback(flashSuccess = false)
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
        clearPendingFeedback(flashSuccess = false)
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
        val runnable = Runnable { clearPendingFeedback(flashSuccess = false) }
        pendingTimeoutRunnable = runnable
        mainHandler.postDelayed(runnable, 4000L)
    }

    private fun clearPendingFeedback(flashSuccess: Boolean) {
        pendingTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingTimeoutRunnable = null

        refreshSpinAnimator?.cancel()
        refreshSpinAnimator = null
        binding.studioCard.ivStudioRefresh.rotation = 0f

        val btn = activePendingButton
        activePendingButton = null
        isClickPending = false

        if (btn != null) {
            if (flashSuccess) {
                btn.imageTintList = ColorStateList.valueOf(0xFF32D74B.toInt())
                mainHandler.postDelayed({
                    btn.imageTintList = null
                }, 600L)
            } else {
                btn.imageTintList = null
            }
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            binding.root.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            showTouchFeedback(ev.rawX, ev.rawY)
        }
        gestureDetector.onTouchEvent(ev)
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
        currentHostView = null
        latestCarState = null

        val hostView = WidgetHostHolder.createBoundHostView(this, forRear = true)
        if (hostView == null) {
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
        val state = XpengWidgetDataExtractor.extract(hostView)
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
            clearPendingFeedback(flashSuccess = true)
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
