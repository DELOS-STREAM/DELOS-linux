package com.limelight.shell.companion

import android.view.KeyEvent
import com.limelight.shell.keyboard.KeyDef
import com.limelight.shell.keyboard.KeyKind
import com.limelight.shell.keyboard.KeyLabel
import com.limelight.shell.keyboard.TextLayouts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The companion's keyboard: its rows by language, where a finger lands, what latches, and that nothing stays down on the PC. */
class CompanionKeysTest {
    private val sent = ArrayList<Pair<Int, Boolean>>()
    private val state = CompanionKeyState { code, down -> sent += code to down }
    private val english = CompanionKeys.letters(CompanionKeys.layout("en"))
    private val keys = (english + CompanionKeys.functions).flatten().associateBy { it.code }

    private fun press(finger: Long, code: Int, now: Long = 0) = state.press(finger, keys.getValue(code), now)
    private fun tap(code: Int, now: Long = 0) {
        press(9, code, now)
        state.lift(9, now + 50)
    }

    private fun assertSent(vararg events: Pair<Int, Boolean>) {
        assertEquals(events.toList(), sent)
        sent.clear()
    }

    private fun typed(row: List<KeyDef>) = row.filter { it.kind == KeyKind.CHAR }.joinToString("") { CompanionKeys.label(it, shift = false, caps = false).primary }
    private fun typed(tag: String) = CompanionKeys.letters(CompanionKeys.layout(tag)).map(::typed)

    // ---- Rows ----

    @Test fun theLettersStandInTheOrderOfTheLanguage() {
        assertEquals(listOf("1234567890", "qwertyuiop/", "asdfghjkl", "zxcvbnm,.", ""), typed("en-US"))
        assertEquals(listOf("1234567890", "qwertzuiop/", "asdfghjkl", "yxcvbnm,.", ""), typed("cs-CZ"))
        assertEquals(listOf("1234567890", "йцукенгшщзхї", "фівапролджє", "ячсмитьбю.", ""), typed("uk"))
        // No letters of its own on this keyboard
        assertEquals(typed("en"), typed("ja"))
    }

    @Test fun aLatinLetterSendsItsOwnKeyWhereverItStands() {
        val second = CompanionKeys.letters(CompanionKeys.layout("cs"))[1]
        assertEquals(KeyEvent.KEYCODE_Z, second.first { it.legend == "Z" }.code)
        assertEquals(6, second.indexOfFirst { it.code == KeyEvent.KEYCODE_Z })
    }

    @Test fun aCyrillicLetterSendsTheKeyAtItsPlaceAndShowsItsLatinSign() {
        val rows = CompanionKeys.letters(CompanionKeys.layout("uk")).flatten()
        fun key(legend: String) = rows.first { it.legend == legend }
        assertEquals(KeyEvent.KEYCODE_Q, key("Й").code)
        assertEquals(KeyEvent.KEYCODE_RIGHT_BRACKET, key("Ї").code)
        assertEquals(KeyEvent.KEYCODE_APOSTROPHE, key("Є").code)
        assertEquals(KeyEvent.KEYCODE_PERIOD, key("Ю").code)
        assertEquals(KeyLabel("й", "q"), CompanionKeys.label(key("Й"), shift = false, caps = false))
        assertEquals(KeyLabel("Ї", "}"), CompanionKeys.label(key("Ї"), shift = true, caps = false))
    }

    @Test fun digitsShowTheirOtherSignAndSwapWithShift() {
        val two = keys.getValue(KeyEvent.KEYCODE_2)
        assertEquals(KeyLabel("2", "@"), CompanionKeys.label(two, shift = false, caps = false))
        assertEquals(KeyLabel("@", "2"), CompanionKeys.label(two, shift = true, caps = false))
        assertEquals(KeyLabel("F2"), CompanionKeys.label(keys.getValue(KeyEvent.KEYCODE_F2), shift = false, caps = false))
    }

    @Test fun everyLanguageHasEveryKeyOnceAndTheKeysOfAPcAcrossBothSides() {
        val needed = (KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z) + (KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) + (KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12) + listOf(
            KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_CAPS_LOCK, KeyEvent.KEYCODE_SHIFT_LEFT,
            KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_FORWARD_DEL, KeyEvent.KEYCODE_INSERT, KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_MOVE_END,
            KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_GRAVE, KeyEvent.KEYCODE_MINUS, KeyEvent.KEYCODE_EQUALS, KeyEvent.KEYCODE_LEFT_BRACKET,
            KeyEvent.KEYCODE_RIGHT_BRACKET, KeyEvent.KEYCODE_BACKSLASH, KeyEvent.KEYCODE_SEMICOLON, KeyEvent.KEYCODE_APOSTROPHE, KeyEvent.KEYCODE_SLASH,
            KeyEvent.KEYCODE_COMMA, KeyEvent.KEYCODE_PERIOD,
        )
        for (layout in TextLayouts.all) {
            val letters = CompanionKeys.letters(layout)
            for (side in listOf(letters, CompanionKeys.functions)) {
                val codes = side.flatten().map { it.code }
                assertEquals(layout.tag, codes.size, codes.toSet().size)
            }
            val missing = needed - (letters + CompanionKeys.functions).flatten().map { it.code }.toSet()
            assertEquals(layout.tag, emptyList<Int>(), missing)
        }
    }

    // ---- Where a finger lands ----

    @Test fun aFingerPressesTheKeyUnderItOrTheNearestOne() {
        val plate = CompanionKeyPlate(english)
        // The inside of the plate at 1240 x 900
        val (width, height, gap) = Triple(1152f, 660f, 10f)
        assertTrue(plate.rowHeight(height, gap) >= 100f)
        val pitch = plate.rowHeight(height, gap) + gap
        for (row in english.indices) plate.spans(row, width, gap).forEachIndexed { col, span ->
            assertEquals(english[row][col].code, plate.keyAt(span.center, row * pitch + 20f, width, height, gap).code)
            assertEquals(english[row][col].code, plate.keyAt(span.end + 2f, row * pitch + 20f, width, height, gap).code)
        }
        assertEquals(KeyEvent.KEYCODE_ESCAPE, plate.keyAt(-15f, -15f, width, height, gap).code)
        assertEquals(KeyEvent.KEYCODE_DPAD_RIGHT, plate.keyAt(width + 15f, height + 15f, width, height, gap).code)
    }

    // ---- Sending ----

    @Test fun aKeyIsDownWhileItsFingerIsAndSeveralAreHeldAtOnce() {
        press(1, KeyEvent.KEYCODE_W)
        press(2, KeyEvent.KEYCODE_D)
        assertSent(KeyEvent.KEYCODE_W to true, KeyEvent.KEYCODE_D to true)
        // A second finger on W neither sends it again nor lets it go
        press(3, KeyEvent.KEYCODE_W)
        state.lift(3, 100)
        assertSent()
        state.lift(1, 5000)
        assertSent(KeyEvent.KEYCODE_W to false)
        assertEquals(setOf(KeyEvent.KEYCODE_D), state.pressed)
    }

    @Test fun aTappedModifierStaysForTheNextKeyOnly() {
        tap(KeyEvent.KEYCODE_CTRL_LEFT)
        tap(KeyEvent.KEYCODE_SHIFT_LEFT)
        assertSent(KeyEvent.KEYCODE_CTRL_LEFT to true, KeyEvent.KEYCODE_SHIFT_LEFT to true)
        assertEquals(setOf(KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_SHIFT_LEFT), state.latched)
        tap(KeyEvent.KEYCODE_S)
        assertSent(KeyEvent.KEYCODE_S to true, KeyEvent.KEYCODE_S to false, KeyEvent.KEYCODE_SHIFT_LEFT to false, KeyEvent.KEYCODE_CTRL_LEFT to false)
        assertTrue(state.latched.isEmpty())
        tap(KeyEvent.KEYCODE_S)
        assertSent(KeyEvent.KEYCODE_S to true, KeyEvent.KEYCODE_S to false)
    }

    @Test fun aSecondKeyBeforeTheFirstLiftsNoLongerHasTheModifier() {
        tap(KeyEvent.KEYCODE_SHIFT_LEFT)
        press(1, KeyEvent.KEYCODE_A)
        press(2, KeyEvent.KEYCODE_B)
        assertSent(KeyEvent.KEYCODE_SHIFT_LEFT to true, KeyEvent.KEYCODE_A to true, KeyEvent.KEYCODE_SHIFT_LEFT to false, KeyEvent.KEYCODE_B to true)
    }

    @Test fun aSecondTapLetsTheModifierGo() {
        tap(KeyEvent.KEYCODE_META_LEFT)
        tap(KeyEvent.KEYCODE_META_LEFT)
        assertSent(KeyEvent.KEYCODE_META_LEFT to true, KeyEvent.KEYCODE_META_LEFT to false)
        assertTrue(state.latched.isEmpty())
    }

    @Test fun aHeldModifierIsAnOrdinaryKey() {
        press(1, KeyEvent.KEYCODE_SHIFT_LEFT, now = 0)
        state.lift(1, CompanionKeyState.TAP_MS + 1)
        assertSent(KeyEvent.KEYCODE_SHIFT_LEFT to true, KeyEvent.KEYCODE_SHIFT_LEFT to false)
        // However short, when another key was pressed with it
        press(1, KeyEvent.KEYCODE_ALT_LEFT, now = 0)
        tap(KeyEvent.KEYCODE_TAB, now = 20)
        state.lift(1, 90)
        assertSent(KeyEvent.KEYCODE_ALT_LEFT to true, KeyEvent.KEYCODE_TAB to true, KeyEvent.KEYCODE_TAB to false, KeyEvent.KEYCODE_ALT_LEFT to false)
        assertTrue(state.latched.isEmpty())
    }

    @Test fun capsStaysAndTheLabelsFollowItAndShift() {
        tap(KeyEvent.KEYCODE_CAPS_LOCK)
        assertSent(KeyEvent.KEYCODE_CAPS_LOCK to true, KeyEvent.KEYCODE_CAPS_LOCK to false)
        tap(KeyEvent.KEYCODE_A)
        assertTrue(state.capsOn)
        assertEquals("A", state.popup!!.text)
        assertFalse(state.popupOn)
        tap(KeyEvent.KEYCODE_SHIFT_LEFT)
        assertTrue(state.shifted)
        press(1, KeyEvent.KEYCODE_A)
        assertEquals("a", state.popup!!.text)
        assertTrue(state.popupOn)
    }

    @Test fun fnSendsNothingAndAHeldKeySurvivesTheChangeOfRows() {
        press(1, KeyEvent.KEYCODE_W)
        sent.clear()
        tap(CompanionKeys.FN)
        assertTrue(state.fn)
        assertSent()
        state.lift(1, 500)
        assertSent(KeyEvent.KEYCODE_W to false)
        tap(KeyEvent.KEYCODE_F5)
        assertNull(state.popup?.takeIf { it.code == KeyEvent.KEYCODE_F5 })
    }

    // ---- Nothing stays down ----

    @Test fun leavingLetsGoOfEverythingOnce() {
        tap(KeyEvent.KEYCODE_CTRL_LEFT)
        press(1, KeyEvent.KEYCODE_W)
        press(2, KeyEvent.KEYCODE_SHIFT_LEFT)
        sent.clear()
        state.releaseAll()
        assertSent(KeyEvent.KEYCODE_SHIFT_LEFT to false, KeyEvent.KEYCODE_W to false, KeyEvent.KEYCODE_CTRL_LEFT to false)
        assertTrue(state.pressed.isEmpty() && state.latched.isEmpty() && !state.popupOn)
        // The fingers still down lift later: nothing more is sent and nothing latches
        state.lift(1, 60)
        state.lift(2, 60)
        state.releaseAll()
        assertSent()
        assertTrue(state.latched.isEmpty())
    }

    @Test fun aCancelledGestureNeverLatches() {
        press(1, KeyEvent.KEYCODE_ALT_LEFT, now = 0)
        state.lift(1, 10, cancelled = true)
        assertSent(KeyEvent.KEYCODE_ALT_LEFT to true, KeyEvent.KEYCODE_ALT_LEFT to false)
        assertTrue(state.latched.isEmpty())
    }
}
