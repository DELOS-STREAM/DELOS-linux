package com.limelight.shell.settings

import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.ui.Glyph
import com.limelight.shell.ui.InputCap
import com.limelight.shell.ui.KeyNames
import com.limelight.shell.ui.KeyPlatform
import com.limelight.shell.ui.ModifierKey

/**
 * The keyboard shortcut that opens the stream menu on every platform (owner, 2026-12-16): Ctrl+Shift+M. Not Ctrl+Alt: on Czech and
 * other European layouts AltGr is Ctrl+Alt and would collide with typing. Ctrl+Alt+Shift+M, the desktop's earlier shortcut, still
 * works as a silent alias. Its name and caps come from the platform's key names ([KeyNames]).
 */
object StreamMenuKeyboard {
    /** The combination's key (Android's key code), pressed while Ctrl and Shift are held. */
    const val KEY = ShellKeys.KEYCODE_M

    val MODIFIERS = listOf(ModifierKey.CTRL, ModifierKey.SHIFT)

    /** Whether [keyCode] with these modifiers is the shortcut: M with Ctrl and Shift (Alt may be held too), never with Meta / Command. */
    fun matches(keyCode: Int, ctrl: Boolean, alt: Boolean, shift: Boolean, meta: Boolean): Boolean =
        keyCode == KEY && ctrl && shift && !meta

    /** How settings, the tutorial and the hints name the shortcut: "Ctrl+Shift+M", on a Mac "Control-Shift-M (⌃⇧M)". */
    fun label(platform: KeyPlatform = KeyPlatform.current): String = KeyNames.shortcut(MODIFIERS, "M", platform) // l10n-ignore: key legend

    /** The shortcut as one key's legend, for a hint bar: "Ctrl+Shift+M", on a Mac its symbols "⌃⇧M". */
    fun legend(platform: KeyPlatform = KeyPlatform.current): String = when (platform) {
        KeyPlatform.PC -> label(platform)
        KeyPlatform.MAC -> MODIFIERS.joinToString("") { KeyNames.macSymbol(it) } + "M" // l10n-ignore: key legend
    }

    /** The shortcut's caps: the modifiers' caps of the platform, then M. */
    fun caps(platform: KeyPlatform = KeyPlatform.current): List<Glyph> = KeyNames.caps(MODIFIERS, InputCap.LETTER_M, platform)

    /** What the stream does with a key event ([Combo.onKey]): pass it on, keep it from the host, or open the menu (and keep it). */
    enum class Step { PASS, CONSUME, OPEN }

    /**
     * The shortcut in a stream: M's down with Ctrl and Shift held opens the menu; that M (its repeats and its release) never reaches the
     * host, while the modifiers pressed before it already did and are released to it as usual. One per stream.
     */
    class Combo {
        private var held = false

        fun onKey(keyCode: Int, action: Int, repeatCount: Int, ctrl: Boolean, alt: Boolean, shift: Boolean, meta: Boolean): Step {
            if (keyCode != KEY) return Step.PASS
            return when (action) {
                KeyEvent.ACTION_DOWN -> when {
                    held -> Step.CONSUME
                    repeatCount == 0 && matches(keyCode, ctrl, alt, shift, meta) -> { held = true; Step.OPEN }
                    else -> Step.PASS
                }
                KeyEvent.ACTION_UP -> if (held) { held = false; Step.CONSUME } else Step.PASS
                else -> if (held) Step.CONSUME else Step.PASS
            }
        }
    }
}
