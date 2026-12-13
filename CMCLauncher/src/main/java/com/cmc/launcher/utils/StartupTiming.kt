package com.cmc.launcher.utils

import android.os.SystemClock
import com.cmc.launcher.utils.logging.Logger
import java.util.concurrent.atomic.AtomicLong

// 只记录本进程首次启动。预绘制是界面就绪信号，不包含屏幕合成时间。
// Record the first launch only. Pre-draw indicates readiness, before display composition.
internal object StartupTiming {
    private val start = AtomicLong()

    fun begin() {
        start.compareAndSet(0L, SystemClock.elapsedRealtime())
    }

    fun mark(stage: String, finish: Boolean = false) {
        val origin = if (finish) start.getAndSet(0L) else start.get()
        if (origin != 0L) Logger.info("Startup", "$stage +${SystemClock.elapsedRealtime() - origin} ms")
    }
}
