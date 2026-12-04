package com.cmc.launcher.game.launch

import com.cmc.launcher.path.PathManager
import com.cmc.launcher.utils.logging.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.io.RandomAccessFile

object GameLogTimingWatcher {

    private const val TAG = "GameLogTiming"
    private const val TIMEOUT_MS = 10 * 60 * 1000L
    private const val POLL_MS = 300L

    private val handled = linkedMapOf(
        "game_first" to false,
        "gl_ready" to false,
        "menu" to false
    )
    private var watching = false

    fun reset() {
        handled.keys.forEach { handled[it] = false }
        watching = false
    }

    fun start() {
        if (watching) return
        watching = true
        val logFile = File(PathManager.DIR_LAUNCHER_LOGS, "latest_game.log")
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { watch(logFile) }
                .onFailure { Logger.warning(TAG, "Unable to watch the game log", it) }
            if (handled["menu"] != true) {
                LaunchTiming.mark("menu_missing")
            }
        }
    }

    private suspend fun watch(logFile: File) {
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        var offset = 0L
        while (System.currentTimeMillis() < deadline) {
            delay(POLL_MS)
            if (!logFile.isFile) continue
            val length = logFile.length()
            if (length <= offset) continue
            val buffer = ByteArray((length - offset).toInt())
            runCatching {
                RandomAccessFile(logFile, "r").use { file ->
                    file.seek(offset)
                    file.readFully(buffer)
                }
            }.onFailure { continue }
            offset = length
            scan(String(buffer, Charsets.UTF_8))
            if (handled["menu"] == true) return
        }
    }

    private fun scan(text: String) {
        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty()) return@forEach
            if (handled["game_first"] != true) {
                handled["game_first"] = true
                LaunchTiming.mark("game_first")
            }
            if (handled["gl_ready"] != true && isGraphicsLine(line)) {
                handled["gl_ready"] = true
                LaunchTiming.mark("gl_ready")
            }
            if (handled["menu"] != true && isMenuLine(line)) {
                handled["menu"] = true
                LaunchTiming.mark("menu")
            }
        }
    }

    private fun isGraphicsLine(line: String): Boolean {
        if (line.contains("LWJGL", ignoreCase = true) && line.contains("Version", ignoreCase = true)) {
            return true
        }
        if (line.contains("GLFW", ignoreCase = true)) return true
        if (line.contains("Created GL", ignoreCase = true)) return true
        if (line.contains("OpenGL", ignoreCase = true) && line.contains("card", ignoreCase = true)) {
            return true
        }
        return line.contains("Backend library", ignoreCase = true)
    }

    private fun isMenuLine(line: String): Boolean {
        if (line.contains("Sound engine started", ignoreCase = true)) return true
        if (line.contains("Created:", ignoreCase = true) && line.contains("minecraft:textures/atlas", ignoreCase = true)) {
            return true
        }
        return line.contains("OpenAL initialized", ignoreCase = true)
    }
}