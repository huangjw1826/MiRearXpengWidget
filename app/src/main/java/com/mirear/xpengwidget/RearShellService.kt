package com.mirear.xpengwidget

import androidx.annotation.Keep
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.util.Log
import kotlin.system.exitProcess

/**
 * 运行在 Shizuku UserService (shell UID 2000) 进程中的跨屏启动服务。
 * 针对小米 17 Pro HyperOS 4：
 * - 若目标任务已在目标背屏最顶层，直接唤醒背屏，避免反复迁回主屏导致停留在主屏左上角
 * - 若需跨屏迁移，每次迁移后校验 dumpsys activity activities 确认任务已落入目标屏幕，最多重试 3 次
 */
@Keep
class RearShellService @JvmOverloads constructor(context: Context? = null) : IRearShellService.Stub() {
    private val screens = context?.getSystemService(DisplayManager::class.java)
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    @Volatile private var observer: WakeObserver? = null

    // The hosting activity may no longer receive display events after being cached.
    // Watch only the exact running task. Never start an activity or wake a sleeping display here.
    private inner class WakeObserver(val id: Int, val task: Int) : DisplayManager.DisplayListener {
        var sleeping = false
        val restore = Runnable {
            if (observer !== this || screens?.getDisplay(id)?.state != Display.STATE_ON) return@Runnable
            kotlin.concurrent.thread {
                runCatching {
                    val state = displayState(id)
                    if (!state.contains(task)) {
                        if (observer === this) stopWatching(task)
                    } else if (state.canRestore(task) && observer === this &&
                        screens?.getDisplay(id)?.state == Display.STATE_ON) {
                        runCmd("am", "task", "focus", task.toString())
                        Log.i("RearWake", "Restored existing task on display $id")
                    }
                }.onFailure { Log.w("RearWake", "Could not confirm task", it) }
            }
        }
        override fun onDisplayChanged(displayId: Int) {
            if (id != displayId || observer !== this) return
            when (screens?.getDisplay(id)?.state) {
                Display.STATE_OFF, Display.STATE_DOZE, Display.STATE_DOZE_SUSPEND -> {
                    sleeping = true
                    handler.removeCallbacks(restore)
                }
                Display.STATE_ON -> if (sleeping) {
                    sleeping = false
                    handler.postDelayed(restore, 450)
                }
            }
        }
        override fun onDisplayRemoved(displayId: Int) {
            if (id == displayId && observer === this) stopWatching(task)
        }
        override fun onDisplayAdded(displayId: Int) = Unit
    }

    @Synchronized
    override fun stopWatching(taskId: Int) {
        val previous = observer ?: return
        if (taskId != previous.task) return
        observer = null
        handler.removeCallbacks(previous.restore)
        screens?.unregisterDisplayListener(previous)
    }

    @Synchronized
    override fun watchRear(displayId: Int, taskId: Int): Boolean {
        if (screens == null || displayId <= 0 || taskId <= 0) return false
        return runCatching {
            observer?.let { stopWatching(it.task) }
            val next = WakeObserver(displayId, taskId)
            checkNotNull(screens).registerDisplayListener(next, handler)
            observer = next
            handler.post { next.onDisplayChanged(displayId) }
            Log.i("RearWake", "Watching display $displayId")
            true
        }.getOrElse { Log.w("RearWake", "Display listener unavailable", it); false }
    }


    override fun listCardCandidates(): Array<String> {
        val root = java.io.File("/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app")
        return CardInventory.scan(root).toTypedArray()
    }

    override fun restoreRearTask(displayId: Int, taskId: Int): Boolean {
        if (displayId <= 0 || taskId <= 0) return false
        return runCatching {
            if (!displayState(displayId).canRestore(taskId)) return false
            runCmd("am", "task", "focus", taskId.toString()).contains("Setting focus")
        }.getOrDefault(false)
    }

    override fun destroy() {
        exitProcess(0)
    }

    override fun launchAndMoveToDisplay(displayId: Int): String {
        if (displayId <= 0) return "ERR:invalid_display"
        val componentFlatName = BuildConfig.APPLICATION_ID + "/" + RearWidgetActivity::class.java.name
        val pkgName = componentFlatName.substringBefore("/")
        val classPart = componentFlatName.substringAfter("/", "")
        val shortClass = classPart.substringAfterLast(".")

        return try {
            var taskId = findTaskId(pkgName, shortClass)

            val initial = taskId?.let { displayState(displayId) }
            if (taskId != null && initial?.resumed(taskId) == true) {
                runCmd("input", "-d", displayId.toString(), "keyevent", "KEYCODE_WAKEUP")
                return "OK:already_top,task=$taskId,display=$displayId"
            }

            if (taskId == null) {
                runCmd("am", "start", "-f", "0x10000000", "-n", componentFlatName)
                for (i in 0 until 30) {
                    Thread.sleep(100)
                    taskId = findTaskId(pkgName, shortClass)
                    if (taskId != null) break
                }
                if (taskId == null) {
                    return "ERR:task_not_found"
                }
            } else if (initial?.contains(taskId) == true) {
                // 任务在背屏后台（如被 SubScreenLauncher 盖住），先移回主屏再迁回背屏置顶
                runCmd("am", "display", "move-stack", taskId.toString(), "0")
                Thread.sleep(120)
            }

            var moveOut = ""
            for (attempt in 0 until 3) {
                moveOut = runCmd("am", "display", "move-stack", taskId.toString(), displayId.toString())
                Thread.sleep(120)
                if (isTaskOnDisplay(taskId, displayId)) {
                    break
                }
            }

            runCmd("input", "-d", displayId.toString(), "keyevent", "KEYCODE_WAKEUP")

            if (!isTaskOnDisplay(taskId, displayId)) {
                "ERR:move_not_confirmed,$moveOut"
            } else {
                "OK:task=$taskId,display=$displayId"
            }
        } catch (e: Exception) {
            "ERR:${e.message}"
        }
    }

    private fun displayState(id: Int) =
        DisplayTasks.parse(runCmd("dumpsys", "activity", "activities"), id)

    private fun isTaskOnDisplay(taskId: Int, targetDisplayId: Int) =
        displayState(targetDisplayId).contains(taskId)

    private fun findTaskId(
        pkgName: String,
        shortClass: String
    ): Int? {
        val stackOut = runCmd("am", "stack", "list")
        val lines = stackOut.lines()
        val taskRegex = Regex("""taskId=(\d+)""")

        if (shortClass.isNotBlank()) {
            for (line in lines) {
                if (line.contains("$pkgName/") && line.contains(shortClass)) {
                    val m = taskRegex.find(line)
                    if (m != null) return m.groupValues[1].toIntOrNull()
                }
            }
        }
        return null
    }

    private fun runCmd(vararg args: String): String {
        val process = ProcessBuilder(*args).redirectErrorStream(true).start()
        val reader = java.util.concurrent.FutureTask {
            process.inputStream.bufferedReader().use { it.readText().trim() }
        }
        kotlin.concurrent.thread(isDaemon = true) { reader.run() }
        try {
            check(process.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) { "命令超时" }
            return reader.get(1, java.util.concurrent.TimeUnit.SECONDS)
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }
}
