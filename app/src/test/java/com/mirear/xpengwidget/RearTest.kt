package com.mirear.xpengwidget

import org.junit.Assert.*
import org.junit.Test

class RearTest {
    private val data = mutableMapOf("a" to "weather", "b" to "clock")
    private var saved: CardBackup? = null
    private var writable = true
    private var canBackup = true
    private val store = object : CardStore {
        override fun ids() = data.keys
        override fun read(id: String) = data[id]
        override fun backup() = saved
        override fun save(value: CardBackup?): Boolean {
            if (!canBackup) return false
            saved = value
            return true
        }
        override fun replace(id: String, expected: String, value: String) =
            writable && data.replace(id, expected, value)
    }
    private val bridge = CardBridge(store)

    @get:org.junit.Rule val folder = org.junit.rules.TemporaryFolder()

    @Test fun onlyExtractedNonemptyCardsAreCandidates() {
        val root = folder.newFolder()
        assertTrue(CardInventory.scan(root).isEmpty())
        for (name in listOf("valid_extracted", "empty_extracted", "ignored")) {
            val dir = java.io.File(root, name).apply { mkdir() }
            java.io.File(dir, "rearscreen").writeText(if (name.startsWith("empty")) "" else "fixture")
        }
        assertEquals(listOf("valid"), CardInventory.scan(root))
        assertEquals("fixture", java.io.File(root, "valid_extracted/rearscreen").readText())
    }

    @Test fun noDefaultOrUnknownTarget() {
        assertFalse(bridge.install(null, "car"))
        assertFalse(bridge.install("x", "car"))
        assertNull(saved)
    }

    @Test fun explicitChoiceSurvivesRestart() {
        assertTrue(bridge.install("b", "car"))
        assertEquals("car", data["b"])
        assertFalse(bridge.install("a", "car"))
        assertEquals("weather", data["a"])
        assertTrue(CardBridge(store).restore())
        assertEquals("clock", data["b"])
        assertNull(saved)
    }

    @Test fun failedBackupDoesNotWrite() {
        canBackup = false
        assertFalse(bridge.install("a", "car"))
        assertEquals("weather", data["a"])
    }

    @Test fun interruptedInstallKeepsJournal() {
        writable = false
        assertFalse(bridge.install("a", "car"))
        assertNotNull(saved)
        assertTrue(CardBridge(store).restore())
    }

    @Test fun interruptedRestoreCanRetry() {
        assertTrue(bridge.install("a", "car"))
        writable = false
        assertFalse(bridge.restore())
        assertNotNull(saved)
        writable = true
        assertTrue(CardBridge(store).restore())
    }

    @Test fun externalChangeNeverOverwritten() {
        assertTrue(bridge.install("a", "car"))
        data["a"] = "system update"
        assertFalse(bridge.restore())
        assertEquals("system update", data["a"])
        assertNotNull(saved)
    }

    @Test fun missingActionNeverShiftsControls() {
        assertFalse(ControlPolicy.complete(setOf(0, 2, 3)))
        assertTrue(ControlPolicy.complete(setOf(2, 0, 3, 1)))
        assertFalse(ControlPolicy.complete(setOf(1, 2, 3, 4)))
    }

    @Test fun accidentalTouchModes() {
        assertEquals(listOf(0, 2), (0..3).filter { ControlPolicy.needsHold(0, it) })
        assertTrue((0..3).none { ControlPolicy.needsHold(1, it) })
        assertTrue((0..3).all { ControlPolicy.needsHold(2, it) })
    }

    @Test fun hyperOsRearResumedIsDisplayLocal() {
        val dump = """
            Display #1 (activities from top to bottom):
                * Hist  #0: ActivityRecord{abc u0 example/.Probe t10881}
                Resumed: ActivityRecord{abc u0 example/.Probe t10881}
            Display #0 (activities from top to bottom):
                topResumedActivity=ActivityRecord{def u0 example/.Main t10882}
                ResumedActivity: ActivityRecord{abc u0 example/.Probe t10881}
        """.trimIndent()
        val rear = DisplayTasks.parse(dump, 1)
        assertTrue(rear.resumed(10881))
        assertFalse(rear.contains(10882))
        assertFalse(rear.contains(1088))
        assertFalse(DisplayTasks.parse(dump, 0).contains(10881))
        assertTrue(DisplayTasks.parse(dump, 0).resumed(10882))
        assertFalse(DisplayTasks.parse(dump, 2).contains(10881))
    }

    @Test fun wakeOnlyRestoresOurHiddenTaskBehindRearHome() {
        val dump = """
            Display #1 (activities from top to bottom):
              * Hist  #0: ActivityRecord{abc u0 com.mirear.xpengwidget/.RearWidgetActivity t10888}
              Resumed: ActivityRecord{def u0 com.xiaomi.subscreencenter/.SubScreenLauncher t4}
            Display #0 (activities from top to bottom):
              Resumed: ActivityRecord{ghi u0 example/.Main t6}
        """.trimIndent()
        assertTrue(DisplayTasks.parse(dump, 1).canRestore(10888))
        assertFalse(DisplayTasks.parse(dump, 0).canRestore(10888))
        assertFalse(DisplayTasks.parse(dump, 1).canRestore(4))
        assertFalse(DisplayTasks.parse(dump.replace("SubScreenLauncher", "Camera"), 1).canRestore(10888))
        assertFalse(DisplayTasks.parse(dump.replace("RearWidgetActivity", "MainActivity"), 1).canRestore(10888))
    }
}
