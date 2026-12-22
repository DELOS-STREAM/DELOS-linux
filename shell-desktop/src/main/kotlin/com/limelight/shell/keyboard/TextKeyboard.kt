@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.limelight.shell.keyboard

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.PlatformTextInputSession
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.ui.ControllerGlyphs
import com.limelight.shell.ui.InputKind

/** The text field the keyboard types into: what it holds and the edits a key makes ([typeKey]). */
interface TextEditor {
    val text: String
    val selection: TextRange
    /** Replaces the selection with [text] (typing over it), the cursor after it. */
    fun commit(text: String)
    /** Deletes [before] code points before the cursor and [after] after it. */
    fun delete(before: Int, after: Int)
    fun select(index: Int)
    /** The field's action key (Done, Go): what Enter does on Android's keyboard. */
    fun action()
}

/**
 * What a key of the Delos keyboard does to a text field ([editor]) when it goes down: a character key types its character as the keys show
 * it ([keyLabel]: Shift and Caps Lock, US legends), Space a space, Backspace and Del delete (the selection first), the arrows, Home and End
 * move the cursor, Enter is the field's action. Keys that mean nothing in a single-line field (Tab, Esc, F1 to F12, Page Up and Down, Up
 * and Down, the modifiers) do nothing, and nothing is typed while Ctrl, Alt or Win is latched (a shortcut, not text).
 */
internal fun typeKey(editor: TextEditor, code: Int, shift: Boolean, caps: Boolean, commandLatched: Boolean) {
    val selection = editor.selection
    val text = editor.text
    when (code) {
        ShellKeys.KEYCODE_DEL -> if (selection.collapsed) editor.delete(1, 0) else editor.commit("")
        ShellKeys.KEYCODE_FORWARD_DEL -> if (selection.collapsed) editor.delete(0, 1) else editor.commit("")
        ShellKeys.KEYCODE_DPAD_LEFT -> editor.select(if (selection.collapsed) previous(text, selection.start) else selection.min)
        ShellKeys.KEYCODE_DPAD_RIGHT -> editor.select(if (selection.collapsed) next(text, selection.end) else selection.max)
        ShellKeys.KEYCODE_MOVE_HOME -> editor.select(0)
        ShellKeys.KEYCODE_MOVE_END -> editor.select(text.length)
        ShellKeys.KEYCODE_ENTER -> editor.action()
        ShellKeys.KEYCODE_SPACE -> if (!commandLatched) editor.commit(" ")
        else -> if (!commandLatched) typedText(code, shift, caps)?.let(editor::commit)
    }
}

/** The character a key types, null for a key that types none (F1, Tab, a modifier). */
internal fun typedText(code: Int, shift: Boolean, caps: Boolean): String? {
    val key = FullKeyboardKeys.rows.asSequence().flatten().firstOrNull { it.code == code } ?: return null
    if (key.kind != KeyKind.CHAR || (key.glyph != KeyGlyph.STACKED && key.legend.length != 1)) return null
    return keyLabel(key, shift, caps).primary
}

private fun previous(text: String, index: Int): Int =
    if (index <= 0) 0 else if (index >= 2 && Character.isLowSurrogate(text[index - 1]) && Character.isHighSurrogate(text[index - 2])) index - 2 else index - 1

private fun next(text: String, index: Int): Int =
    if (index >= text.length) text.length
    else if (index + 1 < text.length && Character.isHighSurrogate(text[index]) && Character.isLowSurrogate(text[index + 1])) index + 2 else index + 1

/**
 * The Delos keyboard for the shell's text fields on a desktop, which has no system on-screen keyboard: on Android pressing A on a field or
 * tapping it opens the system keyboard (Controls.kt, TextFieldPill), here a field that starts its input method while a controller or a
 * finger is the input ([showFor]) shows the Delos keyboard at the bottom of the window, and its keys edit that field
 * (DELOS-STREAM/DELOS-linux#8). A field opened with the mouse or a keyboard shows none: that player types on the keyboard. Start, Back,
 * the Hide key and leaving the field close it; the field's own SoftwareKeyboardController.show (A again) opens it again.
 */
@Stable
class TextKeyboard(
    private val showFor: () -> Boolean = { ControllerGlyphs.kind == InputKind.CONTROLLER || ControllerGlyphs.kind == InputKind.TOUCH },
) : FullKeyboardHost {
    val state = FullKeyboardState(this)

    /** The field being edited, null when none has an input method running. */
    private var editor by mutableStateOf<TextEditor?>(null)

    /** How tall the keyboard is on screen, in window pixels (0 while hidden): what [com.limelight.shell.ui.ImeAvoidance] moves fields above. */
    var heightPx by mutableIntStateOf(0)

    /** The keyboard is up: it takes the pad's keys ([onControllerKey]). */
    val open: Boolean get() = state.open

    /** A text field started its input method (focus by A, a tap or a click): the keyboard shows when a controller or a finger did it. */
    fun started(editor: TextEditor) {
        this.editor = editor
        if (showFor()) state.show()
    }

    /** The field's input method ended (the focus left it): the keyboard goes with it. */
    fun ended(editor: TextEditor) {
        if (this.editor !== editor) return
        this.editor = null
        state.hide()
    }

    /** The field asks for the keyboard again (A on a field already being edited). */
    fun show() {
        if (editor != null && showFor()) state.show()
    }

    fun hide() = state.hide()

    /** A pad key while the keyboard is up: it moves the focus, presses, closes; always consumed. False when the keyboard is down. */
    fun onControllerKey(event: KeyEvent): Boolean = state.open && state.onControllerKey(event)

    // FullKeyboardHost: the keys edit the field instead of reaching a PC

    override val stickyModifiers: Boolean get() = false

    override fun sendKey(code: Int, down: Boolean) {
        val target = editor ?: return
        if (!down) return
        val command = state.latched.any { isModifierCode(it) && !isShiftCode(it) }
        typeKey(target, code, state.shifted, state.capsOn, command)
    }

    override fun haptic(haptic: KeyHaptic) = Unit

    override fun close() = state.hide()
}

/** The shell's [TextKeyboard] (DELOS for Linux provides it at the root): [com.limelight.shell.ui.ImeWindow] reads how much it covers. */
val LocalTextKeyboard = staticCompositionLocalOf<TextKeyboard?> { null }

/**
 * Hands every text field's input method in [content] to [keyboard] as well as to the desktop's own input method (a hardware keyboard
 * still types), and makes the fields' SoftwareKeyboardController show and hide it.
 */
@Composable
fun TextKeyboardHost(keyboard: TextKeyboard, content: @Composable () -> Unit) {
    val platform = LocalSoftwareKeyboardController.current
    val interceptor = remember(keyboard) {
        object : PlatformTextInputInterceptor {
            override suspend fun interceptStartInputMethod(request: PlatformTextInputMethodRequest, nextHandler: PlatformTextInputSession): Nothing {
                val editor = RequestEditor(request)
                keyboard.started(editor)
                try {
                    nextHandler.startInputMethod(request)
                } finally {
                    keyboard.ended(editor)
                }
            }
        }
    }
    val controller = remember(keyboard, platform) {
        object : SoftwareKeyboardController {
            override fun show() {
                keyboard.show()
                platform?.show()
            }

            override fun hide() {
                keyboard.hide()
                platform?.hide()
            }
        }
    }
    InterceptPlatformTextInput(interceptor) {
        CompositionLocalProvider(LocalSoftwareKeyboardController provides controller, LocalTextKeyboard provides keyboard, content = content)
    }
}

/** A Compose text field's input method request as the [TextEditor] the keys edit. */
private class RequestEditor(private val request: PlatformTextInputMethodRequest) : TextEditor {
    override val text: String get() = request.state.toString()
    override val selection: TextRange get() = request.state.selection
    override fun commit(text: String) = request.editText { commitText(text, 1) }
    override fun delete(before: Int, after: Int) = request.editText { deleteSurroundingTextInCodePoints(before, after) }
    override fun select(index: Int) = request.editText { setSelection(index, index) }
    override fun action() { request.onImeAction?.invoke(request.imeOptions.imeAction) }
}
