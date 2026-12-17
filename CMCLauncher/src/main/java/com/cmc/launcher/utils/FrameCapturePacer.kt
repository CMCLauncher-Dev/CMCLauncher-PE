package com.cmc.launcher.utils

internal class FrameCapturePacer(private val minimumIntervalMs: Long) {
    private var lastCaptureMs: Long? = null

    fun tryCapture(nowMs: Long): Boolean {
        val previous = lastCaptureMs
        if (previous != null && nowMs - previous < minimumIntervalMs) return false
        lastCaptureMs = nowMs
        return true
    }

    fun reset() {
        lastCaptureMs = null
    }
}
