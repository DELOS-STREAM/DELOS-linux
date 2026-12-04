// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import com.limelight.desktop.LinuxShell
import com.limelight.diag.DiagLog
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
 * ([SdlController], [PadInput]) and fill the platform's [InputDevice] list.
 */
class LinuxInput(private val window: Window, private val shell: LinuxShell) : AutoCloseable {
    private val keyboard = KeyEventDispatcher(::onAwtKey)
    private val mouse = AWTEventListener(::onAwtMouse)
    private val pads = PadInput()
    @Volatile private var running = true
    private var padThread: Thread? = null

    /** Keys held down (Android key code to the time it went down), for the repeat count of AWT's auto-repeat. */
    private val keysDown = HashMap<Int, Long>()
    private val keyRepeats = HashMap<Int, Int>()
    /** A B (Android's BACK fallback) went down and nothing took it: its release goes back. Per device. */
    private val backPending = HashSet<Int>()

    fun start() {
        InputDevice.add(InputDevice(KEYBOARD_ID, "Keyboard", InputDevice.SOURCE_KEYBOARD, keyboardType = InputDevice.KEYBOARD_TYPE_ALPHABETIC)) // l10n-ignore
        InputDevice.add(InputDevice(MOUSE_ID, "Mouse", InputDevice.SOURCE_MOUSE)) // l10n-ignore
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(keyboard)
        Toolkit.getDefaultToolkit().addAWTEventListener(mouse,
            AWTEvent.MOUSE_EVENT_MASK or AWTEvent.MOUSE_MOTION_EVENT_MASK or AWTEvent.MOUSE_WHEEL_EVENT_MASK)
        padThread = Thread(::pollPads, "DELOS controllers").apply { isDaemon = true; start() }
    }

    override fun close() {
        running = false
        // SDL is shut down on the pad thread (finally in pollPads) before the process exits: a pad thread still inside SDL
        // while the JVM unloads ended every exit with "pure virtual method called" and SIGABRT (a crash report on KDE)
        padThread?.takeIf { it !== Thread.currentThread() }?.join(PAD_STOP_MS)
        KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(keyboard)
        Toolkit.getDefaultToolkit().removeAWTEventListener(mouse)
    }

    private fun onAwtKey(event: AwtKeyEvent): Boolean {
        // Our own events, typed characters (text input) and other windows' keys pass as they are
        if (event is ShellAwtKeyEvent || event.id == AwtKeyEvent.KEY_TYPED) return false
        if (KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow !== window) return false
        val keyCode = ShellKeyMap.fromAwt(event.keyCode, event.keyLocation)
        val down = event.id == AwtKeyEvent.KEY_PRESSED
        val now = SystemClock.uptimeMillis()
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
        val forward = shell.dispatchKey(platform, typing()) ?: return true
        deliver(forward, event)
        return true
    }

    /**
     * Hands [event] to the focused element as a Compose key event. A key the shell did not change keeps AWT's own fields (its
     * character, location and modifiers); a key it turned into a pad button, and a pad's own button, is the Compose key of that button.
     */
    private fun deliver(event: KeyEvent, original: AwtKeyEvent?) {
        val target: Component = KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner ?: return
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
        if (event.keyCode != ShellKeys.KEYCODE_BUTTON_B && event.keyCode != ShellKeys.KEYCODE_BACK) return
        if (down) {
            if (event.repeatCount == 0 && !awt.isConsumed) backPending += event.deviceId
            else if (awt.isConsumed) backPending -= event.deviceId
        } else if (backPending.remove(event.deviceId) && !awt.isConsumed && !event.isCanceled) {
            shell.back.back()
        }
    }

    /** Whether a text field has the keyboard: Compose for Desktop takes text input (an input method) only then. */
    private fun typing(): Boolean = KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner?.inputMethodRequests != null

    private fun onAwtMouse(event: AWTEvent) {
        if (event !is MouseEvent || (event.source as? Component)?.let(javax.swing.SwingUtilities::getWindowAncestor) !== window) return
        val action = when {
            event is MouseWheelEvent -> MotionEvent.ACTION_SCROLL
            event.id == MouseEvent.MOUSE_PRESSED -> MotionEvent.ACTION_DOWN
            event.id == MouseEvent.MOUSE_MOVED -> MotionEvent.ACTION_HOVER_MOVE
            event.id == MouseEvent.MOUSE_DRAGGED -> MotionEvent.ACTION_MOVE
            else -> return
        }
        shell.pointer(MotionEvent(action, InputDevice.SOURCE_MOUSE, MOUSE_ID, toolTypes = intArrayOf(MotionEvent.TOOL_TYPE_MOUSE)),
            touch = action == MotionEvent.ACTION_DOWN)
    }

    /** SDL's controllers, polled on their own thread (SDL wants one thread); what they mean goes to the window's thread. */
    private fun pollPads() {
        if (!SdlController.initialize()) {
            DiagLog.w("Input", "SDL game controller support is unavailable; controllers will not work") // l10n-ignore
            return
        }
        try {
            while (running) {
                val now = SystemClock.uptimeMillis()
                val out = SdlController.poll().flatMap { pads.handle(it, now) } + pads.tick(now)
                if (out.isNotEmpty()) EventQueue.invokeLater { out.forEach(::onPad) }
                Thread.sleep(PAD_POLL_MS)
            }
        } catch (_: InterruptedException) {
        } finally {
            SdlController.close()
        }
    }

    private fun onPad(output: PadInput.Output) {
        when (output) {
            is PadInput.Output.Added -> InputDevice.add(output.device)
            is PadInput.Output.Removed -> InputDevice.remove(output.id)
            is PadInput.Output.Motion -> if (window.isFocused) shell.padMotion(output.event)
            // Like Android, keys go to the focused window only (a stream's worker window has the pad then)
            is PadInput.Output.Key -> if (window.isFocused) shell.dispatchKey(output.event, typing())?.let { deliver(it, null) }
        }
    }

    private fun metaState(modifiers: Int): Int =
        (if (modifiers and InputEvent.SHIFT_DOWN_MASK != 0) KeyEvent.META_SHIFT_ON else 0) or
            (if (modifiers and InputEvent.ALT_DOWN_MASK != 0) KeyEvent.META_ALT_ON else 0) or
            (if (modifiers and InputEvent.CTRL_DOWN_MASK != 0) KeyEvent.META_CTRL_ON else 0) or
            (if (modifiers and InputEvent.META_DOWN_MASK != 0) LinuxShell.META_META_ON else 0)

    companion object {
        const val KEYBOARD_ID = 1
        const val MOUSE_ID = 2
        const val PAD_STOP_MS = 1_000L

        /** How often SDL is asked for controller events (about two polls per 120 Hz frame). */
        private const val PAD_POLL_MS = 4L
    }
}
