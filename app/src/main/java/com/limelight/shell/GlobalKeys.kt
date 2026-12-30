package com.limelight.shell

import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.platform.KeyEvent

/**
 * Gamepad buttons that work everywhere in the shell, independent of the focused element: the two top
 * menu buttons, X and the shoulder buttons. The activity feeds every key event through [dispatch]
 * before the normal (focus) dispatch.
 */
class GlobalKeys {
    /** Handles a key-up of one of [KEYS]. */
    var listener: ((keyCode: Int) -> Unit)? = null

    /** Y runs the action of the visible toast (Undo) first, wherever the shell is; nothing else reacts to Y then. */
    var canUndo: () -> Boolean = { false }
    var onUndo: (() -> Unit)? = null

    /** Y opens settings search only while the settings screen accepts input. */
    var canSearch: () -> Boolean = { false }
    var onSearch: (() -> Unit)? = null

    /** Y toggles the library filters on the home screen (and closes them while they are open). */
    var canFilter: () -> Boolean = { false }
    var onFilter: (() -> Unit)? = null

    /** While set, every key goes here first (recording the stream menu buttons, the tutorial); true consumes it. */
    var capture: ((KeyEvent) -> Boolean)? = null

    /**
     * The [capture] gets keys after the activity's maps (a keyboard's and a TV remote's keys as pad buttons, holding a remote's OK as
     * X), as the tutorial needs; false (recording a button) gets the raw key.
     */
    var captureMapped = false

    /** While a first-use hint shows: B (and the system's Back where it is not what the hint teaches) closes it first; true consumes. */
    var hint: ((KeyEvent) -> Boolean)? = null

    /** A press of the D-pad while nothing has the focus gives it back ([ScreenFocus]); true: it did, and the press moves nothing. */
    var onDirection: (() -> Boolean)? = null

    /** Returns whether the event was consumed: both edges are, so no fallback key is synthesized. */
    fun dispatch(event: KeyEvent): Boolean {
        hint?.let { if (it(event)) return true }
        capture?.let { if (it(event)) return true }
        if (event.keyCode == ShellKeys.KEYCODE_BUTTON_Y) {
            val undo = onUndo?.takeIf { canUndo() }
            val search = onSearch?.takeIf { undo == null && canSearch() }
            val filter = onFilter?.takeIf { undo == null && search == null && canFilter() }
            val action = undo ?: search ?: filter ?: return false
            if (event.action == KeyEvent.ACTION_UP && event.repeatCount == 0 && !event.isCanceled) action()
            return true
        }
        if (event.keyCode in DIRECTIONS) return event.action == KeyEvent.ACTION_DOWN && onDirection?.invoke() == true
        if (event.keyCode !in KEYS) return false
        val l = listener ?: return false
        if (event.keyCode == ShellKeys.KEYCODE_BUTTON_L2 || event.keyCode == ShellKeys.KEYCODE_BUTTON_R2) {
            if (pulls.key(event.deviceId, event.keyCode, event.action == KeyEvent.ACTION_DOWN)) l(event.keyCode)
            return true
        }
        if (event.action == KeyEvent.ACTION_UP && event.repeatCount == 0) l(event.keyCode)
        return true
    }

    private val pulls = TriggerPulls()

    /** How far the triggers of the pad [device] are pulled (0 to 1): many pads send them as axes alone, others as axes and keys ([TriggerPulls]). */
    fun triggers(device: Int, left: Float, right: Float) {
        val l = pulls.axis(device, ShellKeys.KEYCODE_BUTTON_L2, left)
        val r = pulls.axis(device, ShellKeys.KEYCODE_BUTTON_R2, right)
        // What takes the keys itself (a recording, the tutorial) takes the triggers' keys too
        if (capture != null) return
        if (l) listener?.invoke(ShellKeys.KEYCODE_BUTTON_L2)
        if (r) listener?.invoke(ShellKeys.KEYCODE_BUTTON_R2)
    }

    companion object {
        private val DIRECTIONS = ShellKeys.KEYCODE_DPAD_UP..ShellKeys.KEYCODE_DPAD_RIGHT

        val KEYS = setOf(
            ShellKeys.KEYCODE_BUTTON_SELECT, ShellKeys.KEYCODE_BUTTON_START, ShellKeys.KEYCODE_BUTTON_X,
            ShellKeys.KEYCODE_BUTTON_L1, ShellKeys.KEYCODE_BUTTON_R1, ShellKeys.KEYCODE_BUTTON_L2, ShellKeys.KEYCODE_BUTTON_R2,
        )

        /**
         * The shell's keyboard map (docs/GUI.md, "Keyboard and pointer"): the pad button a hardware keyboard's [keyCode] stands for, or
         * null for a key the shell leaves alone. The arrows are the D-pad already, and W, A, S, D are the D-pad too (up, left, down,
         * right: the gamer's standard, owner 2026-12-16). Return, Enter and Space are A, Esc is B, Tab the left menu button (the side
         * menu), O and the menu key are X (the context menu, a screen's X action), F is Y (filter, search, Undo), [ and ] are L1 and R1
         * (the tabs). While a text field is [typing] only Esc is mapped (letters, W A S D included, Space and Enter are the field's); a
         * key with Ctrl, Alt or Meta ([modified]) never is. The stream has its own key handling: none of this reaches a game.
         */
        fun keyboardButton(keyCode: Int, typing: Boolean, modified: Boolean): Int? {
            if (modified) return null
            if (keyCode == ShellKeys.KEYCODE_ESCAPE) return ShellKeys.KEYCODE_BUTTON_B
            if (typing) return null
            return when (keyCode) {
                ShellKeys.KEYCODE_ENTER, ShellKeys.KEYCODE_NUMPAD_ENTER, ShellKeys.KEYCODE_SPACE -> ShellKeys.KEYCODE_BUTTON_A
                ShellKeys.KEYCODE_TAB -> ShellKeys.KEYCODE_BUTTON_SELECT
                ShellKeys.KEYCODE_O, ShellKeys.KEYCODE_MENU -> ShellKeys.KEYCODE_BUTTON_X
                ShellKeys.KEYCODE_F -> ShellKeys.KEYCODE_BUTTON_Y
                ShellKeys.KEYCODE_LEFT_BRACKET -> ShellKeys.KEYCODE_BUTTON_L1
                ShellKeys.KEYCODE_RIGHT_BRACKET -> ShellKeys.KEYCODE_BUTTON_R1
                ShellKeys.KEYCODE_W -> ShellKeys.KEYCODE_DPAD_UP
                ShellKeys.KEYCODE_A -> ShellKeys.KEYCODE_DPAD_LEFT
                ShellKeys.KEYCODE_S -> ShellKeys.KEYCODE_DPAD_DOWN
                ShellKeys.KEYCODE_D -> ShellKeys.KEYCODE_DPAD_RIGHT
                else -> null
            }
        }

        /** Linux `BTN_SELECT`: the scan code of a pad's left menu button (View, Create, −). */
        private const val SCAN_BTN_SELECT = 314

        /**
         * The left menu button of a pad on an NVIDIA [shieldTv], whose key layout reports it as Back (issue #153): Select for the scan
         * code of that button, null for every other key. A real Back key and the Back that Android makes of an unused B carry their own
         * scan codes and stay Back. The stream does the same (`ControllerHandler.isShieldGamepadSelect`).
         */
        fun padButton(keyCode: Int, scanCode: Int, shieldTv: Boolean): Int? =
            if (shieldTv && keyCode == ShellKeys.KEYCODE_BACK && scanCode == SCAN_BTN_SELECT) ShellKeys.KEYCODE_BUTTON_SELECT else null

        /**
         * The shell's TV remote map (docs/gui/CONTROLS_AND_TEXT.md, "TV remote control"): the pad button a remote's [keyCode] stands
         * for, or null for a key the shell leaves alone. Menu and the blue key are X (the context menu, a screen's X action), as the
         * menu key of a keyboard is; the red key is Select (the left menu button, the side menu); the green key and Play/Pause are
         * Start (the right menu button); Channel and Page Up / Down are R1 / L1 (the tabs); the yellow key is Y. Info stays the TV's
         * (its picture and signal info, owner 2026-11-30). The activity applies it only to a TV remote on an Android TV. TCL's ≡ key
         * (vendor code 4514) never reaches apps: the TV opens its own menu.
         */
        fun remoteButton(keyCode: Int): Int? = when (keyCode) {
            ShellKeys.KEYCODE_MENU -> ShellKeys.KEYCODE_BUTTON_X
            ShellKeys.KEYCODE_MEDIA_PLAY_PAUSE, ShellKeys.KEYCODE_PROG_GREEN -> ShellKeys.KEYCODE_BUTTON_START
            ShellKeys.KEYCODE_PROG_RED -> ShellKeys.KEYCODE_BUTTON_SELECT
            ShellKeys.KEYCODE_CHANNEL_UP, ShellKeys.KEYCODE_PAGE_UP -> ShellKeys.KEYCODE_BUTTON_R1
            ShellKeys.KEYCODE_CHANNEL_DOWN, ShellKeys.KEYCODE_PAGE_DOWN -> ShellKeys.KEYCODE_BUTTON_L1
            ShellKeys.KEYCODE_PROG_YELLOW -> ShellKeys.KEYCODE_BUTTON_Y
            ShellKeys.KEYCODE_PROG_BLUE -> ShellKeys.KEYCODE_BUTTON_X
            else -> null
        }
    }
}
