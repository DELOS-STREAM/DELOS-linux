// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import com.limelight.utils.KeyMapper
import java.awt.event.KeyEvent as AwtKeyEvent

/** What a key of the window's keyboard sends to the PC ([LinuxKeyTranslator]). */
internal sealed interface HostKey {
    /**
     * A Windows virtual key. [normalized]: the US key at the same place on the keyboard, which the PC types in its own layout (Moonlight's
     * normalized keys, flags 0); else the key as this computer's layout names it (SS_KBE_FLAG_NON_NORMALIZED).
     */
    data class Virtual(val code: Int, val normalized: Boolean) : HostKey

    /** A character without a key of its own, sent as UTF-8 text on the press (StreamKeyHandler's text fallback). */
    data class Text(val text: String) : HostKey
}

/**
 * The window's keys as the PC gets them, StreamKeyHandler.handleKeyDown's order on Linux (DELOS-STREAM/DELOS-linux#8): Android translates a
 * physical keyboard's keys by their place (its key codes come from the kernel's scan codes, and KeyboardTranslator falls back to KeyMapper's
 * scan code table), so a Czech or German keyboard types on the PC what its keys say when the PC uses the same layout. Here the X key code is
 * that scan code (the kernel's evdev code + 8): KeyMapper's table, sent normalized. A key X gives no known code (a keysym Steam's on-screen
 * keyboard or a tool bound to a spare key code) goes by AWT's key code as this computer's layout names it, and a key without one of those
 * goes as the character it types, UTF-8 (StreamKeyHandler: KeyCharacterMap's character when the translator has no code).
 *
 * While Steam's on-screen keyboard is open ([GamescopeFocus.steamKeyboard], Game Mode) its keys are no keyboard's places: gamescope's
 * input method presses a key of its US keymap for a character that keymap has (`@` is Shift+2, `2` the key 2) and, for any other, a key
 * of a list starting at evdev KEY_1 that a keymap of its own maps to the character for a moment (gamescope `src/ime.cpp`,
 * `allow_keycodes`, `type_text`). By their place a Czech PC typed `ě` as `+`, `@` as `2` and `2` as `ě` (owner, 2026-12-21). So
 * then every typed character goes as UTF-8 (LiSendUtf8TextEvent, the PC types it as Unicode, whatever its layout) unless Ctrl, Alt or
 * Meta is held (a shortcut needs the keys); Enter, Backspace and the other keys without a character stay keys. A real keyboard (a
 * docked Deck's, a PC's) keeps its places whenever Steam's keyboard is closed: games read held keys, never text.
 */
internal object LinuxKeyTranslator {
    /** X numbers its keys from 8: the X key code is the kernel's evdev code + 8. */
    const val X_KEYCODE_OFFSET = 8

    /**
     * Where KeyMapper's scan code table (written for Android's rare scan code fallback) names a key wrongly or not at all and Android's own
     * key code table, which goes first there, names it: Print Screen (VK_SNAPSHOT, not VK_PRINT), the menu key (VK_APPS, not
     * VK_PROCESSKEY), the keypad's Enter and divide.
     */
    private val EVDEV_FIXES = mapOf(
        99 to 0x2C, // KEY_SYSRQ: VK_SNAPSHOT
        127 to 0x5D, // KEY_COMPOSE: VK_APPS
        96 to 0x0D, // KEY_KPENTER: VK_RETURN
        98 to 0x6F, // KEY_KPSLASH: VK_DIVIDE
    )

    /**
     * The PC's key for a key of [xKeyCode] (0: unknown), AWT's [awtKeyCode] at [location], typing [keyChar]; null for a key that sends
     * nothing (a dead key or a control character without a code). [steamKeyboard]: Steam's on-screen keyboard is open, so it typed it;
     * [shortcut]: Ctrl, Alt or Meta is held.
     */
    fun translate(xKeyCode: Int, awtKeyCode: Int, location: Int, keyChar: Char, steamKeyboard: Boolean = false, shortcut: Boolean = false): HostKey? {
        val typed = keyChar != AwtKeyEvent.CHAR_UNDEFINED && !Character.isISOControl(keyChar)
        if (steamKeyboard && typed && !shortcut) return HostKey.Text(keyChar.toString())
        if (xKeyCode >= X_KEYCODE_OFFSET) {
            val evdev = xKeyCode - X_KEYCODE_OFFSET
            val vk = EVDEV_FIXES[evdev] ?: KeyMapper.getWindowsKeyCode(evdev)
            if (vk > 0) return HostKey.Virtual(vk, normalized = true)
        }
        WindowsKeyCode.fromAwt(awtKeyCode, location)?.let { return HostKey.Virtual(it, normalized = false) }
        if (typed) return HostKey.Text(keyChar.toString())
        return null
    }

    private val xToolkit: Boolean by lazy { java.awt.Toolkit.getDefaultToolkit().javaClass.name == "sun.awt.X11.XToolkit" }

    /** The X key code of [event], 0 when it has none (another toolkit, a synthetic event). */
    fun xKeyCode(event: AwtKeyEvent): Int = if (xToolkit) rawCode(event.paramString()) else 0

    /**
     * KeyEvent's rawCode from its [paramString] (",rawCode=38,"): XToolkit stores the X key code there and AWT shows it nowhere else (the
     * field is private to java.desktop). 0 when it is not there.
     */
    fun rawCode(paramString: String): Int {
        val start = paramString.indexOf(RAW_CODE).takeIf { it >= 0 }?.plus(RAW_CODE.length) ?: return 0
        var end = start
        while (end < paramString.length && paramString[end].isDigit()) end++
        return paramString.substring(start, end).toIntOrNull() ?: 0
    }

    private const val RAW_CODE = ",rawCode="
}

/**
 * The window's keys during one stream ([LinuxKeyTranslator.translate] with [steamKeyboard], read at each key): a key whose press
 * reached the PC as a key is released there as a key too, whatever its release would be now (a key held while Steam's keyboard opened
 * would be text, and the PC would keep it down).
 */
internal class HostKeys(private val steamKeyboard: () -> Boolean) {
    private val down = HashSet<Int>()

    /** [HostKey] of a key [pressed] or released; see [LinuxKeyTranslator.translate]. */
    fun translate(xKeyCode: Int, awtKeyCode: Int, location: Int, keyChar: Char, pressed: Boolean, shortcut: Boolean): HostKey? {
        val wasKey = !pressed && down.remove(xKeyCode)
        val key = LinuxKeyTranslator.translate(xKeyCode, awtKeyCode, location, keyChar, !wasKey && steamKeyboard(), shortcut)
        if (pressed && key is HostKey.Virtual && xKeyCode >= LinuxKeyTranslator.X_KEYCODE_OFFSET) down += xKeyCode
        return key
    }
}
