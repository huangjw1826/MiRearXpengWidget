package com.mirear.xpengwidget

/** Only app-owned sample cards are supplied until a device adapter has been verified. */
data class CardBackup(val id: String, val original: String, val replacement: String)

interface CardStore {
    fun ids(): Set<String>
    fun read(id: String): String?
    fun replace(id: String, expected: String, value: String): Boolean
    fun backup(): CardBackup?
    fun save(value: CardBackup?): Boolean
}

class CardBridge(private val store: CardStore) {
    fun choices() = store.ids().filter { !store.read(it).isNullOrEmpty() }

    fun install(selected: String?, content: String): Boolean {
        if (selected == null || selected !in choices() || store.backup() != null) return false
        val old = store.read(selected) ?: return false
        if (old == content || content.isBlank()) return false
        val copy = CardBackup(selected, old, content)
        if (!store.save(copy) || store.backup() != copy) return false
        // Keep the journal even on ambiguous write failure. Restore can resume after restart.
        return store.replace(selected, old, content) && store.read(selected) == content
    }

    fun restore(): Boolean {
        val copy = store.backup() ?: return false
        val current = store.read(copy.id)
        if (current != copy.original) {
            if (current != copy.replacement ||
                !store.replace(copy.id, copy.replacement, copy.original)) return false
        }
        return store.read(copy.id) == copy.original && store.save(null)
    }
}
