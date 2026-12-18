package com.mirear.xpengwidget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView

data class XpengCarState(
    val odometer: String,
    val socPercent: Int,
    val isLowBattery: Boolean,
    val vehicleName: String,
    val updateTime: String,
    val carBitmap: Bitmap?,
    val isReloading: Boolean,
    val refreshView: View?,
    val actionViews: List<View>
)

/**
 * 从底层原生小鹏桌面小组件 (AppWidgetHostView) 中解耦提取：
 * - 实时续航里程、电量百分比、车牌/车型、更新时间
 * - 原车实拍/渲染图片
 * - 刷新按钮与底部 4 个原生车控按钮引用（保留小鹏真实 PendingIntent）
 */
object XpengWidgetDataExtractor {

    fun extract(root: ViewGroup): XpengCarState {
        var odometer = ""
        var socPercent = -1
        var socTextPercent = -1
        var isLowBattery = false
        var vehicleName = ""
        var updateTime = ""
        var carBitmap: Bitmap? = null
        var isReloading = false
        var refreshView: View? = null
        val actionMap = linkedMapOf<Int, View>()
        var controlButtonsContainer: ViewGroup? = null

        fun traverse(view: View) {
            val entryName = safeEntryName(view)
            when (entryName) {
                "odometer_info" -> {
                    if (view is TextView) {
                        odometer = view.text?.toString()?.trim().orEmpty()
                    }
                }
                "plate_number" -> {
                    if (view is TextView) {
                        vehicleName = view.text?.toString()?.trim().orEmpty()
                    }
                }
                "calender" -> {
                    if (view is TextView) {
                        updateTime = view.text?.toString()?.trim().orEmpty()
                    }
                }
                "charge_seekbar" -> {
                    if (view is ProgressBar && view.max > 0 && view.visibility == View.VISIBLE) {
                        socPercent = ((view.progress * 100f) / view.max).toInt().coerceIn(0, 100)
                    }
                }
                "low_charge_seekbar" -> {
                    if (view is ProgressBar && view.max > 0 && view.visibility == View.VISIBLE) {
                        socPercent = ((view.progress * 100f) / view.max).toInt().coerceIn(0, 100)
                        isLowBattery = true
                    }
                }
                "charge_soc" -> {
                    if (view is TextView) {
                        val digits = Regex("""(\d+)""").find(view.text?.toString().orEmpty())
                        socTextPercent = digits?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, 100) ?: -1
                    }
                }
                "img_widget_car" -> {
                    if (view is ImageView && view.drawable != null) {
                        carBitmap = drawableToBitmap(view.drawable)
                    }
                }
                "img_reload" -> {
                    if (view.visibility == View.VISIBLE) {
                        isReloading = true
                    }
                }
                "widget_refresh" -> {
                    refreshView = view
                }
                "ic_widget_1" -> actionMap[0] = view
                "ic_widget_2" -> actionMap[1] = view
                "ic_widget_3" -> actionMap[2] = view
                "ic_widget_4" -> actionMap[3] = view
                "widget_control_buttons" -> {
                    if (view is ViewGroup) {
                        controlButtonsContainer = view
                    }
                }
            }

            if (view is ViewGroup) {
                for (i in 0 until view.childCount) {
                    traverse(view.getChildAt(i))
                }
            }
        }

        traverse(root)

        if (socPercent < 0) {
            socPercent = if (socTextPercent >= 0) socTextPercent else 80
        }

        val actionViews = if (actionMap.isNotEmpty()) {
            actionMap.entries.sortedBy { it.key }.map { it.value }
        } else {
            val container = controlButtonsContainer
            if (container != null) {
                (0 until container.childCount)
                    .map { container.getChildAt(it) }
                    .filter { it.isClickable }
            } else {
                emptyList()
            }
        }

        return XpengCarState(
            odometer = odometer,
            socPercent = socPercent,
            isLowBattery = isLowBattery,
            vehicleName = vehicleName,
            updateTime = updateTime,
            carBitmap = carBitmap,
            isReloading = isReloading,
            refreshView = refreshView,
            actionViews = actionViews
        )
    }

    private fun safeEntryName(view: View): String? {
        val id = view.id
        if (id == View.NO_ID) return null
        return try {
            view.resources.getResourceEntryName(id)
        } catch (_: Exception) {
            null
        }
    }

    private fun drawableToBitmap(drawable: Drawable): Bitmap? {
        val raw = if (drawable is BitmapDrawable) {
            val bmp = drawable.bitmap
            if (bmp != null && !bmp.isRecycled) bmp else null
        } else {
            val w = drawable.intrinsicWidth.takeIf { it > 0 } ?: return null
            val h = drawable.intrinsicHeight.takeIf { it > 0 } ?: return null
            try {
                val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                drawable.setBounds(0, 0, canvas.width, canvas.height)
                drawable.draw(canvas)
                bitmap
            } catch (_: Throwable) {
                null
            }
        } ?: return null

        return featherEdges(raw)
    }

    /**
     * 对小鹏原生车模图做四边羽化透明渐变遮罩，消除原图矩形背景边缘，使其自然融入背屏暗夜棚拍背景。
     * 注意 Android 8+ RemoteViews 解码的 Bitmap 可能为 HARDWARE 配置，需先转为 ARGB_8888 软件位图再做混合。
     */
    private fun featherEdges(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        if (w <= 4 || h <= 4) return src
        return try {
            val softSrc = if (src.config == Bitmap.Config.HARDWARE) {
                src.copy(Bitmap.Config.ARGB_8888, false) ?: return src
            } else {
                src
            }
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawBitmap(softSrc, 0f, 0f, null)

            val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            }

            // 上下羽化（顶部 24%，底部 26%）
            maskPaint.shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                intArrayOf(0x00000000, 0xFF000000.toInt(), 0xFF000000.toInt(), 0x00000000),
                floatArrayOf(0f, 0.24f, 0.74f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), maskPaint)

            // 左右羽化（左侧 24%，右侧 18%）
            maskPaint.shader = LinearGradient(
                0f, 0f, w.toFloat(), 0f,
                intArrayOf(0x00000000, 0xFF000000.toInt(), 0xFF000000.toInt(), 0x00000000),
                floatArrayOf(0f, 0.24f, 0.82f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), maskPaint)
            out
        } catch (_: Throwable) {
            src
        }
    }
}
