package com.mirear.xpengwidget

import android.view.View
import com.mirear.xpengwidget.databinding.ViewRearStudioCardBinding
import kotlin.math.roundToInt

/**
 * 主屏预览与小米 17 Pro 背屏共用的暗夜极简车控卡片渲染器，
 * 保证主屏模拟预览与背屏实际显示 100% 实时一致。
 */
object RearStudioRenderer {

    fun applyCutoutPadding(binding: ViewRearStudioCardBinding, leftPx: Int) {
        val safeLeft = leftPx.coerceAtLeast(0)
        val safe = binding.contentSafeArea
        if (safe.paddingStart != safeLeft) {
            safe.setPaddingRelative(safeLeft, 0, 0, 0)
            safe.requestLayout()
        }
    }

    fun bind(
        binding: ViewRearStudioCardBinding,
        state: XpengCarState?,
        useRealCarImage: Boolean,
        showClockPill: Boolean,
        isBound: Boolean = true
    ) {
        binding.clockPill.visibility = if (showClockPill) View.VISIBLE else View.GONE
        binding.clockPill.requestLayout()
        binding.contentSafeArea.requestLayout()

        if (!isBound) {
            binding.tvStudioOdometer.text = "--"
            binding.tvStudioMeta.text = "未绑定小鹏小组件 · 请先在主屏选择"
            binding.viewBatteryFill.setBackgroundResource(R.drawable.bg_battery_fill_green)
            binding.ivStudioCar.setImageResource(R.drawable.ic_xpeng_silhouette)
            updateBatteryWidth(binding, 65)
            return
        }

        if (state == null) {
            binding.tvStudioOdometer.text = "--"
            binding.tvStudioMeta.text = "小鹏汽车 · 点击刷新同步"
            binding.viewBatteryFill.setBackgroundResource(R.drawable.bg_battery_fill_green)
            binding.ivStudioCar.setImageResource(R.drawable.ic_xpeng_silhouette)
            updateBatteryWidth(binding, 75)
            return
        }

        binding.tvStudioOdometer.text = state.odometer.ifBlank { "--" }

        val fillDrawable = if (state.isLowBattery) {
            R.drawable.bg_battery_fill_low
        } else {
            R.drawable.bg_battery_fill_green
        }
        binding.viewBatteryFill.setBackgroundResource(fillDrawable)
        updateBatteryWidth(binding, state.socPercent)

        val metaText = when {
            state.vehicleName.isNotBlank() && state.updateTime.isNotBlank() ->
                "${state.vehicleName} · ${state.updateTime}"
            state.updateTime.isNotBlank() -> state.updateTime
            state.vehicleName.isNotBlank() -> "${state.vehicleName} · 点击刷新"
            else -> "小鹏汽车 · 点击刷新"
        }
        binding.tvStudioMeta.text = metaText

        val bmp = state.carBitmap
        if (useRealCarImage && bmp != null && !bmp.isRecycled) {
            binding.ivStudioCar.setImageBitmap(bmp)
        } else {
            binding.ivStudioCar.setImageResource(R.drawable.ic_xpeng_silhouette)
        }
    }

    private fun updateBatteryWidth(binding: ViewRearStudioCardBinding, socPercent: Int) {
        binding.flBatteryTrack.post {
            val trackW = binding.flBatteryTrack.width
            if (trackW > 0) {
                val pct = socPercent.coerceIn(5, 100)
                val targetW = (trackW * (pct / 100f)).roundToInt().coerceAtLeast(4)
                val lp = binding.viewBatteryFill.layoutParams
                if (lp.width != targetW) {
                    lp.width = targetW
                    binding.viewBatteryFill.layoutParams = lp
                }
            }
        }
    }
}
