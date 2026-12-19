package com.mirear.xpengwidget

import android.content.Context

/**
 * 持久化背屏配置与已绑定的小鹏小组件 ID。
 */
object RearPrefs {
    private const val PREF_NAME = "mi_rear_xpeng_prefs"

    private const val KEY_WIDGET_ID = "bound_widget_id"
    private const val KEY_WIDGET_LABEL = "bound_widget_label"
    private const val KEY_REAR_DISPLAY_ID = "rear_display_id"
    private const val KEY_SHOW_CLOCK_PILL = "show_clock_pill"
    private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
    private const val KEY_USE_REAL_CAR_IMAGE = "use_real_car_image"

    fun launchMode(context: Context) = prefs(context).getInt("launch_mode", 0)
    fun pressMode(context: Context) = prefs(context).getInt("press_mode", 0)
    fun setModes(context: Context, launch: Int, press: Int) {
        prefs(context).edit().putInt("launch_mode", launch).putInt("press_mode", press).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun getWidgetId(context: Context): Int = prefs(context).getInt(KEY_WIDGET_ID, -1)

    fun setWidgetId(context: Context, id: Int, label: String?) {
        prefs(context).edit()
            .putInt(KEY_WIDGET_ID, id)
            .putString(KEY_WIDGET_LABEL, label ?: "")
            .apply()
    }

    fun getWidgetLabel(context: Context): String =
        prefs(context).getString(KEY_WIDGET_LABEL, "") ?: ""

    fun getRearDisplayId(context: Context): Int = prefs(context).getInt(KEY_REAR_DISPLAY_ID, -1)

    fun setRearDisplayId(context: Context, displayId: Int) {
        prefs(context).edit().putInt(KEY_REAR_DISPLAY_ID, displayId).apply()
    }

    fun isShowClockPill(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHOW_CLOCK_PILL, true)

    fun setShowClockPill(context: Context, show: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOW_CLOCK_PILL, show).apply()
    }

    fun isKeepScreenOn(context: Context): Boolean =
        prefs(context).getBoolean(KEY_KEEP_SCREEN_ON, false)

    fun setKeepScreenOn(context: Context, keep: Boolean) {
        prefs(context).edit().putBoolean(KEY_KEEP_SCREEN_ON, keep).apply()
    }

    fun isUseRealCarImage(context: Context): Boolean =
        prefs(context).getBoolean(KEY_USE_REAL_CAR_IMAGE, true)

    fun setUseRealCarImage(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_USE_REAL_CAR_IMAGE, enabled).apply()
    }
}
