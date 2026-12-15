package com.limelight.shell.ui

/**
 * Whose names a keyboard's keys go by (owner, 2026-12-16): a Mac keyboard's (Control ⌃, Option ⌥, Shift ⇧, Command ⌘) or a PC's (Ctrl,
 * Alt, Shift, Win) on Android, Windows and Linux. [current] reads the system DELOS runs on; Android reports Linux.
 */
enum class KeyPlatform {
    MAC, PC;

    companion object {
        val current: KeyPlatform by lazy { of(System.getProperty("os.name")) }

        fun of(osName: String?): KeyPlatform = if (osName.orEmpty().startsWith("Mac", ignoreCase = true)) MAC else PC
    }
}

/** A modifier key, named per [KeyPlatform] by [KeyNames]. */
enum class ModifierKey { CTRL, ALT, SHIFT, META }

/**
 * The one table of the keyboard's key names and caps: every text and every glyph that names a modifier takes it from here, so the label
 * and the cap drawn next to it always come from the same platform.
 */
object KeyNames {
    /** The key's name: Control, Option, Shift, Command on a Mac; Ctrl, Alt, Shift, Win on a PC. */
    fun name(key: ModifierKey, platform: KeyPlatform = KeyPlatform.current): String = when (platform) { // l10n-ignore: key names
        KeyPlatform.MAC -> when (key) {
            ModifierKey.CTRL -> "Control" // l10n-ignore: key names
            ModifierKey.ALT -> "Option" // l10n-ignore: key names
            ModifierKey.SHIFT -> "Shift" // l10n-ignore: key names
            ModifierKey.META -> "Command" // l10n-ignore: key names
        }
        KeyPlatform.PC -> when (key) {
            ModifierKey.CTRL -> "Ctrl" // l10n-ignore: key names
            ModifierKey.ALT -> "Alt" // l10n-ignore: key names
            ModifierKey.SHIFT -> "Shift" // l10n-ignore: key names
            ModifierKey.META -> "Win" // l10n-ignore: key names
        }
    }

    /** The Mac's symbol of the key (⌃ ⌥ ⇧ ⌘). */
    fun macSymbol(key: ModifierKey): String = when (key) {
        ModifierKey.CTRL -> "\u2303"
        ModifierKey.ALT -> "\u2325"
        ModifierKey.SHIFT -> "\u21E7"
        ModifierKey.META -> "\u2318"
    }

    /**
     * A shortcut of [modifiers] and the [key] (its legend, "M") as text: "Ctrl+Shift+M" on a PC; on a Mac its names and its symbols,
     * "Control-Shift-M (⌃⇧M)", as macOS menus write it.
     */
    fun shortcut(modifiers: List<ModifierKey>, key: String, platform: KeyPlatform = KeyPlatform.current): String = when (platform) {
        KeyPlatform.PC -> (modifiers.map { name(it, platform) } + key).joinToString("+")
        KeyPlatform.MAC -> (modifiers.map { name(it, platform) } + key).joinToString("-") +
            " (" + modifiers.joinToString("") { macSymbol(it) } + key + ")"
    }

    /** The cap drawn for [key]: the Mac's own key cap of the shared font, or a PC key with its name. */
    fun cap(key: ModifierKey, platform: KeyPlatform = KeyPlatform.current): Glyph = when (platform) {
        KeyPlatform.MAC -> Glyph.Cap(
            when (key) {
                ModifierKey.CTRL -> InputCap.CONTROL
                ModifierKey.ALT -> InputCap.OPTION
                ModifierKey.SHIFT -> InputCap.SHIFT
                ModifierKey.META -> InputCap.COMMAND
            },
        )
        KeyPlatform.PC -> Glyph.Key(name(key, platform))
    }

    /** The caps of a shortcut: one per modifier ([cap]), then the letter's key. */
    fun caps(modifiers: List<ModifierKey>, letter: InputCap, platform: KeyPlatform = KeyPlatform.current): List<Glyph> =
        modifiers.map { cap(it, platform) } + Glyph.Cap(letter)
}
