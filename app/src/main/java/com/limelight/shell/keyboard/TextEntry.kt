package com.limelight.shell.keyboard

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.delete
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.TextRange
import com.limelight.shell.ui.InputKind

/** One text field being edited with the DELOS keyboard: what its bar shows, and where the bar flies from and back to. */
@Stable
class TextEntrySession(
    val text: TextFieldState,
    val icon: String,
    /** The bar's small label: what is being typed (the dialog's title, the search field's placeholder). */
    val label: String,
    val spec: TextFieldSpec,
    /** The field's box at rest, in window pixels. */
    val from: Rect,
    /** The field's action (Done): the next field, or the dialog's confirm. */
    internal val onDone: () -> Unit,
)

/**
 * The DELOS keyboard for the interface's own text fields (docs/gui/TEXT_KEYBOARD.md): a field activated with a controller or a TV remote
 * hands itself over ([open]) instead of starting the system's keyboard, so the two are never up together. The field's bar and the keys are
 * drawn by [TextKeyboardLayer]; the window hands its keys to [state] first while this is [open].
 *
 * A field that [open] refuses uses the system keyboard: no controller in use, a language without a layout (Japanese, Korean, Chinese), the
 * player's own choice ([systemKeyboard]), or a platform that does not draw this layer ([available]). Where there is no system keyboard at
 * all ([onlyKeyboard]) it opens for a finger too, and in every language: one without a layout types on the English one.
 */
@Stable
class TextEntry : TextInputHost {
    val state = TextInputState(this)

    /** Set by the platform that draws [TextKeyboardLayer] and routes its keys here. */
    var available = false

    /** The platform has no on-screen keyboard of its own (DELOS for Linux). */
    var onlyKeyboard = false

    /** The setting "Always use the system keyboard". */
    var systemKeyboard: () -> Boolean = { false }

    /** What the field that is edited, or that its bar is still flying back to; null when nothing of the keyboard is on screen. */
    var session by mutableStateOf<TextEntrySession?>(null)
        private set

    /** The field under the bar's flight does not show itself. */
    var fieldHidden by mutableStateOf(false)
        internal set

    /** What the bar would fly back to is gone (the dialog was confirmed or closed): it leaves with the keys. */
    var sourceGone by mutableStateOf(false)
        private set

    val isOpen: Boolean get() = state.open

    /** How far a dialog has stepped aside for the keyboard, 0 to 1. */
    internal val cover = Animatable(0f)

    /** How long A has been held on a letter with accents, 0 to 1: the ring round the hint's A. */
    internal val hold = Animatable(0f)

    /** Reads the clipboard for the Paste key. */
    var clipboard: () -> String? = { null }
    var onHaptic: (KeyHaptic) -> Unit = {}

    fun canOpen(input: InputKind, languageTag: String): Boolean = available && when (input) {
        InputKind.CONTROLLER -> onlyKeyboard || (!systemKeyboard() && layout(languageTag) != null)
        InputKind.TOUCH -> onlyKeyboard
        else -> false
    }

    private fun layout(languageTag: String): TextLayout? =
        TextLayouts.forTag(languageTag) ?: if (onlyKeyboard) TextLayouts.forTag("en") else null

    fun open(session: TextEntrySession, languageTag: String) {
        val layout = layout(languageTag) ?: return
        this.session = session
        sourceGone = false
        fieldHidden = true
        state.open(layout, session.spec, FieldTarget(session.text))
    }

    /** Whether [text]'s own field is hidden because its bar is on screen instead. */
    fun hides(text: TextFieldState): Boolean = fieldHidden && session?.text === text

    /** The field left the screen: nothing to type into and nothing to fly back to. */
    fun fieldGone(text: TextFieldState) {
        if (session?.text !== text) return
        sourceGone = true
        state.close()
    }

    /** Closes the keyboard without the field's action, as B on an empty field does. */
    fun cancel() = state.close()

    /** Closes the keyboard with the field's action, as Start does. */
    fun finish() {
        if (!state.open) return
        state.close()
        done()
    }

    /** The bar has landed (or faded): the keyboard is off the screen. */
    internal fun ended() {
        if (state.open) return
        session = null
        fieldHidden = false
        sourceGone = false
    }

    override fun done() {
        session?.onDone?.invoke()
    }

    override fun close() = Unit

    override fun paste() {
        clipboard()?.let(state::insert)
    }

    override fun haptic(haptic: KeyHaptic) = onHaptic(haptic)
}

/** The shell's [TextEntry]; null where text fields only have the system keyboard (the stream menu). */
val LocalTextEntry = staticCompositionLocalOf<TextEntry?> { null }

/** A Compose text field's state as what the keys edit. */
internal class FieldTarget(private val state: TextFieldState) : TextTarget {
    override val text: String get() = state.text.toString()
    override val selection: TextRange get() = state.selection

    override fun commit(text: String) = state.edit {
        val at = selection.min
        replace(at, selection.max, text)
        selection = TextRange(at + text.length)
    }

    override fun delete(before: Int, after: Int) = state.edit {
        val shown = asCharSequence()
        val start = shown.stepBack(selection.min, before)
        val end = shown.stepForward(selection.max, after)
        delete(selection.max, end)
        delete(start, selection.min)
        selection = TextRange(start)
    }

    override fun select(index: Int) = state.edit { selection = TextRange(index.coerceIn(0, length)) }

    private fun CharSequence.stepBack(from: Int, codePoints: Int): Int {
        var i = from
        repeat(codePoints) { if (i > 0) i -= if (i > 1 && this[i - 1].isLowSurrogate() && this[i - 2].isHighSurrogate()) 2 else 1 }
        return i
    }

    private fun CharSequence.stepForward(from: Int, codePoints: Int): Int {
        var i = from
        repeat(codePoints) { if (i < length) i += if (i + 1 < length && this[i].isHighSurrogate() && this[i + 1].isLowSurrogate()) 2 else 1 }
        return i
    }
}
