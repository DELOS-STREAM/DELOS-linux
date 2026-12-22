package com.limelight.shell.keyboard

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.TextRange
import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.ui.InputKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextEntryTest {
    private val entry = TextEntry().apply { available = true }

    private fun open(text: String = "", onDone: () -> Unit = {}): TextFieldState = TextFieldState(text).also {
        entry.open(TextEntrySession(it, icon = "", label = "", TextFieldSpec(maxLength = 24), Rect.Zero, onDone), "en")
    }

    private fun press(button: Int) {
        entry.state.onKey(button, down = true, repeatCount = 0, canceled = false, now = 0)
        entry.state.onKey(button, down = false, repeatCount = 0, canceled = false, now = 10)
    }

    @Test
    fun onlyAControllerInALanguageWithALayoutGetsTheDelosKeyboard() {
        assertTrue(entry.canOpen(InputKind.CONTROLLER, "cs-CZ"))
        assertTrue(entry.canOpen(InputKind.CONTROLLER, "pt-BR"))
        assertFalse(entry.canOpen(InputKind.TOUCH, "cs-CZ"))
        for (tag in listOf("ja-JP", "ko-KR", "zh-CN")) assertFalse(tag, entry.canOpen(InputKind.CONTROLLER, tag))
    }

    @Test
    fun thePlayersChoiceAndAPlatformWithoutTheLayerKeepTheSystemKeyboard() {
        entry.systemKeyboard = { true }
        assertFalse(entry.canOpen(InputKind.CONTROLLER, "en"))
        entry.systemKeyboard = { false }
        entry.available = false
        assertFalse(entry.canOpen(InputKind.CONTROLLER, "en"))
    }

    @Test
    fun withoutASystemKeyboardAFingerGetsItTooInEveryLanguage() {
        entry.onlyKeyboard = true
        entry.systemKeyboard = { true }
        for (tag in listOf("cs-CZ", "ja-JP", "zh-CN")) {
            assertTrue(tag, entry.canOpen(InputKind.CONTROLLER, tag))
            assertTrue(tag, entry.canOpen(InputKind.TOUCH, tag))
            assertFalse(tag, entry.canOpen(InputKind.KEYBOARD, tag))
        }
        entry.open(TextEntrySession(TextFieldState(), icon = "", label = "", TextFieldSpec(maxLength = 24), Rect.Zero) {}, "ja-JP")
        assertTrue(entry.isOpen)
    }

    @Test
    fun startRunsTheFieldsActionOnceAndBOnAnEmptyFieldDoesNot() {
        var done = 0
        open("PC") { done++ }
        press(ShellKeys.KEYCODE_BUTTON_START)
        assertFalse(entry.isOpen)
        assertEquals(1, done)

        open { done++ }
        press(ShellKeys.KEYCODE_BUTTON_B)
        assertFalse(entry.isOpen)
        assertEquals(1, done)
    }

    /** The hardware keyboard's Enter and Escape. */
    @Test
    fun finishRunsTheActionAndCancelDoesNot() {
        var done = 0
        open { done++ }
        entry.cancel()
        assertEquals(0, done)
        open { done++ }
        entry.finish()
        entry.finish()
        assertEquals(1, done)
    }

    @Test
    fun aFieldThatLeavesTheScreenTakesTheKeyboardWithIt() {
        val field = open("PC")
        entry.fieldGone(TextFieldState("another"))
        assertTrue(entry.isOpen)
        entry.fieldGone(field)
        assertFalse(entry.isOpen)
        assertTrue(entry.sourceGone)
    }

    @Test
    fun aNewFieldIsNotTakenAwayByTheOldOnesEnd() {
        open("one")
        entry.cancel()
        val next = open("two")
        entry.ended()
        assertTrue(entry.hides(next))
    }

    @Test
    fun pasteTypesTheClipboardAndNothingWithoutOne() {
        val field = open("a")
        entry.paste()
        assertEquals("a", field.text.toString())
        entry.clipboard = { "bc\n" }
        entry.paste()
        assertEquals("abc", field.text.toString())
    }

    @Test
    fun theTargetEditsTheFieldByCodePoints() {
        val field = TextFieldState("a\uD83D\uDE00b")
        val target = FieldTarget(field)
        target.select(3)
        target.delete(1, 0)
        assertEquals("ab", field.text.toString())
        assertEquals(TextRange(1), field.selection)
        target.delete(0, 5)
        assertEquals("a", field.text.toString())
        field.edit { selection = TextRange(0, length) }
        target.commit("xy")
        assertEquals("xy", field.text.toString())
        assertEquals(TextRange(2), field.selection)
    }

    @Test
    fun theKeyboardFitsEveryStageUnderTheField() {
        for ((w, h, compact) in listOf(Triple(1920f, 1080f, false), Triple(2400f, 1080f, false), Triple(1440f, 1080f, true), Triple(1240f, 1080f, true), Triple(1841f, 829f, true), Triple(1463f, 823f, true))) {
            for (units in listOf(4f, 12f, 14f)) {
                val m = TextKeyboardMetrics.of(w, h, compact, units, rows = 5, hintBar = 106f)
                assertTrue("$w x $h", m.barHeight < h && m.keyHeight >= KeyboardMetrics.MIN_KEY)
                assertTrue("$w x $h", m.fieldWidth >= m.bodyWidth && m.fieldWidth <= w - 2 * KeyboardMetrics.SIDE)
            }
        }
    }
}
