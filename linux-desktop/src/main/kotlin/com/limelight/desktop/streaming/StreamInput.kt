// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.limelight.shell.StreamMenuSwipeGesture
import com.limelight.desktop.input.AndroidKeyTranslator
import com.limelight.desktop.input.HostKey
import com.limelight.desktop.input.HostKeys
import com.limelight.desktop.input.LinuxKeyTranslator
import com.limelight.desktop.input.SdlController
import com.limelight.desktop.input.ShellKeyMap
import com.limelight.desktop.input.VideoPointerMapper
import com.limelight.desktop.input.WindowsKeyCode
import com.limelight.binding.input.geranos.GeranosControls
import com.limelight.binding.input.touch.TouchTimer
import com.limelight.diag.DiagLog
import com.limelight.nvstream.input.ControllerPacket
import com.limelight.nvstream.input.MouseInput
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.LoaderKey
import com.limelight.shell.LoaderKeys
import com.limelight.shell.settings.StreamMenuKeyboard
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
 * shortcut, and everything while it is open), the Delos keyboard ([keyboard]) the pad's buttons while it is up, and the rest reaches
 * the PC. Keys go as Windows virtual keys by their place on the keyboard, or as text ([LinuxKeyTranslator]), repeats dropped, with
 * StreamKeyHandler's Ctrl+Alt+Shift combos kept on the client (Q leaves, Z captures or frees the mouse, C shows or hides the local
 * cursor, and on a desktop M opens the stream menu, [StreamMenuKeyboard]); the mouse as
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

    /** Input stopped for the stream being left ([block]): the diagnostic log's view of where the pads' keys go. */
    val inputBlocked: Boolean get() = blocked

    // StreamKeyHandler's special combos
    private val combos = StreamKeyCombos { action ->
        when (action) {
            ShellKeys.KEYCODE_Z -> Timer(GRAB_TOGGLE_DELAY_MS) { toggleCapture() }.apply { isRepeats = false; start() }
            ShellKeys.KEYCODE_Q -> stream.quitShortcut()
            ShellKeys.KEYCODE_C -> toggleLocalCursor()
            StreamMenuKeyboard.KEY -> openMenu()
        }
    }

    /** The Delos keyboard over the stream (the menu's Keyboard tile, or the More row without Steam). */
    val keyboard = StreamKeyboard(stream, ::onScreenKey, ::syncPad)

    /** ControllerHandler's pad shortcuts (Guide, the device's Back, Start) and the Steam Deck back buttons standing in for them. */
    private val menuButtons = PadMenuButtons(
        clock = SystemClock::uptimeMillis,
        schedule = { delay, action -> Timer(delay) { action() }.apply { isRepeats = false; start() }.let { timer -> { timer.stop() } } },
        openMenu = ::openMenu,
        toggleMenu = {
            stream.menu?.toggle()
            syncPad()
        },
        toggleMouseEmulation = ::toggleMouseEmulation,
        taskView = { stream.sendKeys(TASK_VIEW_KEYS) },
        changed = ::guideChanged,
        homeOpen = SdlController::decideHome,
        homeChorded = SdlController::homeChorded,
    )

    /** The PC's Guide changed: the pads learn it, and a Guide that reached the PC (Guide, a held Back, the Deck's L4) ends the Guide hint. */
    private fun guideChanged() {
        if (menuButtons.guideDown) stream.menu?.guideSent()
        syncPad()
    }

    /** The player's own buttons for the stream menu: a button among them stays what it is. */
    private val recorded by lazy { StreamMenuSettings.additionalButtons(stream) }
    /** Home is the host's from the press: a console's own button, or recorded for the stream menu, whose combination may be held long. */
    private val homeIsGuide: Boolean get() = consolePads != null || ShellKeys.KEYCODE_BUTTON_MODE in recorded
    /** A pad's Share is DELOS' own screenshot on every stream (owner, 2026-12-30). */
    private val shareIsScreenshot: Boolean get() = ShellKeyMap.KEYCODE_SHARE !in recorded

    private val swipe = StreamTouchSwipe()
    private val swipeEnabled by lazy { StreamMenuSettings.swipe(stream) }
    /** Whether the gesture under way may be the menu's: decided by its first finger, so a pad that comes or goes meanwhile leaves nothing half done. */
    private var swipeMayOpen = false

    /** Without a gamepad the swipe opens the menu also when it is turned off: Linux has no Back gesture, and a player with only touch had no way there. */
    fun swipeOpensMenu(): Boolean = swipeEnabled || controllers() == 0
    /** "Right Alt as Meta" (StreamKeyHandler). */
    private val rightAlt = com.limelight.desktop.input.RightAltAsMeta { stream.prefConfig.rightAltAsMeta }
    /** The window's keys as the PC gets them; while Steam's on-screen keyboard is open its characters go as text (LinuxKeyTranslator). */
    private val hostKeys = HostKeys { com.limelight.desktop.input.GamescopeFocus.steamKeyboard }

    /** The PC's mouse as the touch contexts drive it: the same gate and held-button bookkeeping as the window's mouse. */
    private val touchMouse = object : MouseInput {
        override fun sendMouseMove(deltaX: Short, deltaY: Short) = moveToHost(deltaX.toInt(), deltaY.toInt())
        override fun sendMousePosition(x: Short, y: Short, referenceWidth: Short, referenceHeight: Short) {
            if (mouseToHost) stream.liveConnection?.sendMousePosition(x.toInt(), y.toInt(), referenceWidth.toInt(), referenceHeight.toInt())
        }
        override fun sendMouseMoveAsMousePosition(deltaX: Short, deltaY: Short, referenceWidth: Short, referenceHeight: Short) {
            if (mouseToHost) stream.liveConnection?.sendMouseMoveAsMousePosition(deltaX, deltaY, referenceWidth, referenceHeight)
        }
        override fun sendMouseButtonDown(mouseButton: Byte) = button(mouseButton.toInt(), true)
        override fun sendMouseButtonUp(mouseButton: Byte) = button(mouseButton.toInt(), false)
        override fun sendMouseHighResScroll(scrollAmount: Short) = scrollToHost(scrollAmount.toInt(), 0)
        override fun sendMouseHighResHScroll(scrollAmount: Short) = scrollToHost(0, scrollAmount.toInt())
    }

    /**
     * The touch screen over the stream in its touchscreen mode (Android's StreamPointerHandler and MouseModeController). On a
     * PlayStation stream the fingers are the DualSense touchpad's touches (PsConnection.sendTouchEvent), as on Android.
     */
    val touchScreen = StreamTouch(stream.prefConfig, touchMouse,
        sendTouch = { type, id, x, y, pressure ->
            val console = stream.console
            when {
                !touchToHost -> 0
                console != null -> console.sendTouchEvent(type, id, x, y, pressure, 0f, 0f, MoonBridge.LI_ROT_UNKNOWN)
                else -> stream.liveConnection?.sendTouchEvent(type, id, x, y, pressure) ?: MoonBridge.LI_ERR_UNSUPPORTED
            }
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

    /** The pointer is held for the PC now: captured, and no Delos keyboard is up whose keys the mouse must reach. */
    val pointerCaptured: Boolean get() = captured && !keyboard.shown

    /** The local cursor shows over the stream while the mouse is not captured (the menu's cursor toggle). */
    var localCursorVisible by mutableStateOf(false)
        private set

    private val pressedButtons = HashSet<Int>()

    /**
     * The connection runs: the pad is forwarded and the mouse mode of the settings applies. A PlayStation stream takes the pads itself
     * ([padSink]) and has no mouse: the touch screen is the touchpad ([touchMode] 0, multi-touch) or off (4), as on Android.
     */
    fun connectionStarted(sessionId: String, padSink: ConsolePadSink? = null, touchMode: Int? = null) {
        consolePads = padSink
        val prefs = stream.prefConfig
        localCursorVisible = prefs.enableMouseLocalCursor
        captured = padSink == null && !prefs.absoluteMouseMode
        forwarding = true
        // Before the first pad is announced: its arrival tells the PC of its gyroscope and accelerometer only as the settings allow
        SdlController.setPadOptions(prefs)
        // A wired DualSense arrives with waveform haptics (Vibepollo 0x5601) while the DualSense USB setting is on
        SdlController.setVoiceCoils(prefs.dualSenseUsb)
        if (padSink != null) SdlController.setPadSink(padSink)
        SdlController.setStreamingForwarding(true, sessionId, prefs.multiController)
        SdlController.setStreamButtons(homeTaps = !homeIsGuide, shareTaken = shareIsScreenshot)
        touchScreen.applyMouseMode(touchMode ?: StreamTouch.savedMouseMode(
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
        keyboard.release()
        if (forwarding) {
            SdlController.setStreamingForwarding(false)
            // A console stream's pads were released to it above; the PC's core takes them again
            if (stream.console != null) SdlController.setPadSink(null)
        }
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

    /** Every key and button the PC holds is let go (the window lost the focus, or the HDR stream window took it). */
    fun focusLost() {
        releaseAll()
        // Else a latched button would stay down in the game for as long as the player is away
        stream.touchControls?.release()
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
        // Its held keys and latched modifiers show as let go too (StreamKeyHandler.releaseHeldKeys)
        if (keyboard.shown) keyboard.state.letGo()
        releaseHeld()
        rightAlt.release()
        pressedButtons.clear()
        if (menuButtons.reset()) syncPad()
    }

    /**
     * The pads are at rest for the PC: the menu or the Delos keyboard owns them (ControllerHandler.setInputSuspended), input is blocked
     * or the window is in the background (m4).
     */
    internal val padsHeld: Boolean get() = inputAway || keyboard.shown

    /** The whole input belongs to something else: the touch controls rest too, which stay the stream's under the DELOS keyboard. */
    internal val inputAway: Boolean get() = blocked || !windowFocused || stream.menu?.isOpen == true

    /** The pad's state for SDL's forwarding: at rest while [padsHeld], Guide as PadMenuButtons decided. */
    fun syncPad() {
        if (!forwarding) return
        SdlController.setStreamInput(held = padsHeld, controlsHeld = inputAway, guide = menuButtons.guideDown, guideInstance = menuButtons.guidePad)
    }

    /** Whether the PC gets the mouse now (not while the loader, the menu or an exit is on screen). */
    val mouseToHost: Boolean get() = !blocked && stream.liveConnection != null && stream.menu?.isOpen != true && !stream.isLoaderCancellable

    /** Whether the stream gets the touch screen's fingers now: the PC's touches or mouse, a console's touchpad. */
    val touchToHost: Boolean get() = !blocked && stream.streaming && stream.menu?.isOpen != true && !stream.isLoaderCancellable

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
        val shortcut = (WindowsKeyCode.modifiers(awt.modifiersEx) or combos.modifiers) and SHORTCUT_MODIFIERS != 0
        when (val key = hostKeys.translate(LinuxKeyTranslator.xKeyCode(awt), awt.keyCode, awt.keyLocation, awt.keyChar, down, shortcut)) {
            // StreamKeyHandler: the text goes before the repeat check (the PC does not repeat text), its release sends nothing
            is HostKey.Text -> if (down) live.sendUtf8Text(key.text)
            // Repeats are dropped: the PC repeats a held key itself (StreamKeyHandler.handleKeyDown); "Right Alt as Meta" maps the key
            is HostKey.Virtual -> if (!down || event.repeatCount == 0) {
                val (code, modifiers) = rightAlt.map(key.code, down, WindowsKeyCode.modifiers(awt.modifiersEx) or combos.modifiers)
                live.sendKey(code, down, modifiers, nonNormalized = !key.normalized)
            }
            null -> Unit
        }
        return true
    }

    /**
     * Text the HDR stream window's input method typed (SDL's text input): while Steam's on-screen keyboard is open it reaches the PC as
     * UTF-8 and the keys that typed it do not ([com.limelight.desktop.input.TypedKeys]); else those keys went by their place and the
     * text is not sent again.
     */
    fun onText(text: String) {
        if (blocked || stream.menu?.isOpen == true || !com.limelight.desktop.input.GamescopeFocus.steamKeyboard) return
        stream.liveConnection?.sendUtf8Text(text)
    }

    /**
     * A key of the Delos keyboard ([keyboard], Android's key code): StreamKeyHandler's path for it (KeyBoardLayoutController.sendKeyEvent),
     * the Ctrl+Alt+Shift combos included, then KeyboardTranslator's virtual key, with the modifiers held so far and as a key named by the
     * layout (it has no place on a keyboard).
     */
    fun onScreenKey(code: Int, down: Boolean) {
        if (blocked) return
        if (combos.onKey(code, down, StreamKeyCombos.modifierMaskOf(code))) return
        val live = stream.liveConnection ?: return
        val vk = AndroidKeyTranslator.windowsKeyCode(code)
        if (vk == 0) return
        live.sendKey(vk, down, AndroidKeyTranslator.applyKeySpecificModifiers(code, combos.modifiers), nonNormalized = true)
    }

    /** The stream menu opens (a Guide or Back tap, the keyboard's Ctrl+Alt+Shift+M). */
    private fun openMenu() {
        stream.menu?.show()
        syncPad()
    }

    /** A pad button as Android's key event (PadInput). The pad's own state reaches the PC through SDL, not through here. */
    fun onPadKey(event: KeyEvent) {
        ControllerGlyphs.key(event)
        if (cancelLoaderOnKey(event)) return
        if (blocked) return
        val menu = stream.menu
        val menuWasOpen = menu?.isOpen == true
        if (menu != null && menu.onExternalKey(event)) {
            // Start held with the button the menu took is its shortcut, not the keyboard's Close (DelosStreamActivity.menuTook)
            if (keyboard.shown) keyboard.state.menuTookKey()
            syncPad()
            return
        }
        if (menuWasOpen || !stream.streaming) return
        // The Delos keyboard owns the pad while it is up (StreamKeyHandler: before the controller handler)
        if (keyboard.shown && keyboard.onControllerKey(event)) return
        if (event.keyCode == ShellKeyMap.KEYCODE_SHARE) {
            // Before the first picture there is none to save, and an input-only stream has none at all
            if (shareIsScreenshot && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && !stream.isInputOnly && !keyboard.shown &&
                stream.firstPictureShown()) menu?.takeScreenshot()
            return
        }
        val prefs = stream.prefConfig
        // A console has no mouse and no Windows: holding Start never turns mouse emulation on, Back is the console's own button (ControllerHandler)
        val console = stream.console != null
        menuButtons.onKey(event.keyCode, event.action == KeyEvent.ACTION_DOWN, event.repeatCount, event.isCanceled,
            event.deviceId - com.limelight.desktop.input.PadInput.PAD_ID_BASE,
            console, homeIsGuide, prefs.mouseEmulation && !console)
    }

    /** ControllerHandler.tapGuide on a console (the stream menu's XBOX button): its button for a moment, whether a pad is connected or not. */
    fun tapGuide() {
        val pads = consolePads ?: return
        if (blocked || !stream.streaming) return
        pads.press(ControllerPacket.SPECIAL_BUTTON_FLAG)
        Timer(PadMenuButtons.GUIDE_TAP_PULSE_MS) { pads.press(0) }.apply { isRepeats = false; start() }
    }

    /** Where a console stream's pads go; null on a PC stream. */
    private var consolePads: ConsolePadSink? = null

    /** SDL instances of the pads in mouse emulation. */
    private val mouseEmulating = HashSet<Int>()

    /** ControllerHandler.toggleMouseEmulation: the pad [pad] becomes a mouse for the PC, or a pad again, with a toast. */
    private fun toggleMouseEmulation(pad: Int) {
        // A console has no mouse (ControllerHandler: never on a console's stream)
        if (stream.console != null) return
        val on = mouseEmulating.add(pad) || !mouseEmulating.remove(pad)
        SdlController.setMouseEmulation(pad, on, stream.prefConfig.analogStickForScrolling.ordinal)
        com.limelight.utils.DelosToast.show(stream, if (on) com.limelight.R.string.stream_mouse_emulation_on
            else com.limelight.R.string.stream_mouse_emulation_off, com.limelight.utils.DelosToast.SHORT)
    }

    /** A Steam Deck back button ([index] 0..3) of the pad [deviceId] (PadInput): a press runs its shortcut ([PadMenuButtons.DECK_BACK_BUTTONS]). */
    fun onPaddle(deviceId: Int, index: Int, down: Boolean) {
        if (blocked || !stream.streaming) return
        menuButtons.onPaddle(index, down, deviceId - com.limelight.desktop.input.PadInput.PAD_ID_BASE, stream.menu?.isOpen == true)
    }

    /**
     * A finger on the stream (StreamScreen), DelosStreamActivity.dispatchTouchEvent's swipe check: returns whether the swipe up that
     * opens the menu took it. Pending touches reach the PC; once the swipe is recognized what the finger holds on the PC is let go
     * (Android cancels the touch's targets) and the menu opens. Beside the touch [controls] the swipe begins in their free middle, and the
     * first finger there is none of theirs, whatever becomes of it.
     */
    fun touch(kind: StreamTouchSwipe.Kind, fingersDown: Int, x: Float, y: Float, height: Int, density: Float, controls: GeranosControls? = null): Boolean {
        if (kind == StreamTouchSwipe.Kind.PRESS && fingersDown <= 1) swipeMayOpen = swipeOpensMenu()
        if (blocked || !swipeMayOpen || stream.loaderShowing || height <= 0) return false
        val beside = if (kind == StreamTouchSwipe.Kind.PRESS && fingersDown <= 1) controls?.beginsMenuSwipe(x, y, StreamTouchSwipe.deadEdge(density)) else null
        val decision = swipe.onTouch(kind, fingersDown, x, y, height, density, beside)
        if (beside == true) return true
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
        if (!touchToHost) return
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

    // The mouse and the touch screen (StreamVideo's pointer, in view pixels). While a pad's own trackpad drives the PC's mouse or wheel
    // (the Steam Deck's, SdlController.trackpadOwner), the window's pointer motion and wheel are Steam's copy of the same finger (its
    // desktop layout makes the trackpads a mouse too) and are dropped, so the PC never gets the finger twice.

    /**
     * The pointer is at ([x], [y]) of a [viewWidth] × [viewHeight] video view showing a [frameWidth] × [frameHeight] picture. A captured
     * mouse has no position: what comes here then is Compose's own move under a pointer that stands still, one for each change of the
     * interface (the statistics: every second). Sent, it took a game's camera back (DELOS-STREAM/DELOS-linux#56).
     */
    fun pointerAt(x: Float, y: Float, viewWidth: Float, viewHeight: Float, frameWidth: Int, frameHeight: Int, mode: PreferenceConfiguration.ScaleMode) {
        if (pointerCaptured || !mouseToHost || SdlController.trackpadOwner() and SdlController.TRACKPAD_MOUSE != 0) return
        val live = stream.liveConnection ?: return
        val point = VideoPointerMapper.map(x, y, viewWidth, viewHeight, frameWidth, frameHeight, mode, stream.prefConfig.alignDisplayTopCenter) ?: return
        live.sendMousePosition(point.x, point.y, frameWidth, frameHeight)
    }

    /** The window's captured motion by ([dx], [dy]) client pixels. */
    fun pointerMoved(dx: Int, dy: Int) {
        if (SdlController.trackpadOwner() and SdlController.TRACKPAD_MOUSE != 0) return
        moveToHost(dx, dy)
    }

    private fun moveToHost(dx: Int, dy: Int) {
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

    /** The window's wheel, in 120ths of a notch: [vertical] positive up, [horizontal] positive right. */
    fun scroll(vertical: Int, horizontal: Int) {
        if (SdlController.trackpadOwner() and SdlController.TRACKPAD_WHEEL != 0) return
        scrollToHost(vertical, horizontal)
    }

    private fun scrollToHost(vertical: Int, horizontal: Int) {
        if (!mouseToHost) return
        val live = stream.liveConnection ?: return
        live.sendMouseScroll(vertical)
        live.sendMouseHScroll(horizontal)
    }

    companion object {
        /** ControllerHandler.TASK_VIEW_KEYS: Win+Tab (VK_LWIN, VK_TAB). */
        private val TASK_VIEW_KEYS = shortArrayOf(0x5B, 0x09)
        /** The modifiers of a shortcut, whose keys reach the PC as keys even from Steam's on-screen keyboard. */
        private const val SHORTCUT_MODIFIERS = StreamKeyCombos.MODIFIER_CTRL or StreamKeyCombos.MODIFIER_ALT or StreamKeyCombos.MODIFIER_META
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
 * cursor), and on a desktop, which has no Back key for the stream menu, M (the menu, [StreamMenuKeyboard]). The combo's key down is the client's, every key down until the modifiers are up is eaten (their releases pass, the PC saw
 * the presses), and [act] runs with the combo's key once all modifiers are up.
 */
internal class StreamKeyCombos(private val act: (keyCode: Int) -> Unit) {
    private var heldModifiers = 0
    private var comboKey = ShellKeys.KEYCODE_UNKNOWN

    /** The Moonlight modifier flags held now (StreamKeyHandler.modifierFlags), the keyboard's and the Delos keyboard's. */
    val modifiers: Int get() = heldModifiers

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
        private val COMBO_KEYS = setOf(ShellKeys.KEYCODE_Z, ShellKeys.KEYCODE_Q, ShellKeys.KEYCODE_C, StreamMenuKeyboard.KEY)

        /** The Moonlight modifier flag of Android's key [keyCode] (StreamKeyHandler.handleSpecialKeys); 0 for a key that is not a modifier. */
        fun modifierMaskOf(keyCode: Int): Int = when (keyCode) {
            ShellKeys.KEYCODE_SHIFT_LEFT, ShellKeys.KEYCODE_SHIFT_RIGHT -> MODIFIER_SHIFT
            ShellKeys.KEYCODE_CTRL_LEFT, ShellKeys.KEYCODE_CTRL_RIGHT -> MODIFIER_CTRL
            ShellKeys.KEYCODE_ALT_LEFT, ShellKeys.KEYCODE_ALT_RIGHT -> MODIFIER_ALT
            ShellKeys.KEYCODE_META_LEFT, ShellKeys.KEYCODE_META_RIGHT -> MODIFIER_META
            else -> 0
        }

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

/** How many controllers are there: built in, on USB or Bluetooth, and Steam's virtual ones. */
internal fun controllers(): Int = com.limelight.shell.platform.InputDevice.run {
    getDeviceIds().count { getDevice(it)?.supportsSource(SOURCE_GAMEPAD) == true }
}
