// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

/** Owns references to native frame slots until presentation. All calls are under the renderer's lock. */
internal class PacedFrameQueue<T>(private val capacity: Int) {
    private class Entry<T>(val target: Long, val slot: Int, val picture: T)
    private val pending = ArrayDeque<Entry<T>>(capacity)
    private var displayed: Entry<T>? = null
    private var drawing: Entry<T>? = null

    /** Called by the single decoder producer before writing. CPU and GPU slot namespaces are disjoint. */
    fun writableSlot(first: Int, count: Int, preferred: Int = 0): Int {
        fun occupied(slot: Int) = displayed?.slot == slot || drawing?.slot == slot || pending.any { it.slot == slot }
        for (offset in 0 until count) {
            val slot = first + (preferred + offset) % count
            if (!occupied(slot)) return slot
        }
        return -1
    }

    /** Equal targets replace each other. When the pool fills, keep the older frames queued in order. */
    fun enqueue(target: Long, slot: Int, picture: T, replacePending: Boolean = false): Boolean {
        if (replacePending) pending.clear()
        if (pending.lastOrNull()?.target == target) pending.removeLast()
        if (pending.size >= capacity) return false
        pending.addLast(Entry(target, slot, picture))
        return true
    }

    val nextTarget: Long? get() = pending.firstOrNull()?.target
    val lastTarget: Long? get() = pending.lastOrNull()?.target

    /** Take at most one frame; retain the previously displayed picture for redraws while no new frame is due. */
    fun beginDraw(target: Long): T? {
        if (pending.firstOrNull()?.let { it.target <= target } == true) displayed = pending.removeFirst()
        drawing = displayed
        return drawing?.picture
    }

    fun endDraw() { drawing = null }

    fun clear() {
        pending.clear()
        displayed = null
        // The current draw may still be recording; endDraw releases its slot.
    }
}
