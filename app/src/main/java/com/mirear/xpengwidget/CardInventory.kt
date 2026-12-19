package com.mirear.xpengwidget

import java.io.File

/** Return only local candidate IDs. No reading content, no extraction and no writes. */
object CardInventory {
    fun scan(root: File): List<String> {
        if (!root.isDirectory) return emptyList()
        val parent = root.canonicalFile
        val entries = parent.listFiles() ?: error("无法列出本地卡片")
        return entries.asSequence().filter { dir ->
            dir.name.endsWith("_extracted") && dir.isDirectory && dir.canonicalFile == dir
        }.filter { dir ->
            val payload = File(dir, "rearscreen")
            payload.canonicalFile == payload && payload.isFile && payload.canRead() && payload.length() > 0
        }.map { it.name.removeSuffix("_extracted") }
            .filter { it.isNotBlank() && it.length <= 128 && it.none(Char::isISOControl) }
            .sorted().take(100).toList()
    }
}
