package com.limelight.shell.keyboard

import androidx.compose.ui.text.TextRange
import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.ShellKeys
import kotlin.test.Test
import kotlin.test.assertEquals

class TextKeyboardTest {
    /** A single-line field: its text, its selection and how often its action ran. */
    private class Field(var text0: String, var sel: TextRange = TextRange(text0.length)) : TextEditor {
        var actions = 0
        override val text get() = text0
        override val selection get() = sel
        override fun commit(text: String) {
            text0 = text0.substring(0, sel.min) + text + text0.substring(sel.max)
            sel = TextRange(sel.min + text.length)
        }
        override fun delete(before: Int, after: Int) {
            val start = (sel.start - before).coerceAtLeast(0)
            val end = (sel.end + after).coerceAtMost(text0.length)
            text0 = text0.substring(0, start) + text0.substring(end)
            sel = TextRange(start)
        }
        override fun select(index: Int) { sel = TextRange(index) }
        override fun action() { actions++ }
    }

    private fun Field.type(code: Int, shift: Boolean = false, caps: Boolean = false, command: Boolean = false) =
        typeKey(this, code, shift, caps, command)

    @Test
    fun `letters follow Shift and Caps Lock, digits and punctuation their shifted characters`() {
        val field = Field("")
        field.type(ShellKeys.KEYCODE_A)
        field.type(ShellKeys.KEYCODE_B, shift = true)
        field.type(ShellKeys.KEYCODE_C, caps = true)
        field.type(ShellKeys.KEYCODE_D, shift = true, caps = true)
        field.type(ShellKeys.KEYCODE_1)
        field.type(ShellKeys.KEYCODE_2, shift = true)
        field.type(ShellKeys.KEYCODE_MINUS)
        field.type(ShellKeys.KEYCODE_SLASH, shift = true)
        field.type(ShellKeys.KEYCODE_SPACE)
        assertEquals("aBCd1@-? ", field.text)
    }

    @Test
    fun `keys without a character type nothing, and a latched Ctrl or Alt types nothing`() {
        val field = Field("pc")
        listOf(ShellKeys.KEYCODE_F1, ShellKeys.KEYCODE_TAB, ShellKeys.KEYCODE_ESCAPE, ShellKeys.KEYCODE_SHIFT_LEFT, ShellKeys.KEYCODE_CAPS_LOCK,
            ShellKeys.KEYCODE_PAGE_UP, ShellKeys.KEYCODE_DPAD_UP, ShellKeys.KEYCODE_INSERT).forEach { field.type(it) }
        field.type(ShellKeys.KEYCODE_A, command = true)
        field.type(ShellKeys.KEYCODE_SPACE, command = true)
        assertEquals("pc", field.text)
        assertEquals(TextRange(2), field.selection)
    }

    @Test
    fun `Backspace and Del delete next to the cursor, or the selection`() {
        val field = Field("host", TextRange(2))
        field.type(ShellKeys.KEYCODE_DEL)
        assertEquals("hst", field.text)
        field.type(ShellKeys.KEYCODE_FORWARD_DEL)
        assertEquals("ht", field.text)
        val selected = Field("my host", TextRange(0, 3))
        selected.type(ShellKeys.KEYCODE_DEL)
        assertEquals("host", selected.text)
        val typedOver = Field("old", TextRange(0, 3))
        typedOver.type(ShellKeys.KEYCODE_N)
        assertEquals("n", typedOver.text)
    }

    @Test
    fun `the arrows, Home and End move the cursor, over a surrogate pair at once`() {
        val field = Field("a\uD83C\uDFAEb", TextRange(4))
        field.type(ShellKeys.KEYCODE_DPAD_LEFT)
        assertEquals(TextRange(3), field.selection)
        field.type(ShellKeys.KEYCODE_DPAD_LEFT)
        assertEquals(TextRange(1), field.selection)
        field.type(ShellKeys.KEYCODE_DPAD_RIGHT)
        assertEquals(TextRange(3), field.selection)
        field.type(ShellKeys.KEYCODE_MOVE_HOME)
        assertEquals(TextRange(0), field.selection)
        field.type(ShellKeys.KEYCODE_DPAD_LEFT)
        assertEquals(TextRange(0), field.selection)
        field.type(ShellKeys.KEYCODE_MOVE_END)
        assertEquals(TextRange(4), field.selection)
        val selected = Field("abc", TextRange(1, 3))
        selected.type(ShellKeys.KEYCODE_DPAD_LEFT)
        assertEquals(TextRange(1), selected.selection)
    }

    @Test
    fun `Enter runs the field's action and types nothing`() {
        val field = Field("192.168.0.5")
        field.type(ShellKeys.KEYCODE_ENTER)
        assertEquals(1, field.actions)
        assertEquals("192.168.0.5", field.text)
    }

    @Test
    fun `a field opened by the mouse or a keyboard shows no keyboard, one opened by the pad or a finger does`() {
        var padOrTouch = false
        val keyboard = TextKeyboard { padOrTouch }
        val field = Field("")
        keyboard.started(field)
        assertEquals(false, keyboard.open)
        padOrTouch = true
        keyboard.show()
        assertEquals(true, keyboard.open)
        keyboard.sendKey(ShellKeys.KEYCODE_Q, true)
        keyboard.sendKey(ShellKeys.KEYCODE_Q, false)
        assertEquals("q", field.text)
        keyboard.ended(field)
        assertEquals(false, keyboard.open)
        keyboard.sendKey(ShellKeys.KEYCODE_Q, true)
        assertEquals("q", field.text)
    }

    @Test
    fun `B deletes, X types a space, Y shifts, L1 and R1 move the cursor and Start closes`() {
        val keyboard = TextKeyboard { true }
        val field = Field("ab")
        keyboard.started(field)
        fun press(button: Int) {
            for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) assertEquals(true, keyboard.onControllerKey(KeyEvent(0, 0, action, button, 0)))
        }
        press(ShellKeys.KEYCODE_BUTTON_L1)
        assertEquals(TextRange(1), field.selection)
        press(ShellKeys.KEYCODE_BUTTON_X)
        assertEquals("a b", field.text)
        press(ShellKeys.KEYCODE_BUTTON_R1)
        assertEquals(TextRange(3), field.selection)
        press(ShellKeys.KEYCODE_BUTTON_B)
        assertEquals("a ", field.text)
        press(ShellKeys.KEYCODE_BUTTON_Y)
        keyboard.sendKey(ShellKeys.KEYCODE_Q, true)
        assertEquals("a Q", field.text)
        assertEquals(true, keyboard.open)
        press(ShellKeys.KEYCODE_BUTTON_START)
        assertEquals(false, keyboard.open)
        assertEquals("a Q", field.text)
    }
}
