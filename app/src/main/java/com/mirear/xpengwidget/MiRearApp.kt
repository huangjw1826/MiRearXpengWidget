package com.mirear.xpengwidget

import android.app.Application

class MiRearApp : Application() {
    override fun onCreate() {
        super.onCreate()
        WidgetHostHolder.init(this)
        WidgetHostHolder.cleanupOrphanIds(RearPrefs.getWidgetId(this))
    }
}
