// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

/** Bounded correlation of completed decode units with their later pictures; dropped frames cannot grow this history. */
internal class FrameCompletionTimes(private val capacity: Int = 512) {
    private val times = LinkedHashMap<Long, Long>()
    init { require(capacity > 0) }

    @Synchronized fun remember(id: Long, completeNs: Long) {
        times.remove(id)
        if (completeNs <= 0L) return
        times[id] = completeNs
        while (times.size > capacity) times.remove(times.keys.first())
    }
    @Synchronized fun take(id: Long): Long = times.remove(id) ?: 0L
    @Synchronized fun get(id: Long): Long = times[id] ?: 0L
    @Synchronized fun clear() = times.clear()
}
