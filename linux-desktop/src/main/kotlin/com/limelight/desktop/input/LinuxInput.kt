// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import com.limelight.desktop.LinuxPsSignIn
import com.limelight.desktop.LinuxShell
import com.limelight.diag.DiagLog
import com.limelight.shell.VolumeHud
import com.limelight.desktop.streaming.PadMenuButtons
import com.limelight.shell.ui.HoldPace
import com.limelight.shell.ui.WheelTouch
import com.limelight.shell.platform.InputDevice
import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.MotionEvent
import com.limelight.shell.platform.ShellAwtKeyEvent
import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.platform.SystemClock
import java.awt.AWTEvent
import java.awt.Component
import java.awt.EventQueue
import java.awt.KeyEventDispatcher
import java.awt.KeyboardFocusManager
import java.awt.Toolkit
import java.awt.Window
import java.awt.event.AWTEventListener
import java.awt.event.InputEvent
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import java.awt.event.KeyEvent as AwtKeyEvent

/**
 * The window's keyboard, mouse and game controllers as the shell's input, the way Android delivers them to ShellActivity: every key and
 * pad button becomes a platform [KeyEvent] with Android's key code and goes through [LinuxShell.dispatchKey] (the global buttons, a
 * keyboard's keys as pad buttons) before the focused element gets it as a Compose key event that carries it ([ShellAwtKeyEvent]); a
 * B (or Escape) nothing took goes back ([LinuxShell.back]), as Android's fallback BACK key does. The controllers come from SDL
 * ([SdlController], [PadInput]) and fill the platform's [InputDevice] list. X makes pointer events of a touch screen's touches for AWT;
 * DELOS takes its window's touches from X as touches instead ([X11TouchScreen]) and hands them to Compose as fingers ([ComposeTouch]),
 * so a finger taps, swipes and flings and the input kind is touch, as on Android.
 */
class LinuxInput(private val window: Window, private val shell: LinuxShell) : AutoCloseable {
    private val keyboard = KeyEventDispatcher(::onAwtKey)
    private val mouse = AWTEventListener(::onAwtMouse)
    private val pads = PadInput()
    /** The pads' gyroscope and accelerometer to the PC (pad thread). */
    private val motion = PadMotion(SdlController::sendMotion)
    /** The interface haptics' controllers (the shell's cues), looked at again whenever a pad comes or goes (pad thread). */
    private val cuePads = LinuxCuePads()
    @Volatile private var running = true
    private var padThread: Thread? = null
    private var touches: X11TouchScreen? = null
    /** gamescope's focus: Steam's menus over DELOS take the pads, and while DELOS has it a finger stays a finger. */
    private var gamescopeFocus: GamescopeFocus? = null
    private var composeTouch: ComposeTouch? = null
    private val sequences = TouchSequences()
    private val touchClock = TouchClock()
    private val pointerMoves = PointerMoves()
    private val shadow = TouchShadow()
    private var shadowQueue: ShadowQueue? = null
    private var shadowsLogged = 0
    /**
     * gamescope's Game Mode: the Steam Deck's trackpads drive DELOS's own pointer through the window's Compose scene (null: not in
     * gamescope, or Compose has no route into its scene), drawn by [TrackpadCursor]. Steam's own mouse from the same fingers is dropped.
     */
    @Volatile private var trackpadScene: ComposeTouch? = null
    private val trackpadPointer = TrackpadPointer()
    /** Desktop Mode with DELOS started by Steam: the trackpads are the desktop's mouse while DELOS has the focus ([DesktopTrackpadMouse]). */
    @Volatile private var desktopMouse: DesktopTrackpadMouse? = null
    /** The window shows, moves or changes size: its X windows may be new, their touches are taken over again. */
    private val windowChanged = object : java.awt.event.ComponentAdapter() {
        override fun componentShown(event: java.awt.event.ComponentEvent) = watchWindow()
        override fun componentResized(event: java.awt.event.ComponentEvent) = watchWindow()
    }
    private val windowOpened = object : java.awt.event.WindowAdapter() {
        override fun windowOpened(event: java.awt.event.WindowEvent) = watchWindow()
        override fun windowActivated(event: java.awt.event.WindowEvent) = watchWindow()
    }
    /**
     * The window lost or gained the focus: an in-process stream lets go of every key and button the PC holds when it loses it, and
     * smart clipboard sync takes the PC's clipboard then and sends this computer's when it comes back (handleFocusChange). Each
     * change is logged. In gamescope AWT's focus says nothing: a Java window there can lose it to another window of DELOS (the HDR
     * probe's, made at start) and never get it back, while Steam's menus over DELOS leave it alone. There gamescope's own focus
     * ([GamescopeFocus]) decides, and the window takes AWT's focus back when no HDR stream window has it.
     */
    private val focus = object : java.awt.event.WindowAdapter() {
        override fun windowLostFocus(event: java.awt.event.WindowEvent) {
            DiagLog.i("Window", "Focus lost (to ${event.oppositeWindow?.javaClass?.simpleName ?: "another app"})") // l10n-ignore
            // A held direction's release goes elsewhere (ShellActivity.android.kt:445)
            HoldPace.release()
            if (inGamescope) {
                // Sony's sign-in window (LinuxPsSignIn) has the focus while it shows: taking it back made the two windows hand it
                // to each other every few milliseconds (DELOS-linux#37)
                if (shell.streams.active?.hdrStreamWindow == null && !LinuxPsSignIn.showing) {
                    EventQueue.invokeLater { if (!LinuxPsSignIn.showing) { window.toFront(); window.requestFocus() } }
                }
                return
            }
            shell.streams.active?.handleFocusChange(false)
        }

        override fun windowGainedFocus(event: java.awt.event.WindowEvent) {
            DiagLog.i("Window", "Focus gained") // l10n-ignore
            if (!inGamescope) shell.streams.active?.handleFocusChange(true)
        }
    }

    /**
     * gamescope's focus changed (Steam's menu opened over DELOS or closed): the stream follows it as a window's focus. Steam's menus
     * over a console stream for longer than [STEAM_PARK_MS] put DELOS in the background ([LinuxStreams.background]); the focus
     * coming back returns into a parked console stream ([LinuxShell.resumeParkedConsole]).
     */
    private fun gamescopeFocusChanged(focused: Boolean) = EventQueue.invokeLater {
        if (!focused) HoldPace.release()
        shell.streams.active?.handleFocusChange(focused)
        if (focused) { steamPark.stop(); shell.resumeParkedConsole() } else steamPark.restart()
    }

    /** Steam's menus have stayed over DELOS: a console stream is parked as on Android when DELOS goes to the background. */
    private val steamPark = javax.swing.Timer(STEAM_PARK_MS.toInt()) { shell.streams.background() }.apply { isRepeats = false }

    /**
     * The window is minimised: a console stream is parked (Android: DelosStreamActivity.onPause's parkOnStop, #121); shown again, it
     * returns into the parked stream.
     */
    private val minimised = object : java.awt.event.WindowAdapter() {
        override fun windowIconified(event: java.awt.event.WindowEvent) = shell.streams.background()
        override fun windowDeiconified(event: java.awt.event.WindowEvent) = shell.resumeParkedConsole()
    }

    /** gamescope runs this session (Steam Deck Game Mode): DELOS is the app on screen unless Steam's menus take the focus. */
    private val inGamescope = com.limelight.desktop.nativeapi.NativeHdrPresentation.gamescope

    /** A pad's press Steam's desktop layout also sends as a keyboard key: taken once ([PadKeyEcho]). UI thread. */
    private val padKeyEcho = PadKeyEcho()

    /** Keys held down (Android key code to the time it went down), for the repeat count of AWT's auto-repeat. */
    private val keysDown = HashMap<Int, Long>()
    private val keyRepeats = HashMap<Int, Int>()
    /** A B (Android's BACK fallback) went down and nothing took it: its release goes back. Per device. */
    private val backPending = HashSet<Int>()

    /** What the diagnostic log was told of the controllers (pad thread): how many of their first changes, which unmapped buttons. */
    private var padLines = 0
    private val unmappedLogged = HashSet<Long>()

    /** Tells the diagnostic log when the controllers' loop or the window's thread stands still, and when it runs again. */
    private val watchdog = InputWatchdog { padThread }

    /** Where the pads' keys went last ([notePadRoute]). Window thread. */
    private var padRoute: PadRoute? = null

    fun start() {
        com.limelight.shell.ui.DesktopCuePads.pads = cuePads
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(keyboard)
        shell.streams.windowKey = ::hdrWindowKey
        shell.streams.windowText = { text -> shell.streams.active?.input?.onText(text) }
        shell.streams.window = window
        Toolkit.getDefaultToolkit().addAWTEventListener(mouse,
            AWTEvent.MOUSE_EVENT_MASK or AWTEvent.MOUSE_MOTION_EVENT_MASK or AWTEvent.MOUSE_WHEEL_EVENT_MASK)
        window.addWindowFocusListener(focus)
        window.addWindowListener(minimised)
        if (InputDevice.getDevice(TOUCHSCREEN_ID) != null && Toolkit.getDefaultToolkit().javaClass.name == X_TOOLKIT) {
            // The window's touches become DELOS's only where Compose can take them; else X keeps making pointer events of them
            composeTouch = (window as? androidx.compose.ui.awt.ComposeWindow)?.let(ComposeTouch::of)
            touches = if (composeTouch == null) null
            else X11TouchScreen.start(owning = true) { touch ->
                // Known at once on X's thread: the pointer events X makes of this finger may reach the window before the touch does
                shadow.touched(touch, uptime())
                EventQueue.invokeLater { onTouch(touch) }
            }
            if (touches != null) {
                window.addComponentListener(windowChanged)
                window.addWindowListener(windowOpened)
                shadowQueue = ShadowQueue().also(Toolkit.getDefaultToolkit().systemEventQueue::push)
                watchWindow()
                // The sign-in window's touches are taken as touches too (onTouch hands them to its page)
                LinuxPsSignIn.touchWindow = { xid -> touches?.signInWindow = xid }
            }
        }
        if (inGamescope) {
            trackpadScene = (window as? androidx.compose.ui.awt.ComposeWindow)?.let(ComposeTouch::of)
            if (trackpadScene != null && shadowQueue == null) shadowQueue = ShadowQueue().also(Toolkit.getDefaultToolkit().systemEventQueue::push)
        } else if (System.getenv("SteamAppId")?.toLongOrNull()?.let { it > 0 } == true && Toolkit.getDefaultToolkit().javaClass.name == X_TOOLKIT) {
            desktopMouse = (window as? androidx.compose.ui.awt.ComposeWindow)?.let(DesktopTrackpadMouse::start)
        }
        gamescopeFocus = GamescopeFocus.start(inGamescope, System.getenv("SteamAppId"), ::gamescopeFocusChanged)
        // The glass light follows the Steam Deck's tilt (DeckGravity, read on the pad thread)
        com.limelight.shell.ui.DesktopTilt.gravity = DeckGravity
        padThread = Thread(::pollPads, "DELOS controllers").apply { isDaemon = true; start() }
        watchdog.start()
    }

    override fun close() {
        running = false
        // The controllers' loop stops now: no stall to report
        watchdog.close()
        if (com.limelight.shell.ui.DesktopCuePads.pads === cuePads) com.limelight.shell.ui.DesktopCuePads.pads = null
        // SDL is shut down on the pad thread (finally in pollPads) before the process exits: a pad thread still inside SDL
        // while the JVM unloads ended every exit with "pure virtual method called" and SIGABRT (a crash report on KDE)
        padThread?.takeIf { it !== Thread.currentThread() }?.join(PAD_STOP_MS)
        if (touches != null) LinuxPsSignIn.touchWindow = null
        touches?.close()
        gamescopeFocus?.close()
        desktopMouse?.release()
        shadowQueue?.remove()
        window.removeComponentListener(windowChanged)
        window.removeWindowListener(windowOpened)
        KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(keyboard)
        shell.streams.windowKey = null
        shell.streams.window = null
        Toolkit.getDefaultToolkit().removeAWTEventListener(mouse)
        window.removeWindowFocusListener(focus)
        window.removeWindowListener(minimised)
        steamPark.stop()
    }

    private fun onAwtKey(event: AwtKeyEvent): Boolean {
        // Our own events, typed characters (text input) and other windows' keys pass as they are
        if (event is ShellAwtKeyEvent || event.id == AwtKeyEvent.KEY_TYPED) return false
        if (KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow !== window) return false
        // A key AWT has no code for (the volume keys) is known by its X key code
        val keyCode = ShellKeyMap.fromAwt(event.keyCode, event.keyLocation).takeIf { it != ShellKeys.KEYCODE_UNKNOWN }
            ?: ShellKeyMap.fromXKeyCode(LinuxKeyTranslator.xKeyCode(event))
        return dispatchKey(event, keyCode)
    }

    /**
     * A key of the HDR stream window ([com.limelight.desktop.streaming.HdrStreamWindow]), which has the focus while it shows: it takes
     * this window's way (the volume dial, the stream's menu, its combos, the PC). UI thread.
     */
    private fun hdrWindowKey(key: SdlKeys.AwtKey, down: Boolean, modifiersEx: Int) {
        dispatchKey(AwtKeyEvent(window, if (down) AwtKeyEvent.KEY_PRESSED else AwtKeyEvent.KEY_RELEASED, System.currentTimeMillis(),
            modifiersEx, key.code, AwtKeyEvent.CHAR_UNDEFINED, key.location), key.keyCode ?: ShellKeyMap.fromAwt(key.code, key.location))
    }

    /** [event] as Android's key [keyCode] through the window's way. */
    private fun dispatchKey(event: AwtKeyEvent, keyCode: Int): Boolean {
        val down = event.id == AwtKeyEvent.KEY_PRESSED
        val now = SystemClock.uptimeMillis()
        if (!padKeyEcho.pass(PadKeyEcho.Source.KEYBOARD, keyCode, down, now)) return true
        val repeat: Int
        val downTime: Long
        if (down) {
            val first = keysDown.putIfAbsent(keyCode, now)
            downTime = first ?: now
            repeat = if (first == null) 0 else (keyRepeats[keyCode] ?: 0) + 1
            keyRepeats[keyCode] = repeat
        } else {
            downTime = keysDown.remove(keyCode) ?: now
            keyRepeats.remove(keyCode)
            repeat = 0
        }
        val platform = KeyEvent(downTime, now, if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, keyCode, repeat,
            metaState(event.modifiersEx), KEYBOARD_ID, source = InputDevice.SOURCE_KEYBOARD)
        // The volume dial first, before the stream, its menu and the shell, as Android's windows hand it their keys (VolumeHud)
        if (VolumeHud.dispatch(shell.streams.active ?: shell.context, platform)) return true
        // An in-process stream takes every key (its menu, its combos, the PC); F11 stays the window's full-screen key
        shell.streams.active?.let { stream -> return event.keyCode != AwtKeyEvent.VK_F11 && stream.input.onKeyboard(platform, event) }
        val forward = shell.dispatchKey(platform, typing()) ?: return true
        deliver(forward, event)
        return true
    }

    /**
     * Hands [event] to the focused element as a Compose key event. A key the shell did not change keeps AWT's own fields (its
     * character, location and modifiers); a key it turned into a pad button, and a pad's own button, is the Compose key of that button.
     * Whether DELOS has the focus is [focused]'s answer, the one the pads' keys passed: in gamescope AWT's focus says nothing, and a
     * window AWT took for unfocused there dropped every key of the shell (DELOS-STREAM/DELOS-linux#49). Returns whether an element got it.
     */
    private fun deliver(event: KeyEvent, original: AwtKeyEvent?): Boolean {
        val owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner
        val target: Component = keyTarget(owner, focused(), window.mostRecentFocusOwner) ?: return false
        // The window has the focus back but AWT gave it to none of its components (a full-screen switch on KWin): the last one takes it again
        if (target !== owner) target.requestFocusInWindow()
        val down = event.action == KeyEvent.ACTION_DOWN
        val unchanged = original != null && ShellKeyMap.fromAwt(original.keyCode, original.keyLocation) == event.keyCode
        val awt = if (unchanged) ShellAwtKeyEvent(target, original!!.id, original.`when`, original.modifiersEx, original.keyCode,
            original.keyChar, original.keyLocation, event)
        else {
            val (code, location) = ShellKeyMap.composeKey(event.keyCode)?.let(ShellKeyMap::awtCode)
                ?: (AwtKeyEvent.VK_UNDEFINED to AwtKeyEvent.KEY_LOCATION_UNKNOWN)
            ShellAwtKeyEvent(target, if (down) AwtKeyEvent.KEY_PRESSED else AwtKeyEvent.KEY_RELEASED, System.currentTimeMillis(),
                original?.modifiersEx ?: 0, code, AwtKeyEvent.CHAR_UNDEFINED, location, event)
        }
        target.dispatchEvent(awt)
        if (event.keyCode != ShellKeys.KEYCODE_BUTTON_B && event.keyCode != ShellKeys.KEYCODE_BACK) return true
        if (down) {
            if (event.repeatCount == 0 && !awt.isConsumed) backPending += event.deviceId
            else if (awt.isConsumed) backPending -= event.deviceId
        } else if (backPending.remove(event.deviceId) && !awt.isConsumed && !event.isCanceled) {
            shell.systemBack()
        }
        return true
    }

    /** Whether a text field has the keyboard: Compose for Desktop takes text input (an input method) only then. */
    private fun typing(): Boolean = KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner?.inputMethodRequests != null

    private fun onAwtMouse(event: AWTEvent) {
        if (event !is MouseEvent || (event.source as? Component)?.let(javax.swing.SwingUtilities::getWindowAncestor) !== window) return
        // The mouse's back button is Back, as on Android (a stream gives every button to the PC)
        if (event.id == MouseEvent.MOUSE_RELEASED && event.button == MOUSE_BACK_BUTTON && shell.streams.active == null) {
            shell.systemBack()
            return
        }
        val action = when {
            event is MouseWheelEvent -> MotionEvent.ACTION_SCROLL
            event.id == MouseEvent.MOUSE_PRESSED -> MotionEvent.ACTION_DOWN
            event.id == MouseEvent.MOUSE_MOVED -> MotionEvent.ACTION_HOVER_MOVE
            event.id == MouseEvent.MOUSE_DRAGGED -> MotionEvent.ACTION_MOVE
            else -> return
        }
        if (action == MotionEvent.ACTION_HOVER_MOVE && !pointerMoves.moved(event.xOnScreen, event.yOnScreen)) return
        // A finger's touches never come here: DELOS's window takes them from X as touches (onTouch)
        shell.pointer(MotionEvent(action, InputDevice.SOURCE_MOUSE, MOUSE_ID, toolTypes = intArrayOf(MotionEvent.TOOL_TYPE_MOUSE)),
            touch = action == MotionEvent.ACTION_DOWN)
    }

    /** Tells the touch watch which X window is DELOS's (AWT's, once the window exists on the display). */
    private fun watchWindow() {
        val watch = touches ?: return
        if (!window.isDisplayable) return
        runCatching { com.sun.jna.Native.getWindowID(window) }.getOrNull()?.takeIf { it != 0L }?.let(watch::watchWindow)
    }

    /**
     * A finger on DELOS's window, as X gave it ([X11TouchScreen]): the input kind hears it first (Android's ShellActivity sees a touch
     * before its views), then Compose gets it as a touch pointer. A touch Compose cannot take any more gives the window's touches back
     * to X's pointer emulation.
     */
    private fun onTouch(touch: XTouch) {
        // Sony's sign-in window (LinuxPsSignIn) has the fingers while it shows; the shell behind it gets none
        if (LinuxPsSignIn.touch(touch)) return
        val compose = composeTouch ?: return
        val position = compose.position(touch.rootX, touch.rootY) ?: return
        val id = TOUCH_POINTER_BASE + (touch.id.toLong() and 0xFFFF_FFFFL)
        val event = when (touch.kind) {
            XTouch.BEGIN -> sequences.began(id, position.x, position.y)
            XTouch.UPDATE -> sequences.moved(id, position.x, position.y)
            else -> sequences.ended(id, position.x, position.y)
        } ?: return
        val action = when (event.kind) {
            TouchSequences.Kind.PRESS -> MotionEvent.ACTION_DOWN
            TouchSequences.Kind.MOVE -> MotionEvent.ACTION_MOVE
            TouchSequences.Kind.RELEASE -> MotionEvent.ACTION_UP
        }
        shell.pointer(fingerEvent(action), touch = action == MotionEvent.ACTION_DOWN)
        try {
            compose.send(event, touchClock.millis(touch.time, System.currentTimeMillis()))
        } catch (failure: Exception) {
            DiagLog.e("Input", "Compose refused a touch; touches go back to the pointer", failure) // l10n-ignore
            composeTouch = null
            touches?.owning = false
        }
    }

    private fun fingerEvent(action: Int) =
        MotionEvent(action, InputDevice.SOURCE_TOUCHSCREEN, TOUCHSCREEN_ID, toolTypes = intArrayOf(MotionEvent.TOOL_TYPE_FINGER))

    private fun uptime() = System.nanoTime() / 1_000_000

    /**
     * The window's event queue, which drops the pointer events X makes of a finger ([TouchShadow]) before AWT, Compose and the input
     * kind see them: the finger reaches Compose as touch only. In Game Mode it also drops Steam's mouse, its buttons too, while a finger
     * is on a Steam Deck trackpad ([steamCopy]): DELOS's own trackpad pointer moves and clicks from the same finger. Every other event
     * passes as it is.
     */
    private inner class ShadowQueue : EventQueue() {
        override fun dispatchEvent(event: AWTEvent) {
            if (event is MouseEvent && fromWindow(event) && steamCopy()) return
            if (event is MouseEvent && event !is MouseWheelEvent && isShadow(event)) {
                if (shadowsLogged < SHADOW_LOG_LINES) {
                    shadowsLogged++
                    DiagLog.i("Input", "Pointer event of a finger dropped: ${event.paramString().substringBefore(',')} at ${event.xOnScreen},${event.yOnScreen}") // l10n-ignore
                }
                return
            }
            super.dispatchEvent(event)
        }

        private fun fromWindow(event: MouseEvent): Boolean {
            val source = event.source as? Component ?: return false
            return source === window || javax.swing.SwingUtilities.getWindowAncestor(source) === window
        }

        private fun isShadow(event: MouseEvent): Boolean {
            if (!fromWindow(event)) return false
            val source = event.source as Component
            val scale = source.graphicsConfiguration?.defaultTransform?.scaleX ?: 1.0
            return shadow.shadows(event.xOnScreen * scale, event.yOnScreen * scale, uptime())
        }

        /**
         * Whether the window's mouse is Steam's copy of a finger on a trackpad (its desktop layout makes a mouse of them too) that
         * DELOS's own pointer already follows: a finger is on one or just left it, and no stream runs (a stream has its own rule).
         */
        private fun steamCopy(): Boolean =
            trackpadScene != null && shell.streams.active == null && SdlController.trackpadOwner() != 0

        fun remove() = pop()
    }

    /**
     * The controllers' loop, which is also SDL's one thread ([SdlThread]): it pumps SDL's events (the controllers' and the HDR stream
     * window's) and runs the SDL work other threads hand it. It pumps for an HDR stream window with or without SDL's controllers.
     */
    private fun pollPads() {
        SdlThread.claim()
        val controllers = SdlController.initialize()
        // Settings then offer the Rumble feel, which PadRumble plays on every controller's motors
        com.limelight.shell.settings.DesktopControllers.rumble = controllers
        if (controllers) DiagLog.i("Input", "SDL ${SdlController.version()} reads the controllers") // l10n-ignore
        if (controllers) cuePads.refresh()
        else DiagLog.w("Input", "SDL game controller support is unavailable; controllers will not work") // l10n-ignore
        var wheelTicks = true
        var shellPointer = false
        val sdlQueue = SdlQueueWatch { level, line -> DiagLog.log(level, "Input", line) }
        var queueCheckedAt = 0L
        // The failures of a poll the log has heard of: each kind once
        val failuresLogged = HashSet<String>()
        val schedule = PadSchedule()
        // Debug builds: the controllers' way to the PC once a second (the Steam Deck's proof of the millisecond reads)
        val timing = if (com.limelight.BuildConfig.DEBUG && controllers) InputTimingLog { DiagLog.i("Input", it) } else null // l10n-ignore
        if (timing != null) SdlController.setInputTiming(true)
        try {
            while (running) {
                val now = SystemClock.uptimeMillis()
                watchdog.padBeat(now)
                val whole = schedule.whole(controllers && SdlController.forwarding)
                try {
                    if (!whole) {
                        if (SdlController.pump()) forwardMotion()
                    } else {
                        SdlThread.drain()
                        if (controllers) {
                            // DELOS's pointer from the trackpads: always in Game Mode; on a desktop (desktopMouse) only while one of DELOS's
                            // windows has the focus, as Steam's own desktop layout makes them the mouse whenever another app has it
                            val pointer = trackpadScene != null || desktopMouse != null && (focused() || LinuxPsSignIn.focused)
                            if (pointer != shellPointer) {
                                shellPointer = pointer
                                SdlController.setShellPointer(pointer)
                            }
                            // The media viewer pages by the wheel finger: no haptic tick per notch under it (owner, 2026-12-16)
                            val ticks = !WheelTouch.listening
                            if (ticks != wheelTicks) {
                                wheelTicks = ticks
                                SdlController.setShellWheelTicks(ticks)
                            }
                            val events = SdlController.poll()
                            events.forEach(::logPad)
                            events.forEach { if (it is PadEvent.Removed) motion.forget(it.instance) }
                            if (events.any { it is PadEvent.Added || it is PadEvent.Removed }) cuePads.refresh()
                            if (events.any(::isTrackpadPointer)) {
                                val pointer = events.filter(::isTrackpadPointer)
                                EventQueue.invokeLater { onTrackpad(pointer) }
                            }
                            forwardMotion()
                            DeckGravity.poll(now)
                            val out = events.flatMap { pads.handle(it, now) } + pads.tick(now)
                            if (out.isNotEmpty()) EventQueue.invokeLater { out.forEach(::onPad) }
                        }
                        com.limelight.desktop.nativeapi.NativeHdrPresentation.pumpEvents()
                        // What the poll and the window's pump leave in SDL's queue: a backlog that fills it costs the pads their events
                        if (controllers && now - queueCheckedAt >= QUEUE_CHECK_MS) {
                            queueCheckedAt = now
                            sdlQueue.note(SdlController.queuedEvents())
                            timing?.add(SdlController.inputTimings())
                        }
                    }
                } catch (failure: Exception) {
                    if (failure is InterruptedException) throw failure
                    // A failed poll used to end this loop, and with it every controller and the HDR window's events for the rest of
                    // the session (DELOS-STREAM/DELOS-linux#49): it is logged, once for each kind, and the next poll runs
                    if (failuresLogged.add("${failure.javaClass.name} at ${failure.stackTrace.firstOrNull()}")) {
                        DiagLog.e("Input", "A controller poll failed; the controllers keep running", failure) // l10n-ignore
                    }
                }
                Thread.sleep(schedule.waitMs)
            }
        } catch (_: InterruptedException) {
        } finally {
            SdlThread.release()
            if (controllers) SdlController.close()
        }
    }

    /** The motion samples SDL read, to the PC. "Gyro smoothing" is read live, as Android's sensor threads read the volatile preference at every sample. */
    private fun forwardMotion() = motion.forward(SdlController.pollMotion(), shell.streams.active?.prefConfig?.gyroSmoothing ?: 0)

    private fun isTrackpadPointer(event: PadEvent) =
        event is PadEvent.Pointer || event is PadEvent.Wheel || event is PadEvent.MouseButton || event is PadEvent.WheelFinger

    /**
     * One poll's trackpad pointer events ([TrackpadPointer]) to the window's Compose scene as a mouse: the input kind hears each move,
     * wheel and press first (the hints switch to the mouse), then the scene gets it, and the drawn pointer follows. Window thread.
     */
    private fun onTrackpad(batch: List<PadEvent>) {
        // The wheel trackpad's finger: the viewer's paging starts a swipe on a touch and ends it on the lift (WheelTouch)
        for (event in batch) if (event is PadEvent.WheelFinger && event.state != PadEvent.WheelFinger.STOPPED && focused()) {
            // Compose's wheel: right is forward, as TrackpadPointer turns the native wheel
            if (event.state == PadEvent.WheelFinger.MOVE) WheelTouch.travel(event.travel / 1000f)
            else WheelTouch.finger(event.state == PadEvent.WheelFinger.DOWN)
        }
        // On a desktop the system pointer moves and clicks; X tells the shell of those as of any mouse (onAwtMouse)
        desktopMouse?.let { mouse ->
            if (mouse.handle(batch)) {
                shell.pointer(MotionEvent(MotionEvent.ACTION_SCROLL, InputDevice.SOURCE_MOUSE, MOUSE_ID,
                    toolTypes = intArrayOf(MotionEvent.TOOL_TYPE_MOUSE)), touch = false)
            }
            return
        }
        val scene = trackpadScene ?: return
        val size = scene.size() ?: return
        // Steam's menus over DELOS have the pads: only a release still reaches the scene, so no button stays down
        val events = trackpadPointer.events(batch, size.x, size.y)
            .filter { focused() || it.kind == TrackpadPointer.Kind.RELEASE }
        // Sony's sign-in window (LinuxPsSignIn) has the pointer while it shows; the shell behind it gets none and draws none
        if (LinuxPsSignIn.trackpad(events, size.x, size.y)) {
            TrackpadCursor.hide()
            return
        }
        for (event in events) {
            val action = when (event.kind) {
                TrackpadPointer.Kind.MOVE -> if (event.primary || event.secondary) MotionEvent.ACTION_MOVE else MotionEvent.ACTION_HOVER_MOVE
                TrackpadPointer.Kind.PRESS -> MotionEvent.ACTION_DOWN
                TrackpadPointer.Kind.SCROLL -> MotionEvent.ACTION_SCROLL
                TrackpadPointer.Kind.RELEASE -> null
            }
            if (action != null) {
                shell.pointer(MotionEvent(action, InputDevice.SOURCE_MOUSE, MOUSE_ID, toolTypes = intArrayOf(MotionEvent.TOOL_TYPE_MOUSE)),
                    touch = action == MotionEvent.ACTION_DOWN)
            }
            try {
                scene.sendMouse(event, System.currentTimeMillis())
            } catch (failure: Exception) {
                DiagLog.e("Input", "Compose refused the trackpads' pointer; it stops", failure) // l10n-ignore
                trackpadScene = null
                TrackpadCursor.hide()
                return
            }
            TrackpadCursor.show(event.x, event.y)
        }
    }

    /**
     * Tells the diagnostic log what the controllers send: each one that comes or goes, their first [PAD_LOG_LINES] presses (SDL's
     * joystick buttons and hats and the controller buttons SDL maps them to, with the Android key each became) and, once each, a
     * button that has no Android key. A pad whose D-pad does nothing shows there whether SDL saw it and how.
     */
    private fun logPad(event: PadEvent) {
        when (event) {
            is PadEvent.Added -> DiagLog.i("Input", "Controller connected: ${event.name} (%04x:%04x), SDL instance %d" // l10n-ignore
                .format(event.vendor, event.product, event.instance))
            is PadEvent.Removed -> DiagLog.i("Input", "Controller disconnected: SDL instance ${event.instance}") // l10n-ignore
            is PadEvent.Joystick -> if (padLines < PAD_LOG_LINES) {
                padLines++
                DiagLog.i("Input", "Controller ${event.instance} joystick $event") // l10n-ignore
            }
            is PadEvent.Button -> {
                val keyCode = ShellKeyMap.fromSdlButton(event.button)
                if (keyCode == ShellKeys.KEYCODE_UNKNOWN) {
                    if (unmappedLogged.add(event.instance.toLong() shl 32 or event.button.toLong())) {
                        DiagLog.i("Input", "Controller ${event.instance} button ${event.button} has no Android key") // l10n-ignore
                    }
                } else if (event.down && padLines < PAD_LOG_LINES) {
                    padLines++
                    DiagLog.i("Input", "Controller ${event.instance} button ${event.button} is ${KeyEvent.keyCodeToString(keyCode)}") // l10n-ignore
                }
            }
            is PadEvent.Stick, is PadEvent.Triggers, is PadEvent.Pointer, is PadEvent.Wheel, is PadEvent.MouseButton, is PadEvent.WheelFinger -> Unit
        }
    }

    private fun onPad(output: PadInput.Output) {
        when (output) {
            is PadInput.Output.Added -> InputDevice.add(output.device)
            is PadInput.Output.Removed -> InputDevice.remove(output.id)
            // Sony's sign-in window (LinuxPsSignIn) takes the pads while it shows: the shell behind it gets nothing
            is PadInput.Output.Motion -> if (focused() && !LinuxPsSignIn.showing) shell.padMotion(output.event)
            // Like Android, keys go to the focused window only (the DELOS window, or an HDR stream's window); a stream's menu and Guide
            // get them first, the pad's state reaches the PC through SDL
            is PadInput.Output.Key -> {
                val stream = shell.streams.active
                val target = when {
                    LinuxPsSignIn.padKey(output.event) -> PadTarget.SIGN_IN
                    !focused() -> PadTarget.UNFOCUSED
                    // The same press already came as a keyboard key (Steam's desktop layout): taken once, not logged as a new route
                    !padKeyEcho.pass(PadKeyEcho.Source.PAD, output.event.keyCode, output.event.action == KeyEvent.ACTION_DOWN,
                        SystemClock.uptimeMillis()) -> return
                    stream != null -> {
                        stream.input.onPadKey(output.event)
                        PadTarget.STREAM
                    }
                    else -> {
                        val forward = shell.dispatchKey(output.event, typing())
                        if (forward == null || deliver(forward, null)) PadTarget.SHELL else PadTarget.NO_TARGET
                    }
                }
                notePadRoute(target, stream)
            }
            // The Steam Deck's back buttons drive a stream (its menu): from the focused window as the other keys (the HDR stream
            // window's too, else R4 never opened its menu), and a release always reaches it so no press stays decided
            is PadInput.Output.Paddle -> {
                val stream = shell.streams.active
                if (stream != null) {
                    if (paddleReachesStream(output.down, if (inGamescope) GamescopeFocus.focused else window.isFocused, !inGamescope && hdrWindowFocused())) {
                        stream.input.onPaddle(output.deviceId, output.index, output.down)
                    }
                } else {
                    shellPaddleKey(PadMenuButtons.shellKey(output.index) ?: return, output.deviceId, output.down)
                }
            }
        }
    }

    /** When each back button the shell hears ([PadMenuButtons.shellKey]) went down, by its key code. */
    private val paddleDownTimes = HashMap<Int, Long>()

    /**
     * A Deck back button outside a stream as the key the shell hears for it ([PadMenuButtons.shellKey]): R4 the stream menu's (the
     * tutorial's stream lesson waits for it), L4 Guide's, as a pad's Guide button sends it.
     */
    private fun shellPaddleKey(keyCode: Int, deviceId: Int, down: Boolean) {
        if (LinuxPsSignIn.showing || (down && !focused())) return
        val now = SystemClock.uptimeMillis()
        if (down) paddleDownTimes[keyCode] = now
        val event = KeyEvent(paddleDownTimes[keyCode] ?: now, now, if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, keyCode, 0,
            deviceId = deviceId, source = InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_KEYBOARD)
        shell.dispatchKey(event, typing())?.let { deliver(it, null) }
    }

    private fun focused() = if (inGamescope) GamescopeFocus.focused else window.isFocused || hdrWindowFocused()

    /** Where a pad's key went ([notePadRoute]). */
    private enum class PadTarget(val line: String) {
        SHELL("Pad keys reach the shell"), // l10n-ignore
        STREAM("Pad keys reach the stream"), // l10n-ignore
        SIGN_IN("Pad keys go to Sony's sign-in window"), // l10n-ignore
        UNFOCUSED("Pad keys are dropped: DELOS does not have the focus"), // l10n-ignore
        NO_TARGET("Pad keys are dropped: no element of the window takes them"), // l10n-ignore
    }

    /** Where a pad's key went and what decided it ([notePadRoute]). */
    private data class PadRoute(
        val target: PadTarget,
        val windowFocused: Boolean,
        val hdrWindowFocused: Boolean,
        val gamescopeFocused: Boolean,
        val menuOpen: Boolean,
        val streamBlocked: Boolean,
    )

    /**
     * Tells the diagnostic log where the pads' keys go when that changes (a stream starts or ends, its menu opens or closes, DELOS
     * loses the focus or its keys find no element), never at every key: a controller that stops working shows there whether its keys
     * still arrive and what took or dropped them (DELOS-STREAM/DELOS-linux#49). Window thread.
     */
    private fun notePadRoute(target: PadTarget, stream: com.limelight.desktop.streaming.NativeStream?) {
        val route = PadRoute(target, window.isFocused, hdrWindowFocused(), GamescopeFocus.focused, stream?.menu?.isOpen == true,
            stream?.input?.inputBlocked == true)
        if (route == padRoute) return
        padRoute = route
        val focusedWindow = KeyboardFocusManager.getCurrentKeyboardFocusManager().focusedWindow?.javaClass?.simpleName ?: "another app" // l10n-ignore
        DiagLog.i("Input", "${target.line} (DELOS window focused: ${route.windowFocused}, HDR stream window focused: " + // l10n-ignore
            "${route.hdrWindowFocused}${if (inGamescope) ", gamescope focus: ${route.gamescopeFocused}" else ""}" + // l10n-ignore
            "${if (stream != null) ", stream menu open: ${route.menuOpen}, stream input blocked: ${route.streamBlocked}" else ""}" + // l10n-ignore
            ", focused window: $focusedWindow)") // l10n-ignore
    }

    private fun hdrWindowFocused() = shell.streams.active?.hdrStreamWindow?.focused == true

    private fun metaState(modifiers: Int): Int =
        (if (modifiers and InputEvent.SHIFT_DOWN_MASK != 0) KeyEvent.META_SHIFT_ON else 0) or
            (if (modifiers and InputEvent.ALT_DOWN_MASK != 0) KeyEvent.META_ALT_ON else 0) or
            (if (modifiers and InputEvent.CTRL_DOWN_MASK != 0) KeyEvent.META_CTRL_ON else 0) or
            (if (modifiers and InputEvent.META_DOWN_MASK != 0) LinuxShell.META_META_ON else 0)

    companion object {
        const val KEYBOARD_ID = 1
        const val MOUSE_ID = 2
        const val TOUCHSCREEN_ID = 3
        const val PAD_STOP_MS = 1_000L

        /** The mouse's back (thumb) button as AWT numbers it on X11: X's button 8, after the four wheel buttons X numbers 4 to 7. */
        const val MOUSE_BACK_BUTTON = 4

        /** How often the diagnostic log's watch looks at what the poll leaves in SDL's event queue ([SdlQueueWatch]). */
        private const val QUEUE_CHECK_MS = 1_000L

        /**
         * How long Steam's menus stay over a console stream before it is parked: the Quick Access menu for a moment (brightness, volume)
         * keeps the stream; gamescope's focus cannot tell it from the full Steam menu.
         */
        const val STEAM_PARK_MS = 10_000L

        /** Compose pointer ids of the fingers: X's touch id above every id Compose gives the mouse. */
        private const val TOUCH_POINTER_BASE = 1L shl 32

        /** How many of the controllers' first presses go to the diagnostic log. */
        private const val PAD_LOG_LINES = 32

        /** How many dropped pointer events of a finger go to the diagnostic log. */
        private const val SHADOW_LOG_LINES = 12

        private const val X_TOOLKIT = "sun.awt.X11.XToolkit"

        /**
         * The devices every DELOS for Linux window has, as Android lists them before any input: the keyboard, the mouse and the
         * computer's touch screen when it has one ([Touchscreens]), so the input kind starts as touch on a handheld as on Android.
         * Called before the shell starts following the input (ControllerGlyphs.start).
         */
        fun registerDevices() {
            InputDevice.add(InputDevice(KEYBOARD_ID, "Keyboard", InputDevice.SOURCE_KEYBOARD, keyboardType = InputDevice.KEYBOARD_TYPE_ALPHABETIC)) // l10n-ignore
            InputDevice.add(InputDevice(MOUSE_ID, "Mouse", InputDevice.SOURCE_MOUSE)) // l10n-ignore
            Touchscreens.read().firstOrNull()?.let { screen ->
                InputDevice.add(InputDevice(TOUCHSCREEN_ID, screen.name, InputDevice.SOURCE_TOUCHSCREEN, screen.vendor, screen.product, isExternal = false))
                DiagLog.i("Input", "Touch screen: ${screen.name}") // l10n-ignore
            }
        }

        /**
         * The component a key goes to: the focus owner, or, while the window has the focus but AWT gave it to none of its components
         * again after the window lost it, the component that had it last ([recent]). Null when the window is not focused.
         */
        internal fun keyTarget(owner: Component?, windowFocused: Boolean, recent: Component?): Component? =
            owner ?: recent?.takeIf { windowFocused }

        /**
         * Whether a Steam Deck back button's press or release reaches the stream: a press while a stream window has the focus (the
         * DELOS window, or the HDR stream window over it), a release always.
         */
        internal fun paddleReachesStream(down: Boolean, delosWindowFocused: Boolean, hdrWindowFocused: Boolean): Boolean =
            delosWindowFocused || hdrWindowFocused || !down
    }
}

/**
 * Whether a pointer "move" moved the pointer: X and AWT also report one where it stood still (the window appearing or resizing under it,
 * the cursor turning), and that is no input of the player's: DELOS must keep showing the pad's buttons on a Steam Deck nobody touched.
 * The first move only notes where the pointer is.
 */
internal class PointerMoves {
    private var x = Int.MIN_VALUE
    private var y = Int.MIN_VALUE

    fun moved(screenX: Int, screenY: Int): Boolean {
        val first = x == Int.MIN_VALUE
        val moved = screenX != x || screenY != y
        x = screenX
        y = screenY
        return moved && !first
    }
}
