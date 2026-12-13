package com.cmc.launcher.game.launch

import android.os.Process
import android.util.Log
import com.cmc.launcher.path.PathManager
import com.cmc.launcher.utils.logging.Logger
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object LaunchTiming {

    private const val TAG = "LaunchTiming"
    private const val FILE_NAME = "launch_timing.log"

    @Volatile
    private var startedAt = 0L

    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val lock = Any()

    fun start() {
        startedAt = System.nanoTime()
        mark("begin")
    }

    fun startIfNeeded() {
        if (startedAt == 0L) start()
    }

    fun mark(label: String) {
        val start = startedAt
        if (start == 0L) return
        val elapsed = (System.nanoTime() - start) / 1_000_000L
        Log.i(TAG, "$label=${elapsed}ms")
        Logger.info(TAG, "$label=${elapsed}ms")
        appendToFile(label, elapsed)
    }

    private fun appendToFile(label: String, elapsed: Long) {
        val process = runCatching {
            if (Process.myPid() == Process.myTid()) "main" else "pid-${Process.myPid()}"
        }.getOrDefault("unknown")
        synchronized(lock) {
            val line = "${timeFormat.format(Date())} [$process] $label=${elapsed}ms\n"
            runCatching {
                val dir = PathManager.DIR_LAUNCHER_LOGS
                if (!dir.exists()) dir.mkdirs()
                File(dir, FILE_NAME).appendText(line)
            }
        }
    }
}
