package com.mirear.xpengwidget

import androidx.annotation.Keep
import java.io.BufferedReader
import java.io.InputStreamReader
import kotlin.system.exitProcess

/**
 * 运行在 Shizuku UserService (shell UID 2000) 进程中的跨屏启动服务。
 * 针对小米 17 Pro HyperOS 4：
 * - 若目标任务已在目标背屏最顶层，直接唤醒背屏，避免反复迁回主屏导致停留在主屏左上角
 * - 若需跨屏迁移，每次迁移后校验 dumpsys activity activities 确认任务已落入目标屏幕，最多重试 3 次
 */
@Keep
class RearShellService : IRearShellService.Stub() {

    override fun destroy() {
        exitProcess(0)
    }

    override fun launchAndMoveToDisplay(
        componentFlatName: String,
        displayId: Int,
        allowPackageFallback: Boolean
    ): String {
        val safeRegex = Regex("^[a-zA-Z0-9._/$]+$")
        if (!safeRegex.matches(componentFlatName) || displayId < 0) {
            return "ERR:invalid_args"
        }

        val pkgName = componentFlatName.substringBefore("/")
        val classPart = componentFlatName.substringAfter("/", "")
        val shortClass = classPart.substringAfterLast(".")

        return try {
            var taskId = findTaskId(pkgName, shortClass, allowPackageFallback)

            if (taskId != null && isTaskTopResumedOnDisplay(taskId, displayId)) {
                runCmd("input", "-d", displayId.toString(), "keyevent", "KEYCODE_WAKEUP")
                return "OK:already_top,task=$taskId,display=$displayId"
            }

            if (taskId == null) {
                runCmd("am", "start", "-f", "0x10000000", "-n", componentFlatName)
                for (i in 0 until 30) {
                    Thread.sleep(100)
                    taskId = findTaskId(pkgName, shortClass, allowPackageFallback)
                    if (taskId != null) break
                }
                if (taskId == null) {
                    return "ERR:task_not_found"
                }
            } else if (displayId != 0 && isTaskOnDisplay(taskId, displayId)) {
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

    private fun extractDisplaySection(targetDisplayId: Int): String {
        val dump = runCmd("dumpsys", "activity", "activities")
        val marker = "Display #$targetDisplayId "
        val start = dump.indexOf(marker)
        if (start < 0) return ""
        val nextDisplay = dump.indexOf("\nDisplay #", start + marker.length)
        return if (nextDisplay > start) dump.substring(start, nextDisplay) else dump.substring(start)
    }

    private fun isTaskOnDisplay(taskId: Int, targetDisplayId: Int): Boolean {
        val section = extractDisplaySection(targetDisplayId)
        if (section.isBlank()) return false
        return section.contains("#$taskId ") || section.contains("t$taskId}")
    }

    private fun isTaskTopResumedOnDisplay(taskId: Int, targetDisplayId: Int): Boolean {
        val section = extractDisplaySection(targetDisplayId)
        if (section.isBlank()) return false
        val firstTaskMatch = Regex("""\*\s+Task\{[^#]*#(\d+)\s""").find(section)
        val firstTaskId = firstTaskMatch?.groupValues?.get(1)?.toIntOrNull()
        val hasTopResumed = section.lines().any {
            it.contains("topResumedActivity=ActivityRecord{") && it.contains("t$taskId}")
        }
        return firstTaskId == taskId && hasTopResumed
    }

    private fun findTaskId(
        pkgName: String,
        shortClass: String,
        allowPackageFallback: Boolean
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
        if (allowPackageFallback) {
            for (line in lines) {
                if (line.contains(pkgName)) {
                    val m = taskRegex.find(line)
                    if (m != null) return m.groupValues[1].toIntOrNull()
                }
            }
        }
        return null
    }

    private fun runCmd(vararg args: String): String {
        val process = ProcessBuilder(*args).redirectErrorStream(true).start()
        val output = BufferedReader(InputStreamReader(process.inputStream)).use { it.readText() }
        process.waitFor()
        return output.trim()
    }

    override fun execShell(command: String): String {
        return try {
            val process = ProcessBuilder("sh", "-c", command)
                .redirectErrorStream(true)
                .start()
            val output = BufferedReader(InputStreamReader(process.inputStream)).use { it.readText() }
            val code = process.waitFor()
            "exit=$code\n$output"
        } catch (e: Exception) {
            "error=${e.message}"
        }
    }
}
