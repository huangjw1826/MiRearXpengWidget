package com.mirear.xpengwidget

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.TextView

private const val TAG = "MiRearCheck"

class ProbeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val label = TextView(this).apply { text = "正在检查背屏显示能力…"; gravity = 17 }
        setContentView(label)
        label.post {
            val id = ShizukuRearBridge.detectRearDisplayId(this)
            val target = Intent(this, ProbeTarget::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val count = android.appwidget.AppWidgetManager.getInstance(this)
                .installedProviders.count(WidgetHostHolder::isXpengWidget)
            Log.i(TAG, "display=$id widgets=$count")
            if (id > 0) runCatching {
                val allowed = getSystemService(ActivityManager::class.java)
                    .isActivityStartAllowedOnDisplay(this, id, target)
                Log.i(TAG, "allowed=$allowed")
                if (allowed) startActivity(target, ActivityOptions.makeBasic().setLaunchDisplayId(id).toBundle())
            }.onFailure { Log.w(TAG, "launch=${it.javaClass.simpleName}") }
            label.postDelayed({ finishAndRemoveTask() }, 3500)
        }
    }
}

class ProbeTarget : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val label = TextView(this).apply { text = "背屏显示测试"; gravity = 17 }
        setContentView(label)
        label.postDelayed({
            Log.i(TAG, "actual=${display?.displayId} focus=${hasWindowFocus()}")
            finishAndRemoveTask()
        }, 1200)
    }
}
