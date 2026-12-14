package com.cmc.launcher.game.launch

import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.cmc.launcher.path.PathManager
import com.cmc.launcher.utils.logging.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal class LaunchClock(private val now: () -> Long) {
    @Volatile
    var startedAtMs = 0L
        private set

    fun begin(originMs: Long = 0L) {
        val current = now()
        startedAtMs = if (originMs in 1L..current) originMs else current
    }

    fun sample(): Sample? {
        val origin = startedAtMs
        if (origin == 0L) return null
        return Sample(origin, (now() - origin).coerceAtLeast(0L))
    }

    data class Sample(val originMs: Long, val elapsedMs: Long)
}

object LaunchTiming {
    private const val TAG = "LaunchTiming"
    private const val FILE_NAME = "launch_timing.log"
    private val clock = LaunchClock(SystemClock::elapsedRealtime)
    private val writer = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val timeFormat by lazy { SimpleDateFormat("HH:mm:ss.SSS", Locale.US) }

    internal val startedAtMs: Long get() = clock.startedAtMs

    fun start() {
        clock.begin()
        mark("begin")
    }

    fun resume(originMs: Long) {
        clock.begin(originMs)
    }

    @JvmOverloads
    fun mark(label: String, details: String = "") {
        val sample = clock.sample() ?: return
        val timestamp = System.currentTimeMillis()
        val message = "$label=${sample.elapsedMs}ms launch=${sample.originMs}$details"
        Log.i(TAG, message)
        writer.launch {
            runCatching {
                val dir = PathManager.DIR_LAUNCHER_LOGS
                if (!dir.exists()) dir.mkdirs()
                val time = timeFormat.format(Date(timestamp))
                val line = "$time [pid-${Process.myPid()}] $message\n"
                File(dir, FILE_NAME).appendText(line)
            }.onFailure { Log.w(TAG, "Unable to append launch timing", it) }
            Logger.info(TAG, message)
        }
    }
}
