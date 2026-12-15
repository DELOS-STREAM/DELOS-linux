// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import com.limelight.diag.DiagLog
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.NativeLongByReference
import com.sun.jna.ptr.PointerByReference
import java.io.File
import kotlin.math.abs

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

/** What X reported of a finger on DELOS's window: [kind] (BEGIN, UPDATE, END), the touch's [id], its root position in pixels and X's [time]. */
internal class XTouch(val kind: Int, val id: Int, val rootX: Double, val rootY: Double, val time: Long) {
    companion object {
        const val BEGIN = 0
        const val UPDATE = 1
        const val END = 2
    }
}

/**
 * The pointer events X still makes of a finger DELOS takes as touch. The touch drives X's pointer: X moves it to the finger, and AWT
 * gets the pointer entering, leaving or moving there although no mouse moved. Reaching Compose, such a pointer event focused the
 * element under the finger as a hover does (a swipe focused the cover it began on), and, being another pointer than the finger, it
 * ended the finger's gesture in Compose's eyes (a list stopped following the finger). These are the shadows: every pointer event
 * while a finger is down and for [tailMs] after the last one lifted, and later ones exactly where the last finger was until the
 * pointer is seen anywhere else. A mouse wheel is never one. Called from X's thread and the window's, in X's root pixels.
 */
internal class TouchShadow(private val tailMs: Long = TAIL_MS) {
    private val down = HashSet<Int>()
    private var lastX = Double.NaN
    private var lastY = Double.NaN
    private var lifted = Long.MIN_VALUE / 2
    /** X's pointer still stands where the last finger was. */
    private var parked = false

    @Synchronized
    fun touched(touch: XTouch, now: Long) {
        when (touch.kind) {
            XTouch.BEGIN -> down += touch.id
            XTouch.END -> {
                down -= touch.id
                lifted = now
            }
        }
        lastX = touch.rootX
        lastY = touch.rootY
        parked = true
    }

    /** Whether a pointer event at root pixel ([x], [y]) at [now] is a finger's shadow, not the mouse. */
    @Synchronized
    fun shadows(x: Double, y: Double, now: Long): Boolean {
        if (down.isNotEmpty() || now - lifted <= tailMs) return true
        if (parked && abs(x - lastX) < 1.0 && abs(y - lastY) < 1.0) return true
        parked = false
        return false
    }

    companion object {
        const val TAIL_MS = 300L
    }
}

/**
 * The touch screen as X reports it to DELOS (XWayland on a Wayland desktop): X turns a touch into pointer events for every window
 * that has selected none of XInput 2's touch events, and AWT reads only those. This watch selects the touch events on DELOS's window
 * and every X window in it ([watchWindow]), so X gives that window's touches to DELOS as touches (press, moves, release with the
 * finger's id, [onTouch] on this watch's thread) and no longer makes pointer events of them; [owning] false gives them back. Raw
 * touch events on the root window are no route: XWayland sends raw events only to the client of the focused window, and this watch
 * has its own X connection (a probe on the Steam Deck saw none, not even a trackpad click's). Its X connection is its own and only
 * its thread uses it.
 */
internal class X11TouchScreen private constructor(
    private val x: Xlib, private val xi: Xi, private val display: Pointer, private val opcode: Int, owning: Boolean,
    private val onTouch: (XTouch) -> Unit,
) : AutoCloseable {
    @Volatile private var running = true
    /** Whether the window's touches are DELOS's own; false gives them back to X's pointer emulation. */
    @Volatile var owning = owning
        set(value) {
            field = value
            rescan = true
        }
    /** An X window of DELOS's window (AWT's), 0 before it shows. */
    @Volatile private var window = 0L
    /**
     * The PSN sign-in window's X window (LinuxPsSignIn), 0 when none shows: its touches are DELOS's too while it shows. Another client
     * (GTK's) holds that window's touch selection, which only one X client may have, so a selection here failed and a finger reached
     * nothing (Steam Deck, 2026-12-13). This watch grabs the window's touches instead ([grabSignIn]; a grab comes before any selection),
     * and DELOS presses the page itself.
     */
    @Volatile var signInWindow = 0L
        set(value) {
            field = value
            rescan = true
        }
    @Volatile private var rescan = false
    private val libc = Native.load("c", LibC::class.java)
    private val touchMask = eventMask(XI_ALL_MASTER_DEVICES, XI_TOUCH_BEGIN, XI_TOUCH_UPDATE, XI_TOUCH_END)
    private val noMask = eventMask(XI_ALL_MASTER_DEVICES)
    /** The X windows whose touches are DELOS's now (this thread only). */
    private val owned = HashSet<Long>()
    private var lastScan = 0L
    private var linesLogged = 0
    /** The sign-in's top-level X window whose touches this watch grabs, 0 for none (this thread only). */
    private var grabbed = 0L

    init {
        Thread(::watch, "DELOS touch").apply { isDaemon = true; start() }
    }

    /** DELOS's window is [xid] (any of its X windows): its touches are taken over from the next look on. */
    fun watchWindow(xid: Long) {
        window = xid
        rescan = true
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
                val now = clock()
                if (window != 0L && (rescan || now - lastScan >= RESCAN_MS)) {
                    rescan = false
                    lastScan = now
                    claim(window, signInWindow)
                }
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
                    val data = event.getPointer(COOKIE_DATA) ?: continue
                    handle(event.getInt(COOKIE_EVTYPE), data)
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

    private fun handle(type: Int, data: Pointer) {
        val id = data.getInt(EVENT_DETAIL)
        if (linesLogged < LOG_LINES) {
            linesLogged++
            DiagLog.i(TAG, "X touch event $type: device ${data.getInt(EVENT_DEVICE)}, source ${data.getInt(EVENT_SOURCE)}, touch $id") // l10n-ignore
        }
        val target = data.getNativeLong(EVENT_WINDOW).toLong()
        // A touch the grab brought: DELOS takes it, so X sends it to no one else (GTK's selection) and makes no pointer of it
        if (type == XI_TOUCH_BEGIN && grabbed != 0L && target == grabbed) {
            xi.XIAllowTouchEvents(display, data.getInt(EVENT_DEVICE), id, NativeLong(target), XI_ACCEPT_TOUCH)
        }
        val kind = when (type) {
            XI_TOUCH_BEGIN -> XTouch.BEGIN
            XI_TOUCH_UPDATE -> XTouch.UPDATE
            XI_TOUCH_END -> XTouch.END
            else -> return
        }
        val time = data.getNativeLong(EVENT_TIME).toLong() and 0xFFFF_FFFFL
        onTouch(XTouch(kind, id, data.getDouble(EVENT_ROOT_X), data.getDouble(EVENT_ROOT_Y), time))
    }

    /**
     * Selects the touch events on DELOS's top-level X window ([xid]) and every window in it (AWT's content and the drawing surface; X
     * gives a touch to the deepest window under the finger that selected touch or pointer events), or none when not [owning]; grabs
     * the sign-in window's ([signIn], 0 for none).
     */
    private fun claim(xid: Long, signIn: Long) {
        val top = topLevel(xid) ?: return
        val windows = LinkedHashSet<Long>()
        collect(top, windows, 0)
        val own = owning
        val first = owned.isEmpty() && own
        if (own) {
            for (w in windows) if (owned.add(w)) xi.XISelectEvents(display, NativeLong(w), touchMask, 1)
            owned.retainAll(windows)
        } else {
            for (w in owned) xi.XISelectEvents(display, NativeLong(w), noMask, 1)
            owned.clear()
        }
        grabSignIn(signIn)
        x.XFlush(display)
        if (first && owned.isNotEmpty()) DiagLog.i(TAG, "Touches of the window come as touch (${owned.size} X windows)") // l10n-ignore
    }

    /**
     * A passive grab of every touch that begins on the sign-in window [signIn] (its top level), whatever modifier is held; none when 0.
     * The window's grab ends with the window, which every sign-in creates anew, so a gone sign-in needs no ungrab (one on a window
     * already destroyed would be an X error).
     */
    private fun grabSignIn(signIn: Long) {
        val top = if (signIn != 0L) topLevel(signIn) ?: 0L else 0L
        if (top == grabbed) return
        grabbed = top
        if (top == 0L) return
        val modifiers = Memory(GRAB_MODIFIERS_SIZE).apply {
            setInt(0, XI_ANY_MODIFIER)
            setInt(4, 0)
        }
        val failed = xi.XIGrabTouchBegin(display, XI_ALL_MASTER_DEVICES, NativeLong(top), 0, touchMask, 1, modifiers)
        DiagLog.i(TAG, "Sign-in window 0x${top.toString(16)}: its touches " + // l10n-ignore
            if (failed == 0) "are grabbed" else "cannot be grabbed (status ${modifiers.getInt(4)})") // l10n-ignore
    }

    private fun topLevel(xid: Long): Long? {
        var w = xid
        repeat(MAX_DEPTH) {
            val root = NativeLongByReference()
            val parent = NativeLongByReference()
            val children = PointerByReference()
            val count = IntByReference()
            if (x.XQueryTree(display, NativeLong(w), root, parent, children, count) == 0) return null
            children.value?.let(x::XFree)
            val up = parent.value.toLong()
            if (up == 0L || up == root.value.toLong()) return w
            w = up
        }
        return w
    }

    private fun collect(w: Long, out: MutableSet<Long>, depth: Int) {
        if (!out.add(w) || depth >= MAX_DEPTH) return
        val root = NativeLongByReference()
        val parent = NativeLongByReference()
        val children = PointerByReference()
        val count = IntByReference()
        if (x.XQueryTree(display, NativeLong(w), root, parent, children, count) == 0) return
        val list = children.value ?: return
        try {
            for (i in 0 until count.value) collect(list.getNativeLong(i.toLong() * Native.LONG_SIZE).toLong(), out, depth + 1)
        } finally {
            x.XFree(list)
        }
    }

    @Suppress("FunctionName")
    internal interface Xlib : Library {
        fun XOpenDisplay(name: String?): Pointer?
        fun XCloseDisplay(display: Pointer): Int
        fun XQueryExtension(display: Pointer, name: String, opcode: IntByReference, event: IntByReference, error: IntByReference): Int
        fun XQueryTree(display: Pointer, window: NativeLong, root: NativeLongByReference, parent: NativeLongByReference,
                       children: PointerByReference, count: IntByReference): Int
        fun XFree(data: Pointer): Int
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
        fun XIGrabTouchBegin(display: Pointer, device: Int, window: NativeLong, ownerEvents: Int, mask: Pointer, modifierCount: Int,
                             modifiers: Pointer): Int
        fun XIAllowTouchEvents(display: Pointer, device: Int, touch: Int, window: NativeLong, mode: Int): Int
    }

    internal interface LibC : Library {
        fun poll(fds: Pointer, count: NativeLong, timeout: Int): Int
    }

    companion object {
        private const val TAG = "Input"

        /**
         * A watch on the X display's touches, or null where X has no touch events for clients (before XInput 2.2) or cannot be reached;
         * [owning] takes the window's touches over (only where DELOS can hand them to Compose).
         */
        fun start(owning: Boolean, onTouch: (XTouch) -> Unit): X11TouchScreen? = runCatching { open(owning, onTouch) }
            .onFailure { DiagLog.w(TAG, "No touch events from X: ${it.message}") } // l10n-ignore
            .getOrNull()

        private fun open(owning: Boolean, onTouch: (XTouch) -> Unit): X11TouchScreen? {
            // The event layouts below are those of 64-bit Linux, the only one DELOS for Linux is built for
            if (Native.LONG_SIZE != 8 || Native.POINTER_SIZE != 8) return unavailable("not a 64-bit system")
            val x = Native.load("X11", Xlib::class.java)
            val xi = runCatching { Native.load("Xi", Xi::class.java) }.getOrElse { Native.load("libXi.so.6", Xi::class.java) }
            val display = x.XOpenDisplay(null) ?: return unavailable("the X display cannot be opened")
            try {
                val opcode = IntByReference()
                if (x.XQueryExtension(display, "XInputExtension", opcode, IntByReference(), IntByReference()) == 0) {
                    x.XCloseDisplay(display)
                    return unavailable("X has no XInput extension")
                }
                val major = IntByReference(2)
                val minor = IntByReference(2)
                if (xi.XIQueryVersion(display, major, minor) != 0 || major.value < 2 || (major.value == 2 && minor.value < 2)) {
                    x.XCloseDisplay(display)
                    return unavailable("X has XInput ${major.value}.${minor.value}, touches need 2.2")
                }
                DiagLog.i(TAG, "X touch events: XInput ${major.value}.${minor.value}${if (owning) ", the window's touches as touch" else ""}") // l10n-ignore
                return X11TouchScreen(x, xi, display, opcode.value, owning, onTouch)
            } catch (failure: Throwable) {
                x.XCloseDisplay(display)
                throw failure
            }
        }

        private fun unavailable(reason: String): X11TouchScreen? {
            DiagLog.w(TAG, "No touch events from X: $reason") // l10n-ignore
            return null
        }

        /** An XIEventMask { int deviceid; int mask_len; unsigned char *mask; } for [types] of [device]; the mask lives with it. */
        private fun eventMask(device: Int, vararg types: Int): Memory {
            val bits = Memory(MASK_LEN.toLong()).apply { clear() }
            for (type in types) {
                val byte = (type shr 3).toLong()
                bits.setByte(byte, (bits.getByte(byte).toInt() or (1 shl (type and 7))).toByte())
            }
            return MaskMemory(bits).apply {
                setInt(0, device)
                setInt(4, MASK_LEN)
                setPointer(8, bits)
            }
        }

        /** The mask struct, holding its bits so they live as long as it does. */
        private class MaskMemory(@Suppress("unused") val bits: Memory) : Memory(16)

        private fun clock() = System.nanoTime() / 1_000_000

        private const val XI_ALL_MASTER_DEVICES = 1
        private const val XI_TOUCH_BEGIN = 18
        private const val XI_TOUCH_UPDATE = 19
        private const val XI_TOUCH_END = 20
        /** XIAllowTouchEvents' XIAcceptTouch: the grabbing client owns the touch, no other listener gets it. */
        private const val XI_ACCEPT_TOUCH = 6
        /** XIAnyModifier (1U << 31): a grab whatever modifier keys are held. */
        private const val XI_ANY_MODIFIER = Int.MIN_VALUE
        /** XIGrabModifiers: int modifiers, int status. */
        private const val GRAB_MODIFIERS_SIZE = 8L
        /** XIMaskLen(XI_TouchEnd): the mask's bytes up to the last event type selected. */
        private const val MASK_LEN = (XI_TOUCH_END shr 3) + 1
        private const val GENERIC_EVENT = 35

        /** XEvent is a union of 24 longs. */
        private const val XEVENT_SIZE = 24L * 8
        /** XGenericEventCookie: int type, unsigned long serial, Bool send_event, Display *display, int extension, int evtype, unsigned int cookie, void *data. */
        private const val COOKIE_EXTENSION = 32L
        private const val COOKIE_EVTYPE = 36L
        private const val COOKIE_DATA = 48L
        /** XIDeviceEvent (and XIRawEvent up to detail): the header, Time time, int deviceid, sourceid, detail, Window root, event, child, double root_x, root_y. */
        private const val EVENT_TIME = 40L
        private const val EVENT_DEVICE = 48L
        private const val EVENT_SOURCE = 52L
        private const val EVENT_DETAIL = 56L
        private const val EVENT_WINDOW = 72L
        private const val EVENT_ROOT_X = 88L
        private const val EVENT_ROOT_Y = 96L

        /** struct pollfd { int fd; short events; short revents; } */
        private const val POLLFD_SIZE = 8L
        private const val POLLIN: Short = 1
        /** How long the watch sleeps between looks at its running flag while X sends nothing. */
        private const val POLL_MS = 250
        /** How often the window's X windows are looked at again (AWT may add one, e.g. after a full-screen switch). */
        private const val RESCAN_MS = 2_000L
        private const val MAX_DEPTH = 16
        /** How many of the first X touch events go to the diagnostic log. */
        private const val LOG_LINES = 12
    }
}

/**
 * The touches X gives DELOS's window, as the pointer lists Compose takes ([ComposeTouch]): every event lists all fingers on the window
 * with their positions (stage pixels of the scene), a finger lifting is listed once more as no longer pressed. One per window, on
 * its event thread.
 */
internal class TouchSequences {
    enum class Kind { PRESS, MOVE, RELEASE }

    data class Finger(val id: Long, val x: Float, val y: Float, val pressed: Boolean)

    data class Event(val kind: Kind, val fingers: List<Finger>)

    private val down = LinkedHashMap<Long, Finger>()

    fun began(id: Long, x: Float, y: Float): Event {
        down[id] = Finger(id, x, y, true)
        return Event(Kind.PRESS, down.values.toList())
    }

    /** A finger moved; null for a finger not down or one that did not move. */
    fun moved(id: Long, x: Float, y: Float): Event? {
        val before = down[id] ?: return null
        if (before.x == x && before.y == y) return null
        down[id] = Finger(id, x, y, true)
        return Event(Kind.MOVE, down.values.toList())
    }

    /** A finger lifted; null for a finger not down. */
    fun ended(id: Long, x: Float, y: Float): Event? {
        if (id !in down) return null
        down[id] = Finger(id, x, y, false)
        val event = Event(Kind.RELEASE, down.values.toList())
        down.remove(id)
        return event
    }
}

/**
 * X's event times (milliseconds of the X server's clock, wrapping at 2^32) on the clock of AWT's events, which Compose's gestures
 * measure with: one offset, set again when it drifts by more than a second, and never backwards.
 */
internal class TouchClock {
    private var offset: Long? = null
    private var last = Long.MIN_VALUE

    fun millis(serverTime: Long, now: Long): Long {
        val known = offset
        val time = if (known == null || abs(serverTime + known - now) > RESYNC_MS) {
            offset = now - serverTime
            now
        } else serverTime + known
        last = maxOf(last, time)
        return last
    }

    private companion object {
        const val RESYNC_MS = 1_000L
    }
}
