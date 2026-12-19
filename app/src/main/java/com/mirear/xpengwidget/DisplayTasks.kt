package com.mirear.xpengwidget

/** Parse only the selected display, never the global ResumedActivity summary. */
internal class DisplayTasks private constructor(private val rows: List<String>) {
    fun resumed(taskId: Int) = rows.any {
        (it.startsWith("Resumed: ActivityRecord{") ||
            it.startsWith("topResumedActivity=ActivityRecord{")) && it.contains(" t$taskId}")
    }

    fun contains(taskId: Int) = resumed(taskId) || rows.any {
        (it.startsWith("* Task{") && it.contains("#$taskId ")) ||
            (it.startsWith("* Hist") && it.contains(" t$taskId}"))
    }

    // Only refocus our existing task when the stock home screen covers it.
    // A camera, notification, or another app on the rear screen must keep focus.
    fun canRestore(taskId: Int): Boolean {
        if (taskId <= 0 || resumed(taskId)) return false
        val own = rows.any {
            it.startsWith("* Hist") && it.contains(" t$taskId}") &&
                (it.contains(" com.mirear.xpengwidget/.RearWidgetActivity ") ||
                    it.contains(" com.mirear.xpengwidget/com.mirear.xpengwidget.RearWidgetActivity "))
        }
        val foreground = rows.filter {
            it.startsWith("Resumed: ActivityRecord{") ||
                it.startsWith("topResumedActivity=ActivityRecord{")
        }
        return own && foreground.isNotEmpty() && foreground.all {
            it.contains(" com.xiaomi.subscreencenter/.SubScreenLauncher ") ||
                it.contains(" com.xiaomi.subscreencenter/com.xiaomi.subscreencenter.SubScreenLauncher ")
        }
    }

    companion object {
        fun parse(dump: String, id: Int): DisplayTasks {
            val rows = dump.lineSequence().map { it.trim() }
                .dropWhile { !it.startsWith("Display #$id ") }.drop(1)
                .takeWhile { !it.startsWith("Display #") }.toList()
            return DisplayTasks(rows)
        }
    }
}
