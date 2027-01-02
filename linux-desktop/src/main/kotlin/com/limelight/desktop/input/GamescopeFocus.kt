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

/**
 * Which value each gamescope root's STEAM_TOUCH_CLICK_MODE gets while DELOS is or is not the focused app ([step]). gamescope keeps one
 * touch mode for the whole compositor, the newest write of the property on any of its Xwayland roots (a root without it reads as 0,
 * Hover, so such a root is never written); Steam writes its own mode (1, a touch is a left click) on its root whenever the focus
 * changes, and only Passthrough ([PASSTHROUGH]) gives an app real touches. While DELOS has the focus every root holding another mode
 * gets Passthrough, and the mode it held is remembered; once DELOS loses the focus or ends, each root it set gets that mode back,
 * unless Steam wrote another one in between (that one stays).
 */
internal class TouchModeClaim(roots: Int) {
    private val set = BooleanArray(roots)
    private val previous = IntArray(roots)

    /** The writes for the roots' current modes ([ABSENT] where a root has none): per root the mode to write or [KEEP]. */
    fun step(focused: Boolean, current: IntArray): IntArray = IntArray(current.size) { i ->
        if (focused) {
            if (current[i] == PASSTHROUGH || current[i] == ABSENT) KEEP
            else {
                previous[i] = current[i]
                set[i] = true
                PASSTHROUGH
            }
        } else if (set[i]) {
            set[i] = false
            if (current[i] == PASSTHROUGH) previous[i] else KEEP
        } else KEEP
    }

    companion object {
        /** gamescope's TouchClickMode Passthrough: touches reach the focused app as touches. */
        const val PASSTHROUGH = 4
        const val ABSENT = -1
        const val KEEP = -2
    }
}

/**
 * Whether Steam's touch keyboard is open on one gamescope root ([open]): Steam's overlay window (the top-level window holding
 * STEAM_OVERLAY) holds STEAM_INPUT_FOCUS [TOUCH_KEYBOARD] while its keyboard types into the app beneath it (gamescope
 * `src/steamcompmgr.cpp`: "Steam's touch keyboard (mode 2) types into what is beneath it"; read on a Steam Deck in Game Mode,
 * 2026-12-21: 0 with the keyboard closed, 2 while open). The overlay window is looked for once and kept while the root still lists it; a
 * root without one is looked at again only every [SCAN_MS] (Steam restarting, the games' root that never has one).
 */
internal class SteamKeyboardRoot {
    private var overlay = 0L
    private var nextScan = 0L

    /** Whether the keyboard is open, given the root's top-level windows [children] at [nowMs], [isOverlay] and a window's [mode]. */
    fun open(children: LongArray, nowMs: Long, isOverlay: (Long) -> Boolean, mode: (Long) -> Long?): Boolean {
        if (overlay == 0L || overlay !in children) {
            overlay = 0L
            if (nowMs < nextScan) return false
            nextScan = nowMs + SCAN_MS
            overlay = children.firstOrNull(isOverlay) ?: return false
        }
        return mode(overlay) == TOUCH_KEYBOARD
    }

    companion object {
        /** STEAM_INPUT_FOCUS of Steam's touch keyboard. */
        const val TOUCH_KEYBOARD = 2L
        const val SCAN_MS = 2_000L
    }
}

/**
 * DELOS's focus in gamescope (Steam Deck Game Mode), read every [POLL_MS] from every local X root (the sockets in /tmp/.X11-unix):
 * DELOS has it while gamescope's GAMESCOPE_FOCUSED_APP is DELOS's Steam app id (SteamAppId); Steam's menus and overlay take it
 * (app 769). gamescope tells it on its first root alone, Steam's; where no root DELOS reaches tells it, there is no watch and the pads
 * count ([of]). gamescope still lets DELOS's SDL read the pads then, so [focused] decides whether pad input counts, and [onChange]
 * hears each change (on this class's thread). While DELOS has the focus, touches stay touches ([TouchModeClaim]): without that a
 * finger is a mouse there and no swipe or multi-finger gesture works. [close] gives the touch modes back. A watch that fails gives
 * them back too, and DELOS's focus is unknown again, as before it was read: the pads count. It also reads whether Steam's touch
 * keyboard is open ([steamKeyboard], [SteamKeyboardRoot]; gamescope's focused app is Steam's meanwhile, so DELOS's pads rest while
 * the keyboard is up).
 */
internal class GamescopeFocus internal constructor(
    private val x: Xlib,
    private val displays: List<Pointer>,
    private val appId: Long,
    private val onChange: (Boolean) -> Unit,
) : AutoCloseable {
    private val claim = TouchModeClaim(displays.size)
    private val roots = displays.map(x::XDefaultRootWindow)
    private val modeAtoms = displays.map { x.XInternAtom(it, "STEAM_TOUCH_CLICK_MODE", false) }
    private val focusAtoms = displays.map { x.XInternAtom(it, "GAMESCOPE_FOCUSED_APP", false) }
    private val overlayAtoms = displays.map { x.XInternAtom(it, "STEAM_OVERLAY", false) }
    private val inputFocusAtoms = displays.map { x.XInternAtom(it, "STEAM_INPUT_FOCUS", false) }
    private val keyboardRoots = List(displays.size) { SteamKeyboardRoot() }
    private val current = IntArray(displays.size)
    private val value = Memory(Native.LONG_SIZE.toLong())
    @Volatile private var running = true
    private val thread = Thread(::run, "DELOS gamescope focus").apply { isDaemon = true }

    /** Starts the watch's thread. */
    internal fun watch(): GamescopeFocus = apply { thread.start() }

    private fun run() {
        var failed = false
        try {
            while (running) {
                update(focused())
                keyboard(keyboardOpen())
                Thread.sleep(POLL_MS)
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (failure: Throwable) {
            failed = true
            DiagLog.w(TAG, "gamescope focus stopped: ${failure.message}; the pads count from now on") // l10n-ignore
        } finally {
            synchronized(this) {
                if (failed) {
                    // The last read focus stayed: one taken while Steam's menu was over DELOS ignored the pads for the rest of the
                    // session (DELOS-STREAM/DELOS-linux#49)
                    runCatching { claimTouch(false) }
                    if (!focused) {
                        focused = true
                        onChange(true)
                    }
                } else {
                    runCatching { update(false) }
                }
                keyboard(false)
                for (display in displays) x.XCloseDisplay(display)
            }
        }
    }

    @Synchronized
    private fun update(nowFocused: Boolean) {
        if (nowFocused != focused) {
            DiagLog.i(TAG, if (nowFocused) "DELOS has gamescope's focus: pads and touches are DELOS's" else "DELOS lost gamescope's focus to Steam: pads ignored, touch mode given back") // l10n-ignore
            focused = nowFocused
            onChange(nowFocused)
        }
        claimTouch(nowFocused)
    }

    /** Each root's touch mode as [TouchModeClaim] wants it while DELOS has the focus ([delos]) or not. */
    private fun claimTouch(delos: Boolean) {
        for (i in displays.indices) current[i] = read(i, roots[i], modeAtoms[i])?.toInt() ?: TouchModeClaim.ABSENT
        val writes = claim.step(delos, current)
        for (i in displays.indices) {
            val write = writes[i]
            if (write == TouchModeClaim.KEEP) continue
            value.setNativeLong(0, NativeLong(write.toLong()))
            x.XChangeProperty(displays[i], roots[i], modeAtoms[i], XA_CARDINAL, 32, PROP_MODE_REPLACE, value, 1)
            x.XFlush(displays[i])
        }
    }

    private fun focused(): Boolean = displays.indices.any { read(it, roots[it], focusAtoms[it]) == appId }

    private fun keyboard(open: Boolean) {
        if (open == steamKeyboard) return
        DiagLog.i(TAG, if (open) "Steam's keyboard opened: typed characters reach the PC as text" else "Steam's keyboard closed: keys go by their place") // l10n-ignore
        steamKeyboard = open
    }

    private fun keyboardOpen(): Boolean {
        val now = System.nanoTime() / 1_000_000
        var open = false
        for (i in displays.indices) {
            val children = children(i) ?: continue
            if (keyboardRoots[i].open(children, now, { read(i, NativeLong(it), overlayAtoms[i]) != null },
                    { read(i, NativeLong(it), inputFocusAtoms[i]) })) open = true
        }
        return open
    }

    /** The top-level windows of root [i]; null when X lists none. */
    private fun children(i: Int): LongArray? {
        val root = NativeLongByReference()
        val parent = NativeLongByReference()
        val list = PointerByReference()
        val count = IntByReference()
        if (x.XQueryTree(displays[i], roots[i], root, parent, list, count) == 0) return null
        val pointer = list.value ?: return null
        try {
            return LongArray(count.value) { pointer.getNativeLong(it.toLong() * Native.LONG_SIZE).toLong() }
        } finally {
            x.XFree(pointer)
        }
    }

    /** Whether a root tells the focused app at all: gamescope keeps the property, without a value, while no app is focused. */
    private fun told(): Boolean = displays.indices.any { i ->
        val type = NativeLongByReference()
        val data = PointerByReference()
        val status = x.XGetWindowProperty(displays[i], roots[i], focusAtoms[i], NativeLong(0), NativeLong(1), false, XA_CARDINAL, type,
            IntByReference(), NativeLongByReference(), NativeLongByReference(), data)
        data.value?.let(x::XFree)
        status == 0 && type.value.toLong() != 0L
    }

    /** The first CARDINAL of [atom] on [window] of root [i], unsigned; null when the window has none. */
    private fun read(i: Int, window: NativeLong, atom: NativeLong): Long? {
        val type = NativeLongByReference()
        val format = IntByReference()
        val items = NativeLongByReference()
        val after = NativeLongByReference()
        val data = PointerByReference()
        if (x.XGetWindowProperty(displays[i], window, atom, NativeLong(0), NativeLong(1), false, XA_CARDINAL, type, format, items,
                after, data) != 0) return null
        val pointer = data.value ?: return null
        try {
            if (format.value != 32 || items.value.toLong() < 1) return null
            return pointer.getNativeLong(0).toLong() and 0xFFFF_FFFFL
        } finally {
            x.XFree(pointer)
        }
    }

    override fun close() {
        running = false
        thread.interrupt()
        thread.join(STOP_MS)
    }

    @Suppress("FunctionName")
    internal interface Xlib : Library {
        fun XOpenDisplay(name: String?): Pointer?
        fun XCloseDisplay(display: Pointer): Int
        fun XDefaultRootWindow(display: Pointer): NativeLong
        fun XInternAtom(display: Pointer, name: String, onlyIfExists: Boolean): NativeLong
        fun XGetWindowProperty(display: Pointer, window: NativeLong, property: NativeLong, offset: NativeLong, length: NativeLong,
            delete: Boolean, type: NativeLong, actualType: NativeLongByReference, actualFormat: IntByReference,
            items: NativeLongByReference, bytesAfter: NativeLongByReference, data: PointerByReference): Int
        fun XChangeProperty(display: Pointer, window: NativeLong, property: NativeLong, type: NativeLong, format: Int, mode: Int,
            data: Pointer, count: Int): Int
        fun XFree(data: Pointer): Int
        fun XFlush(display: Pointer): Int
        fun XQueryTree(display: Pointer, window: NativeLong, root: NativeLongByReference, parent: NativeLongByReference,
            children: PointerByReference, count: IntByReference): Int
    }

    companion object {
        private const val TAG = "Input"
        private const val POLL_MS = 100L
        private const val STOP_MS = 1000L

        /** Whether DELOS has gamescope's focus; always outside gamescope or before it is known. Any thread. */
        @Volatile var focused = true
            private set

        /**
         * Whether Steam's touch keyboard (Steam + X) is open over DELOS now: its characters then reach the PC as text
         * ([LinuxKeyTranslator]); false outside gamescope or when it is not known. Any thread.
         */
        @Volatile var steamKeyboard = false
            private set
        private val XA_CARDINAL = NativeLong(6)
        private const val PROP_MODE_REPLACE = 0

        /**
         * The X displays to look at: [sockets]' names in /tmp/.X11-unix, and always :0, gamescope's first root. The Flatpak's sandbox
         * lists only its own display there, the games' one; it shares the network, so :0 answers on its abstract socket all the same.
         */
        internal fun displayNames(sockets: List<String>): List<String> =
            (sockets.mapNotNull { Regex("X(\\d+)").matchEntire(it)?.groupValues?.get(1) } + "0").distinct().sorted().map { ":$it" }

        /** The watch of [displays]; null, with every display closed, when none of them tells gamescope's focused app. */
        internal fun of(x: Xlib, displays: List<Pointer>, appId: Long, onChange: (Boolean) -> Unit): GamescopeFocus? {
            if (displays.isEmpty()) return unavailable("no X root")
            val focus = GamescopeFocus(x, displays, appId, onChange)
            if (focus.told()) return focus
            for (display in displays) x.XCloseDisplay(display)
            return unavailable("none of ${displays.size} X roots tells the focused app; the pads count")
        }

        /** Starts in a gamescope session that Steam launched DELOS in (SteamAppId); null elsewhere or without an X root. */
        fun start(gamescope: Boolean, steamAppId: String?, onChange: (Boolean) -> Unit): GamescopeFocus? {
            if (!gamescope) return null
            val appId = steamAppId?.toLongOrNull()?.takeIf { it > 0 } ?: return unavailable("no SteamAppId")
            return runCatching {
                val x = Native.load("X11", Xlib::class.java)
                val displays = displayNames(File("/tmp/.X11-unix").list().orEmpty().asList()).mapNotNull(x::XOpenDisplay)
                val focus = of(x, displays, appId, onChange) ?: return null
                DiagLog.i(TAG, "gamescope focus: ${displays.size} X roots") // l10n-ignore
                focus.watch()
            }.onFailure { DiagLog.w(TAG, "gamescope focus unavailable: ${it.message}") }.getOrNull() // l10n-ignore
        }

        private fun unavailable(reason: String): GamescopeFocus? {
            DiagLog.w(TAG, "gamescope focus unavailable: $reason") // l10n-ignore
            return null
        }
    }
}
