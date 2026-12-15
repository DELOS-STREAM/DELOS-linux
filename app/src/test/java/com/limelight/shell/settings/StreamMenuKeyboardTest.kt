package com.limelight.shell.settings

import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.settings.StreamMenuKeyboard.Step
import com.limelight.shell.ui.Glyph
import com.limelight.shell.ui.InputCap
import com.limelight.shell.ui.KeyNames
import com.limelight.shell.ui.KeyPlatform
import com.limelight.shell.ui.ModifierKey
import org.junit.Assert.assertEquals
import org.junit.Test

/** The stream menu's keyboard shortcut (owner, 2026-12-16: Ctrl+Shift+M everywhere, Ctrl+Alt+Shift+M kept) and the key-name table. */
class StreamMenuKeyboardTest {
    private val down = KeyEvent.ACTION_DOWN
    private val up = KeyEvent.ACTION_UP
    private val m = ShellKeys.KEYCODE_M

    @Test fun `Ctrl Shift M opens the menu and the M never reaches the host`() {
        val combo = StreamMenuKeyboard.Combo()
        assertEquals(Step.OPEN, combo.onKey(m, down, 0, ctrl = true, alt = false, shift = true, meta = false))
        assertEquals(Step.CONSUME, combo.onKey(m, down, 1, ctrl = true, alt = false, shift = true, meta = false))
        // Released after the modifiers: still the shortcut's M
        assertEquals(Step.CONSUME, combo.onKey(m, up, 0, ctrl = false, alt = false, shift = false, meta = false))
        assertEquals(Step.PASS, combo.onKey(m, down, 0, ctrl = false, alt = false, shift = false, meta = false))
    }

    @Test fun `the old Ctrl Alt Shift M still opens it`() {
        assertEquals(Step.OPEN, StreamMenuKeyboard.Combo().onKey(m, down, 0, ctrl = true, alt = true, shift = true, meta = false))
    }

    @Test fun `typing passes on, AltGr included`() {
        val combo = StreamMenuKeyboard.Combo()
        // AltGr is Ctrl+Alt on European layouts: without Shift it is typing
        assertEquals(Step.PASS, combo.onKey(m, down, 0, ctrl = true, alt = true, shift = false, meta = false))
        assertEquals(Step.PASS, combo.onKey(m, down, 0, ctrl = false, alt = false, shift = true, meta = false))
        assertEquals(Step.PASS, combo.onKey(m, down, 0, ctrl = true, alt = false, shift = true, meta = true))
        assertEquals(Step.PASS, combo.onKey(ShellKeys.KEYCODE_N, down, 0, ctrl = true, alt = false, shift = true, meta = false))
        assertEquals(Step.PASS, combo.onKey(m, up, 0, ctrl = true, alt = false, shift = true, meta = false))
    }

    @Test fun `the label follows the platform's key names`() {
        assertEquals("Ctrl+Shift+M", StreamMenuKeyboard.label(KeyPlatform.PC))
        assertEquals("Control-Shift-M (\u2303\u21E7M)", StreamMenuKeyboard.label(KeyPlatform.MAC))
    }

    @Test fun `names and caps come from one table per platform`() {
        assertEquals(listOf("Ctrl", "Alt", "Shift", "Win"), ModifierKey.entries.map { KeyNames.name(it, KeyPlatform.PC) })
        assertEquals(listOf("Control", "Option", "Shift", "Command"), ModifierKey.entries.map { KeyNames.name(it, KeyPlatform.MAC) })
        assertEquals(listOf(Glyph.Key("Ctrl"), Glyph.Key("Shift"), Glyph.Cap(InputCap.LETTER_M)), StreamMenuKeyboard.caps(KeyPlatform.PC))
        assertEquals(listOf(Glyph.Cap(InputCap.CONTROL), Glyph.Cap(InputCap.SHIFT), Glyph.Cap(InputCap.LETTER_M)), StreamMenuKeyboard.caps(KeyPlatform.MAC))
    }

    @Test fun `a hint bar names the shortcut as one key legend`() {
        assertEquals("Ctrl+Shift+M", StreamMenuKeyboard.legend(KeyPlatform.PC))
        assertEquals("\u2303\u21E7M", StreamMenuKeyboard.legend(KeyPlatform.MAC))
    }

    @Test fun `a repeat of the held M stays the shortcut's, other actions pass while it is up`() {
        val combo = StreamMenuKeyboard.Combo()
        assertEquals(Step.PASS, combo.onKey(m, 2, 0, ctrl = true, alt = false, shift = true, meta = false))
        combo.onKey(m, down, 0, ctrl = true, alt = false, shift = true, meta = false)
        assertEquals(Step.CONSUME, combo.onKey(m, 2, 0, ctrl = true, alt = false, shift = true, meta = false))
    }

    @Test fun `the version a device has seen`() {
        assertEquals(0, TutorialStore.versionOf(0, false))
        assertEquals(1, TutorialStore.versionOf(0, true))
        assertEquals(2, TutorialStore.versionOf(2, false))
        assertEquals(2, TutorialStore.versionOf(2, true))
    }

    @Test fun `the system decides the platform`() {
        assertEquals(KeyPlatform.MAC, KeyPlatform.of("Mac OS X"))
        assertEquals(KeyPlatform.PC, KeyPlatform.of("Linux"))
        assertEquals(KeyPlatform.PC, KeyPlatform.of("Windows 11"))
        assertEquals(KeyPlatform.PC, KeyPlatform.of(null))
    }
}
