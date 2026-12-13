package com.cmc.launcher.ui.screens.game.elements

internal class PendingLogBuffer(private val capacity: Int) {
    private val entries = ArrayDeque<String>(capacity)

    init {
        require(capacity > 0)
    }

    @Synchronized
    fun add(message: String) {
        if (entries.size == capacity) entries.removeFirst()
        entries.addLast(message)
    }

    @Synchronized
    fun drain(): List<String> {
        if (entries.isEmpty()) return emptyList()
        val batch = entries.toList()
        entries.clear()
        return batch
    }

    @Synchronized
    fun clear() {
        entries.clear()
    }
}
