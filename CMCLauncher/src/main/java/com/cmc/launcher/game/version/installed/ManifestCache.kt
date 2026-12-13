package com.cmc.launcher.game.version.installed

import java.io.File
import java.security.MessageDigest

// 扫描由 RefreshQueue 串行执行。内容摘要可识别保留时间戳的同大小替换。
// Scans are serialized. Content digests catch same-size replacements with preserved timestamps.
internal class ManifestCache<T : Any> {
    private class Entry<T>(val digest: ByteArray, val value: T)
    private val entries = mutableMapOf<File, Entry<T>>()
    private val scanned = mutableSetOf<File>()

    fun read(file: File, parse: (String) -> T?): T? {
        val bytes = file.readBytes()
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        scanned.add(file)
        val previous = entries[file]
        if (previous != null && previous.digest.contentEquals(digest)) return previous.value
        val value = parse(bytes.decodeToString()) ?: return null
        entries[file] = Entry(digest, value)
        return value
    }

    fun retainScanned() {
        entries.keys.retainAll(scanned)
        scanned.clear()
    }
}
