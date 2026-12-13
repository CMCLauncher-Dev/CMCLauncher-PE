package com.cmc.launcher.game.version.download

import java.io.File

internal class AssetTargets(
    private val directory: File,
    private val namedFiles: Boolean,
    private val scheduledObjects: MutableSet<String>
) {
    fun claim(path: String, hash: String): File? {
        if (namedFiles) return File(directory, path)
        if (!scheduledObjects.add(hash)) return null
        return File(directory, "objects/${hash.substring(0, 2)}/$hash")
    }
}
