// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import com.limelight.diag.DiagLog
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import java.io.File
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** The computer's touch screens, from the kernel's list of input devices (/proc/bus/input/devices, which every user may read). */
internal object Touchscreens {
    data class Device(val name: String, val vendor: Int, val product: Int)

    fun read(): List<Device> = runCatching { parse(File("/proc/bus/input/devices").readText()) }.getOrDefault(emptyList())

    /**
     * A touch screen is a direct input device (INPUT_PROP_DIRECT: a touch lands where the finger is, unlike a touchpad's) with absolute
     * positions (ABS_X or ABS_MT_POSITION_X). The Steam Deck's FTS3528 is one; its "UNKNOWN" twin, the Steam controller's trackpads and
     * a laptop's touchpad are not. Each bitmap is hexadecimal words of 64 bits, the highest first, leading zero words left out.
     */
    fun parse(text: String): List<Device> = text.split(BLANK_LINE).mapNotNull { block ->
        val lines = block.lines()
        fun value(prefix: String) = lines.firstOrNull { it.startsWith(prefix) }?.substring(prefix.length)?.trim()
        fun has(bitmap: String, bit: Int): Boolean {
            val words = value("B: $bitmap=")?.split(' ')?.filter(String::isNotEmpty) ?: return false
            val word = words.getOrNull(words.size - 1 - bit / 64) ?: return false
            return (java.lang.Long.parseUnsignedLong(word, 16) ushr (bit % 64)) and 1L == 1L
        }
        if (!has("PROP", INPUT_PROP_DIRECT) || !(has("ABS", ABS_X) || has("ABS", ABS_MT_POSITION_X))) return@mapNotNull null
        val ids = value("I:").orEmpty()
        fun id(name: String) = Regex("$name=([0-9a-fA-F]+)").find(ids)?.groupValues?.get(1)?.toIntOrNull(16) ?: 0
        Device(value("N: Name=").orEmpty().trim('"'), id("Vendor"), id("Product"))
    }

    private val BLANK_LINE = Regex("\\n\\s*\\n")
    private const val INPUT_PROP_DIRECT = 1
    private const val ABS_X = 0x00
    private const val ABS_MT_POSITION_X = 0x35
}

/**
 * Which of the window's pointer events a finger made. X turns a touch into pointer events for the window (a move to the finger, a press,
 * drags, a release), and DELOS's window reads only those through AWT, so the touches themselves ([X11TouchWatch]) say when a finger was
 * on the screen: while one is down, and for [tailMs] after the last touch event (X's release and a quick tap's events can reach the
 * window after the touch ended). A finger reported down without any touch event for [holdMs] counts as lifted, so a lost end never
 * turns the mouse into touch for good. Times in milliseconds of one clock.
 */
internal class TouchPresses(private val tailMs: Long = TAIL_MS, private val holdMs: Long = HOLD_MS) {
    private val down = HashSet<Int>()
    private var last = Long.MIN_VALUE

    /** Finger [id] touched the screen; true for a finger that was not down yet. */
    fun began(id: Int, now: Long): Boolean {
        last = now
        return down.add(id)
    }

    /** A finger on the screen moved. */
    fun moved(now: Long) {
        last = now
    }

    fun ended(id: Int, now: Long) {
        down -= id
        last = now
    }

    fun touching(now: Long): Boolean {
        if (last == Long.MIN_VALUE) return false
        val since = now - last
        return since <= tailMs || (down.isNotEmpty() && since <= holdMs)
    }

    companion object {
        const val TAIL_MS = 300L
        const val HOLD_MS = 10_000L
    }
}

/**
 * The touches on the screen as X reports them: XInput 2.2's raw touch events, selected on the root window, which every client may do
 * without taking any event from another (the window's own pointer events keep going to AWT). DELOS for Linux runs on X (XWayland on a
 * Wayland desktop), where AWT sees a touch only as the pointer. [onTouchDown] runs on the watch's own thread for each finger that
 * touches the screen. Its X connection is its own and only its thread uses it.
 */
internal class X11TouchWatch private constructor(
    private val x: Xlib, private val display: Pointer, private val opcode: Int, private val onTouchDown: () -> Unit,
) : AutoCloseable {
    private val lock = ReentrantLock()
    private val touched = lock.newCondition()
    private val presses = TouchPresses()
    @Volatile private var running = true
    private val libc = Native.load("c", LibC::class.java)

    init {
        Thread(::watch, "DELOS touch").apply { isDaemon = true; start() }
    }

    /** Whether a pointer event now comes from a finger ([TouchPresses.touching]). */
    fun touching(): Boolean = lock.withLock { presses.touching(clock()) }

    /**
     * Whether a press now comes from a finger, waiting up to [waitMs] for a touch X already sent but this watch has not read yet: X sends
     * the touch first, but the press may still reach the window's thread before this one has read it.
     */
    fun pressIsTouch(waitMs: Long): Boolean {
        lock.withLock {
            var left = waitMs * 1_000_000
            while (!presses.touching(clock())) {
                if (left <= 0) return false
                left = touched.awaitNanos(left)
            }
            return true
        }
    }

    override fun close() {
        running = false
    }

    private fun watch() {
        val event = Memory(XEVENT_SIZE)
        val poll = Memory(POLLFD_SIZE)
        val fd = x.XConnectionNumber(display)
        try {
            while (running) {
                if (x.XPending(display) == 0) {
                    poll.setInt(0, fd)
                    poll.setShort(4, POLLIN)
                    poll.setShort(6, 0)
                    libc.poll(poll, NativeLong(1), POLL_MS)
                    continue
                }
                x.XNextEvent(display, event)
                if (event.getInt(0) != GENERIC_EVENT || event.getInt(COOKIE_EXTENSION) != opcode) continue
                if (x.XGetEventData(display, event) == 0) continue
                try {
                    val raw = event.getPointer(COOKIE_DATA) ?: continue
                    val id = raw.getInt(RAW_DETAIL)
                    val now = clock()
                    when (event.getInt(COOKIE_EVTYPE)) {
                        XI_RAW_TOUCH_BEGIN -> {
                            val first = lock.withLock { presses.began(id, now).also { touched.signalAll() } }
                            if (first) onTouchDown()
                        }
                        XI_RAW_TOUCH_UPDATE -> lock.withLock { presses.moved(now) }
                        XI_RAW_TOUCH_END -> lock.withLock { presses.ended(id, now) }
                    }
                } finally {
                    x.XFreeEventData(display, event)
                }
            }
        } catch (failure: Throwable) {
            DiagLog.w(TAG, "Touch watch stopped: ${failure.message}") // l10n-ignore
        } finally {
            x.XCloseDisplay(display)
        }
    }

    @Suppress("FunctionName")
    internal interface Xlib : Library {
        fun XOpenDisplay(name: String?): Pointer?
        fun XCloseDisplay(display: Pointer): Int
        fun XDefaultRootWindow(display: Pointer): NativeLong
        fun XQueryExtension(display: Pointer, name: String, opcode: IntByReference, event: IntByReference, error: IntByReference): Int
        fun XConnectionNumber(display: Pointer): Int
        fun XPending(display: Pointer): Int
        fun XNextEvent(display: Pointer, event: Pointer): Int
        fun XGetEventData(display: Pointer, cookie: Pointer): Int
        fun XFreeEventData(display: Pointer, cookie: Pointer)
        fun XFlush(display: Pointer): Int
    }

    @Suppress("FunctionName")
    internal interface Xi : Library {
        fun XIQueryVersion(display: Pointer, major: IntByReference, minor: IntByReference): Int
        fun XISelectEvents(display: Pointer, window: NativeLong, masks: Pointer, count: Int): Int
    }

    internal interface LibC : Library {
        fun poll(fds: Pointer, count: NativeLong, timeout: Int): Int
    }

    companion object {
        private const val TAG = "Input"

        /** A watch on the X display's touches, or null where X has no touch events for clients (before XInput 2.2) or cannot be reached. */
        fun start(onTouchDown: () -> Unit): X11TouchWatch? = runCatching { open(onTouchDown) }
            .onFailure { DiagLog.w(TAG, "No touch events from X: ${it.message}") } // l10n-ignore
            .getOrNull()

        private fun open(onTouchDown: () -> Unit): X11TouchWatch? {
            // The event layouts below are those of 64-bit Linux, the only one DELOS for Linux is built for
            if (Native.LONG_SIZE != 8 || Native.POINTER_SIZE != 8) return null
            val x = Native.load("X11", Xlib::class.java)
            val xi = runCatching { Native.load("Xi", Xi::class.java) }.getOrElse { Native.load("libXi.so.6", Xi::class.java) }
            val display = x.XOpenDisplay(null) ?: return null
            try {
                val opcode = IntByReference()
                if (x.XQueryExtension(display, "XInputExtension", opcode, IntByReference(), IntByReference()) == 0) {
                    x.XCloseDisplay(display)
                    return null
                }
                val major = IntByReference(2)
                val minor = IntByReference(2)
                if (xi.XIQueryVersion(display, major, minor) != 0 || major.value < 2 || (major.value == 2 && minor.value < 2)) {
                    x.XCloseDisplay(display)
                    return null
                }
                // XIEventMask { int deviceid; int mask_len; unsigned char *mask; } for every device's raw touches
                val bits = Memory(MASK_LEN.toLong()).apply { clear() }
                for (type in intArrayOf(XI_RAW_TOUCH_BEGIN, XI_RAW_TOUCH_UPDATE, XI_RAW_TOUCH_END)) {
                    val byte = type shr 3
                    bits.setByte(byte.toLong(), (bits.getByte(byte.toLong()).toInt() or (1 shl (type and 7))).toByte())
                }
                val mask = Memory(16).apply {
                    setInt(0, XI_ALL_DEVICES)
                    setInt(4, MASK_LEN)
                    setPointer(8, bits)
                }
                xi.XISelectEvents(display, x.XDefaultRootWindow(display), mask, 1)
                x.XFlush(display)
                return X11TouchWatch(x, display, opcode.value, onTouchDown)
            } catch (failure: Throwable) {
                x.XCloseDisplay(display)
                throw failure
            }
        }

        private fun clock() = System.nanoTime() / 1_000_000

        private const val XI_ALL_DEVICES = 0
        private const val XI_RAW_TOUCH_BEGIN = 22
        private const val XI_RAW_TOUCH_UPDATE = 23
        private const val XI_RAW_TOUCH_END = 24
        /** XIMaskLen(XI_RawTouchEnd): the mask's bytes up to the last event type selected. */
        private const val MASK_LEN = (XI_RAW_TOUCH_END shr 3) + 1
        private const val GENERIC_EVENT = 35

        /** XEvent is a union of 24 longs. */
        private const val XEVENT_SIZE = 24L * 8
        /** XGenericEventCookie: int type, unsigned long serial, Bool send_event, Display *display, int extension, int evtype, unsigned int cookie, void *data. */
        private const val COOKIE_EXTENSION = 32L
        private const val COOKIE_EVTYPE = 36L
        private const val COOKIE_DATA = 48L
        /** XIRawEvent's detail (the touch's id) after the cookie's header, Time time, int deviceid and int sourceid. */
        private const val RAW_DETAIL = 56L

        /** struct pollfd { int fd; short events; short revents; } */
        private const val POLLFD_SIZE = 8L
        private const val POLLIN: Short = 1
        /** How long the watch sleeps between looks at its running flag while X sends nothing. */
        private const val POLL_MS = 250
    }
}
