package com.mirear.xpengwidget

object ControlPolicy {
    fun complete(slots: Set<Int>) = slots == setOf(0, 1, 2, 3)
    fun needsHold(mode: Int, slot: Int) = when (mode) {
        1 -> false
        2 -> true
        else -> slot == 0 || slot == 2
    }
}
