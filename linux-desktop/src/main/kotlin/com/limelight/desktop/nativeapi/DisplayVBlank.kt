// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import java.lang.reflect.Method

/**
 * The display's vblanks as the kernel times them (DRM_IOCTL_WAIT_VBLANK on the CRTC whose mode period matches the display's
 * refresh), on [System.nanoTime]'s scale. Skiko already carries this source for its Swing pacing (`LinuxDrmVBlankClock`, in its
 * native library); its natives are reached through the class's public bridge methods. A thread waits on the vblanks and keeps the
 * latest one and the measured period; [stop] ends it. Null from [start] when the source cannot be opened (no DRM device access, a
 * remote session, no Skiko native library yet), and then the pacing falls back to drawing at once.
 */
class DisplayVBlank private constructor(private val handle: Long, nominalPeriodNanos: Long) {
    @Volatile private var running = true
    @Volatile var lastNanos = 0L
        private set
    /** The measured period, smoothed; the nominal one until two vblanks were seen. */
    @Volatile var periodNanos = nominalPeriodNanos
        private set
    @Volatile var ticks = 0L
        private set

    private val thread = Thread({ run() }, "DELOS display vblank").apply { isDaemon = true }

    private fun run() {
        try {
            while (running) {
                val tick = bridge!!.waitTick(handle)
                if (tick < 0) break
                if (tick == 0L) continue
                val previous = lastNanos
                if (previous > 0) {
                    val interval = tick - previous
                    // One refresh (not a missed one or a spin): fold it into the period
                    if (interval > periodNanos / 2 && interval < periodNanos * 3 / 2) periodNanos += (interval - periodNanos) / 16
                }
                lastNanos = tick
                ticks++
            }
        } finally {
            running = false
            bridge?.close(handle)
        }
    }

    /**
     * The first vblank after [now] as predicted from the last one, also for a [now] before it (the HDR window's frames are timed
     * after the fact, HdrStreamWindow.feedStats); 0 before any was seen or after the source ended.
     */
    fun nextAfter(now: Long): Long {
        val last = lastNanos
        val period = periodNanos
        if (!running || last == 0L || period <= 0) return 0L
        return firstAfter(last, period, now)
    }

    val alive: Boolean get() = running

    fun stop() {
        running = false
    }

    private class Bridge(private val wait: Method, private val close: Method) {
        fun waitTick(handle: Long): Long = wait.invoke(null, handle) as Long
        fun close(handle: Long) {
            runCatching { close.invoke(null, handle) }
        }
    }

    companion object {
        private val bridge: Bridge? by lazy {
            runCatching {
                val type = Class.forName("org.jetbrains.skiko.swing.LinuxDrmVBlankClock")
                Bridge(type.getMethod("access\$nativeWaitTick", java.lang.Long.TYPE), type.getMethod("access\$nativeClose", java.lang.Long.TYPE))
            }.getOrNull()
        }

        /** The first refresh strictly after [now] on the grid of vblanks [period] apart through [last], before or after [last]. */
        internal fun firstAfter(last: Long, period: Long, now: Long): Long = last + (Math.floorDiv(now - last, period) + 1) * period

        /** Opens the vblank source of the display refreshing at [refreshHz]; call once Skiko's native library is loaded (a window is showing). */
        fun start(refreshHz: Int): DisplayVBlank? {
            if (refreshHz <= 0 || System.getProperty("os.name") != "Linux" || bridge == null) return null
            val period = 1_000_000_000L / refreshHz
            val handle = runCatching {
                Class.forName("org.jetbrains.skiko.swing.LinuxDrmVBlankClock").getMethod("access\$nativeOpen", java.lang.Long.TYPE)
                    .invoke(null, period) as Long
            }.getOrDefault(0L)
            if (handle == 0L) return null
            return DisplayVBlank(handle, period).also { it.thread.start() }
        }
    }
}
