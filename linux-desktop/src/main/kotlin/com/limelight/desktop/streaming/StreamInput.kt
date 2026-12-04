// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.limelight.shell.StreamMenuSwipeGesture
import com.limelight.desktop.input.SdlController
import com.limelight.desktop.input.VideoPointerMapper
import com.limelight.desktop.input.WindowsKeyCode
import com.limelight.diag.DiagLog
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
 * ([SdlController.setStreamingForwarding]) while Guide, the device's Back and the Steam Deck's back buttons are decided here
 * ([PadMenuButtons]: a tap opens the menu, a hold reaches the PC); a swipe up from the band above the bottom edge of the touch screen
 * opens the menu too ([StreamTouchSwipe]).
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

    /** ControllerHandler's pad shortcuts (Guide, the device's Back, Start) and the Steam Deck back buttons standing in for them. */
    private val menuButtons = PadMenuButtons(
        clock = SystemClock::uptimeMillis,
        schedule = { delay, action -> Timer(delay) { action() }.apply { isRepeats = false; start() }.let { timer -> { timer.stop() } } },
        openMenu = ::openMenu,
        toggleMouseEmulation = ::toggleMouseEmulation,
        taskView = { stream.sendKeys(TASK_VIEW_KEYS) },
        changed = ::syncPad,
    )
    private val swipe = StreamTouchSwipe()
    private val swipeEnabled by lazy { StreamMenuSettings.swipe(stream) }
    /** "Right Alt as Meta" (StreamKeyHandler). */
    private val rightAlt = com.limelight.desktop.input.RightAltAsMeta { stream.prefConfig.rightAltAsMeta }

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
        // Before the first pad is announced: its arrival tells the PC of its gyroscope and accelerometer only with the setting on
        SdlController.setPadOptions(prefs.gamepadMotionSensors, prefs.gamepadTouchpadAsMouse, prefs.deadzonePercentage, prefs.flipFaceButtons)
        SdlController.setStreamingForwarding(true, sessionId, prefs.multiController)
        syncPad()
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
        // The native bridge ends every pad's mouse emulation with the forwarding
        mouseEmulating.clear()
    }

    /** The window has the focus: like Android's, an unfocused window's pads do not drive the PC. */
    private var windowFocused = true

    /**
     * The window lost or gained the focus. Lost: every key and button the PC holds is let go and the pads go to rest (the stream keeps
     * running); gained: the pads drive the PC again.
     */
    fun focusChanged(hasFocus: Boolean) {
        windowFocused = hasFocus
        if (!hasFocus) focusLost()
        syncPad()
    }

    private fun focusLost() {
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
        releaseHeld()
        pressedButtons.clear()
        if (menuButtons.reset()) syncPad()
    }

    /** The pads are at rest for the PC: the menu owns them, input is blocked or the window is in the background (m4). */
    internal val padsHeld: Boolean get() = blocked || !windowFocused || stream.menu?.isOpen == true

    /** The pad's state for SDL's forwarding: at rest while [padsHeld], Guide as PadMenuButtons decided. */
    fun syncPad() {
        if (!forwarding) return
        SdlController.setStreamInput(held = padsHeld, guide = menuButtons.guideDown, guideInstance = menuButtons.guidePad)
    }

    private fun openMenu() {
        stream.menu?.show()
        syncPad()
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
        val (key, modifiers) = rightAlt.map(vk, down, WindowsKeyCode.modifiers(awt.modifiersEx))
        live.sendKey(key, down, modifiers)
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
        val prefs = stream.prefConfig
        menuButtons.onKey(event.keyCode, event.action == KeyEvent.ACTION_DOWN, event.repeatCount, event.isCanceled,
            event.deviceId - com.limelight.desktop.input.PadInput.PAD_ID_BASE, prefs.backGameBar, prefs.mouseEmulation)
    }

    /** SDL instances of the pads in mouse emulation. */
    private val mouseEmulating = HashSet<Int>()

    /** ControllerHandler.toggleMouseEmulation: the pad [pad] becomes a mouse for the PC, or a pad again, with a toast. */
    private fun toggleMouseEmulation(pad: Int) {
        val on = mouseEmulating.add(pad) || !mouseEmulating.remove(pad)
        SdlController.setMouseEmulation(pad, on, stream.prefConfig.analogStickForScrolling.ordinal)
        com.limelight.utils.DelosToast.show(stream, if (on) com.limelight.R.string.stream_mouse_emulation_on
            else com.limelight.R.string.stream_mouse_emulation_off, com.limelight.utils.DelosToast.SHORT)
    }

    /** A Steam Deck back button ([index] 0..3) of the pad [deviceId] (PadInput): a press runs its shortcut ([PadMenuButtons.DECK_BACK_BUTTONS]). */
    fun onPaddle(deviceId: Int, index: Int, down: Boolean) {
        if (blocked || stream.liveConnection == null || (down && stream.menu?.isOpen == true)) return
        menuButtons.onPaddle(index, down, deviceId - com.limelight.desktop.input.PadInput.PAD_ID_BASE)
    }

    /**
     * A finger on the stream (StreamScreen), DelosStreamActivity.dispatchTouchEvent's swipe check: returns whether the swipe up that
     * opens the menu took it. Pending touches reach the PC; once the swipe is recognized the left button its press held is let go
     * (Android cancels the touch's targets) and the menu opens.
     */
    fun touch(kind: StreamTouchSwipe.Kind, fingersDown: Int, x: Float, y: Float, height: Int, density: Float): Boolean {
        if (blocked || !swipeEnabled || stream.loaderShowing || height <= 0) return false
        val decision = swipe.onTouch(kind, fingersDown, x, y, height, density)
        if (decision == StreamMenuSwipeGesture.Decision.Capture) {
            button(BUTTON_LEFT, false)
            stream.menu?.let { if (!it.isOpen) it.show() }
        }
        return decision != StreamMenuSwipeGesture.Decision.Pass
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

    /** Moonlight's mouse button ([BUTTON_LEFT] ...) went down or up; the side buttons only with "Mouse back and forward buttons" (StreamPointerHandler). */
    fun button(button: Int, down: Boolean) {
        if ((button == BUTTON_X1 || button == BUTTON_X2) && !stream.prefConfig.mouseNavButtons) return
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
