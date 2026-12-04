// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.limelight.shell.StreamMenuSwipeGesture
import com.limelight.desktop.input.SdlController
import com.limelight.desktop.input.VideoPointerMapper
import com.limelight.desktop.input.WindowsKeyCode
import com.limelight.binding.input.touch.TouchTimer
import com.limelight.diag.DiagLog
import com.limelight.nvstream.input.MouseInput
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.LoaderKey
import com.limelight.shell.LoaderKeys
import com.limelight.shell.settings.StreamMenuSettings
import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.platform.SystemClock
import com.limelight.shell.ui.ControllerGlyphs
import javax.swing.Timer
import java.awt.event.KeyEvent as AwtKeyEvent

/**
 * The window's input while an in-process stream runs, in DelosStreamActivity's order: the loader may take Back, B and Escape (it
 * cancels on their release), input stops once the stream is being left, the stream menu sees every key and pad button first (its
 * shortcut, and everything while it is open), and the rest reaches the PC. Keys go as Windows virtual keys with StreamKeyHandler's
 * Ctrl+Alt+Shift combos kept on the client (Q leaves, Z captures or frees the mouse, C shows or hides the local cursor); the mouse as
 * absolute positions over the picture or, captured, as relative motion; the pad as its whole state, which SDL forwards natively
 * ([SdlController.setStreamingForwarding]) while Guide and Back are decided here ([PadMenuButtons]: a tap opens the menu, a hold
 * reaches the PC); a swipe up from the band above the bottom edge of the touch screen opens the menu too ([StreamTouchSwipe]).
 * Everything runs on the UI thread.
 */
internal class StreamInput(
    private val stream: NativeStream,
    /** Lets go of every key and mouse button the PC holds (the native bridge tracks them). */
    private val releaseHeld: () -> Unit = { stream.liveConnection?.releaseForwardedInput() },
) {
    private var blocked = false
    private var forwarding = false

    // StreamKeyHandler's special combos
    private val combos = StreamKeyCombos { action ->
        when (action) {
            ShellKeys.KEYCODE_Z -> Timer(GRAB_TOGGLE_DELAY_MS) { toggleCapture() }.apply { isRepeats = false; start() }
            ShellKeys.KEYCODE_Q -> stream.quitShortcut()
            ShellKeys.KEYCODE_C -> toggleLocalCursor()
        }
    }

    /** Guide and Back: a tap opens the menu, a hold reaches the PC (issue #102). */
    private val menuButtons = PadMenuButtons(
        clock = SystemClock::uptimeMillis,
        schedule = { delay, action -> Timer(delay) { action() }.apply { isRepeats = false; start() }.let { timer -> { timer.stop() } } },
        openMenu = {
            stream.menu?.show()
            syncPad()
        },
        taskView = { stream.sendKeys(TASK_VIEW_KEYS) },
        changed = ::syncPad,
    )
    private val swipe = StreamTouchSwipe()
    private val swipeEnabled by lazy { StreamMenuSettings.swipe(stream) }

    /** The PC's mouse as the touch contexts drive it: the same gate and held-button bookkeeping as the window's mouse. */
    private val touchMouse = object : MouseInput {
        override fun sendMouseMove(deltaX: Short, deltaY: Short) = pointerMoved(deltaX.toInt(), deltaY.toInt())
        override fun sendMousePosition(x: Short, y: Short, referenceWidth: Short, referenceHeight: Short) {
            if (mouseToHost) stream.liveConnection?.sendMousePosition(x.toInt(), y.toInt(), referenceWidth.toInt(), referenceHeight.toInt())
        }
        override fun sendMouseMoveAsMousePosition(deltaX: Short, deltaY: Short, referenceWidth: Short, referenceHeight: Short) {
            if (mouseToHost && stream.liveConnection != null) MoonBridge.sendMouseMoveAsMousePosition(deltaX, deltaY, referenceWidth, referenceHeight)
        }
        override fun sendMouseButtonDown(mouseButton: Byte) = button(mouseButton.toInt(), true)
        override fun sendMouseButtonUp(mouseButton: Byte) = button(mouseButton.toInt(), false)
        override fun sendMouseHighResScroll(scrollAmount: Short) = scroll(scrollAmount.toInt(), 0)
        override fun sendMouseHighResHScroll(scrollAmount: Short) = scroll(0, scrollAmount.toInt())
    }

    /** The touch screen over the stream in its touchscreen mode (Android's StreamPointerHandler and MouseModeController). */
    val touchScreen = StreamTouch(stream.prefConfig, touchMouse,
        sendTouch = { type, id, x, y, pressure ->
            if (mouseToHost && stream.liveConnection != null) {
                MoonBridge.sendTouchEvent(type, id, x, y, pressure, 0f, 0f, MoonBridge.LI_ROT_UNKNOWN)
            } else 0
        },
        newTimer = ::SwingTouchTimer,
        gestures = object : StreamTouch.Gestures {
            // The menu's own Keyboard tiles, so a finger tap opens what they open
            override fun toggleKeyboard() { stream.menu?.companionMenu()?.toggleSystemKeyboard() }
            override fun toggleFullKeyboard() { stream.menu?.companionMenu()?.toggleFullKeyboard() }
            override fun showGameMenu() { stream.menu?.let { if (!it.isOpen) it.show() } }
        },
    )

    /** Which kinds of press the diagnostic log was told of (whether the touch screen's fingers arrive as touch, risk R2). */
    private val pressKindsLogged = HashSet<Boolean>()

    /** The mouse is captured: relative motion, no cursor (Android's pointer capture; Ctrl+Alt+Shift+Z switches). */
    var captured by mutableStateOf(false)
        private set

    /** The local cursor shows over the stream while the mouse is not captured (the menu's cursor toggle). */
    var localCursorVisible by mutableStateOf(false)
        private set

    private val pressedButtons = HashSet<Int>()

    /** The connection runs: the pad is forwarded and the mouse mode of the settings applies. */
    fun connectionStarted(sessionId: String) {
        val prefs = stream.prefConfig
        localCursorVisible = prefs.enableMouseLocalCursor
        captured = !prefs.absoluteMouseMode
        forwarding = true
        SdlController.setStreamingForwarding(true, sessionId, prefs.multiController)
        touchScreen.applyMouseMode(StreamTouch.savedMouseMode(
            com.limelight.profiles.ProfilesManager.getInstance().getOverlayingSharedPreferences(stream).getString("mouse_mode_list", "0")))
        syncPad()
    }

    /** The stream menu's touchscreen mode: it applies at once (MouseModeController.setStreamMouseMode; the stream keeps it). */
    fun setMouseMode(mode: Int) {
        if (StreamTouch.isKnownMode(mode)) touchScreen.applyMouseMode(mode)
    }

    /** Input stops: the stream is being left (the menu's Disconnect or Quit, a cancelled loader). */
    fun block() {
        if (blocked) return
        blocked = true
        releaseAll()
        syncPad()
    }

    /** The stream is over: nothing more reaches the PC and SDL stops forwarding the pad. */
    fun stop() {
        block()
        if (forwarding) SdlController.setStreamingForwarding(false)
        forwarding = false
        captured = false
    }

    /** The window lost the focus: every key and button the PC holds is let go (the stream keeps running). */
    fun focusLost() {
        releaseAll()
        combos.reset()
    }

    /**
     * The stream menu opened or closed. Once it takes the input, every key and mouse button the PC holds is let go, as when the
     * window loses the focus: their releases would reach the menu, not the PC (Lee's (@waspsoton) GUI/GAMEPLAY input handoff).
     * The pad goes to rest while the menu is open and comes back when it closes.
     */
    fun menuChanged(open: Boolean) {
        if (open) focusLost()
        syncPad()
    }

    private fun releaseAll() {
        touchScreen.cancel()
        releaseHeld()
        pressedButtons.clear()
        if (menuButtons.reset()) syncPad()
    }

    /** The pad's state for SDL's forwarding: at rest while the menu owns it or input is blocked, Guide and Back as PadMenuButtons decided. */
    fun syncPad() {
        if (!forwarding) return
        SdlController.setStreamInput(held = blocked || stream.menu?.isOpen == true, guide = menuButtons.guideDown,
            guideInstance = menuButtons.guidePad, back = menuButtons.backDown, backInstance = menuButtons.backPad)
    }

    /** Whether the PC gets the mouse now (not while the loader, the menu or an exit is on screen). */
    val mouseToHost: Boolean get() = !blocked && stream.liveConnection != null && stream.menu?.isOpen != true && !stream.isLoaderCancellable

    // Keys

    /** A key of the window's keyboard ([awt] is AWT's event of it). Returns whether the stream took it (always, while it runs). */
    fun onKeyboard(event: KeyEvent, awt: AwtKeyEvent): Boolean {
        ControllerGlyphs.key(event)
        if (cancelLoaderOnKey(event)) return true
        if (blocked) return true
        val menu = stream.menu
        if (menu != null && menu.onExternalKey(event)) {
            syncPad()
            return true
        }
        val down = event.action == KeyEvent.ACTION_DOWN
        if (combos.onKey(event.keyCode, down, StreamKeyCombos.modifierMask(awt.keyCode))) return true
        val live = stream.liveConnection ?: return true
        val vk = WindowsKeyCode.fromAwt(awt.keyCode, awt.keyLocation) ?: return true
        live.sendKey(vk, down, WindowsKeyCode.modifiers(awt.modifiersEx))
        return true
    }

    /** A pad button as Android's key event (PadInput). The pad's own state reaches the PC through SDL, not through here. */
    fun onPadKey(event: KeyEvent) {
        ControllerGlyphs.key(event)
        if (cancelLoaderOnKey(event)) return
        if (blocked) return
        val menu = stream.menu
        val menuWasOpen = menu?.isOpen == true
        if (menu != null && menu.onExternalKey(event)) {
            syncPad()
            return
        }
        if (menuWasOpen || stream.liveConnection == null) return
        // ControllerHandler: Back's Windows mode (backGameBar) is captured per press, for PC streams (all of Linux's)
        menuButtons.onKey(event.keyCode, event.action == KeyEvent.ACTION_DOWN, event.repeatCount, event.isCanceled,
            event.deviceId - com.limelight.desktop.input.PadInput.PAD_ID_BASE, stream.prefConfig.backGameBar)
    }

    /**
     * A finger on the stream (StreamScreen), DelosStreamActivity.dispatchTouchEvent's swipe check: returns whether the swipe up that
     * opens the menu took it. Pending touches reach the PC; once the swipe is recognized what the finger holds on the PC is let go
     * (Android cancels the touch's targets) and the menu opens.
     */
    fun touch(kind: StreamTouchSwipe.Kind, fingersDown: Int, x: Float, y: Float, height: Int, density: Float): Boolean {
        if (blocked || !swipeEnabled || stream.loaderShowing || height <= 0) return false
        val decision = swipe.onTouch(kind, fingersDown, x, y, height, density)
        if (decision == StreamMenuSwipeGesture.Decision.Capture) {
            touchScreen.cancel()
            stream.menu?.let { if (!it.isOpen) it.show() }
        }
        return decision != StreamMenuSwipeGesture.Decision.Pass
    }

    /**
     * A touch event of the touch screen over the picture (StreamScreen): [fingers] in pixels of the [area] wide and high picture,
     * [index] the finger of [action], at [time] ms. Nothing reaches the PC while it does not get the mouse.
     */
    fun finger(action: StreamTouch.Action, fingers: List<StreamTouch.Finger>, index: Int, time: Long, area: VideoPointerMapper.Area) {
        if (!mouseToHost) return
        touchScreen.area.widthPx = area.width.toInt()
        touchScreen.area.heightPx = area.height.toInt()
        touchScreen.onTouch(action, fingers, index, time)
    }

    /**
     * A press reached the stream as [touch] or as the mouse: the first of each kind goes to the diagnostic log, with whether a touch
     * screen is registered. A Steam Deck in Game Mode that logs only mouse presses gets its fingers as pointer events (gamescope).
     */
    fun pressSeen(touch: Boolean) {
        if (!pressKindsLogged.add(touch)) return
        val screen = com.limelight.shell.ui.hasTouchscreen(stream)
        DiagLog.i("Input", "Stream: first press came as ${if (touch) "touch" else "mouse"} (touch screen registered: $screen, mode ${touchScreen.mouseMode})") // l10n-ignore
    }

    /** DelosStreamActivity.cancelLoaderOnKey: while the loader can be cancelled it takes Back, B and Escape. */
    private fun cancelLoaderOnKey(event: KeyEvent): Boolean {
        if (!stream.isLoaderCancellable) return false
        val key = LoaderKeys.decide(event)
        if (key == LoaderKey.CANCEL) stream.cancelLoader()
        return key != LoaderKey.NONE
    }

    private fun toggleCapture() {
        if (blocked) return
        captured = !captured
        DiagLog.i("Input", if (captured) "Mouse captured (relative)" else "Mouse released (absolute)") // l10n-ignore
    }

    fun toggleLocalCursor() {
        localCursorVisible = !localCursorVisible
    }

    // The mouse and the touch screen (StreamVideo's pointer, in view pixels)

    /** The pointer is at ([x], [y]) of a [viewWidth] × [viewHeight] video view showing a [frameWidth] × [frameHeight] picture. */
    fun pointerAt(x: Float, y: Float, viewWidth: Float, viewHeight: Float, frameWidth: Int, frameHeight: Int, mode: PreferenceConfiguration.ScaleMode) {
        if (!mouseToHost) return
        val live = stream.liveConnection ?: return
        val point = VideoPointerMapper.map(x, y, viewWidth, viewHeight, frameWidth, frameHeight, mode) ?: return
        live.sendMousePosition(point.x, point.y, frameWidth, frameHeight)
    }

    /** Captured motion by ([dx], [dy]) client pixels. */
    fun pointerMoved(dx: Int, dy: Int) {
        if (!mouseToHost) return
        stream.liveConnection?.sendMouseMove(dx, dy)
    }

    /** Moonlight's mouse button ([BUTTON_LEFT] ...) went down or up. */
    fun button(button: Int, down: Boolean) {
        val live = stream.liveConnection ?: return
        if (down) {
            if (!mouseToHost || !pressedButtons.add(button)) return
        } else if (!pressedButtons.remove(button)) return
        live.sendMouseButton(button, down)
    }

    /** The wheel, in 120ths of a notch: [vertical] positive up, [horizontal] positive right. */
    fun scroll(vertical: Int, horizontal: Int) {
        if (!mouseToHost) return
        val live = stream.liveConnection ?: return
        live.sendMouseScroll(vertical)
        live.sendMouseHScroll(horizontal)
    }

    companion object {
        /** ControllerHandler.TASK_VIEW_KEYS: Win+Tab (VK_LWIN, VK_TAB). */
        private val TASK_VIEW_KEYS = shortArrayOf(0x5B, 0x09)
        const val BUTTON_LEFT = 1
        const val BUTTON_MIDDLE = 2
        const val BUTTON_RIGHT = 3
        const val BUTTON_X1 = 4
        const val BUTTON_X2 = 5

        /** DelosStreamActivity.toggleInputGrabLater's delay, so the combo's own releases do not move the captured pointer. */
        private const val GRAB_TOGGLE_DELAY_MS = 250
    }
}

/**
 * StreamKeyHandler's Ctrl+Alt+Shift combos, kept on the client: Z (capture or free the mouse), Q (leave the stream), C (the local
 * cursor). The combo's key down is the client's, every key down until the modifiers are up is eaten (their releases pass, the PC saw
 * the presses), and [act] runs with the combo's key once all modifiers are up.
 */
internal class StreamKeyCombos(private val act: (keyCode: Int) -> Unit) {
    private var heldModifiers = 0
    private var comboKey = ShellKeys.KEYCODE_UNKNOWN

    /** Forgets held modifiers and a combo in progress (the window lost the focus). */
    fun reset() {
        heldModifiers = 0
        comboKey = ShellKeys.KEYCODE_UNKNOWN
    }

    /** Android's [keyCode] went down or up; [modifierMask] is its Moonlight modifier flag, 0 for any other key. Returns whether the PC must not see it. */
    fun onKey(keyCode: Int, down: Boolean, modifierMask: Int): Boolean {
        if (modifierMask != 0) heldModifiers = if (down) heldModifiers or modifierMask else heldModifiers and modifierMask.inv()
        if (comboKey != ShellKeys.KEYCODE_UNKNOWN) {
            if (comboKey == keyCode) return true
            if (heldModifiers != 0) return down
            val action = comboKey
            comboKey = ShellKeys.KEYCODE_UNKNOWN
            act(action)
            return false
        }
        if (heldModifiers and COMBO_MODIFIERS == COMBO_MODIFIERS && down && modifierMask == 0 && keyCode in COMBO_KEYS) {
            comboKey = keyCode
            return true
        }
        return false
    }

    companion object {
        // KeyboardPacket.MODIFIER_*
        const val MODIFIER_SHIFT = 0x01
        const val MODIFIER_CTRL = 0x02
        const val MODIFIER_ALT = 0x04
        const val MODIFIER_META = 0x08
        private const val COMBO_MODIFIERS = MODIFIER_CTRL or MODIFIER_ALT or MODIFIER_SHIFT
        private val COMBO_KEYS = setOf(ShellKeys.KEYCODE_Z, ShellKeys.KEYCODE_Q, ShellKeys.KEYCODE_C)

        /** The Moonlight modifier flag of AWT's key [awtKeyCode]; 0 for a key that is not a modifier. */
        fun modifierMask(awtKeyCode: Int): Int = when (awtKeyCode) {
            AwtKeyEvent.VK_SHIFT -> MODIFIER_SHIFT
            AwtKeyEvent.VK_CONTROL -> MODIFIER_CTRL
            AwtKeyEvent.VK_ALT, AwtKeyEvent.VK_ALT_GRAPH -> MODIFIER_ALT
            AwtKeyEvent.VK_META, AwtKeyEvent.VK_WINDOWS -> MODIFIER_META
            else -> 0
        }
    }
}

/** A touch context's delayed work on the window's event thread, where the touches arrive (Android: the main looper's Handler). */
internal class SwingTouchTimer : TouchTimer {
    private val pending = HashMap<Runnable, MutableList<Timer>>()

    override fun post(action: Runnable) = postDelayed(action, 0)

    override fun postDelayed(action: Runnable, delayMs: Long) {
        lateinit var timer: Timer
        timer = Timer(delayMs.toInt()) {
            pending[action]?.let { timers ->
                timers.remove(timer)
                if (timers.isEmpty()) pending.remove(action)
            }
            action.run()
        }.apply { isRepeats = false }
        pending.getOrPut(action) { ArrayList() } += timer
        timer.start()
    }

    override fun removeCallbacks(action: Runnable) {
        pending.remove(action)?.forEach(Timer::stop)
    }

    override fun removeAll() {
        pending.values.forEach { timers -> timers.forEach(Timer::stop) }
        pending.clear()
    }
}
