package com.limelight.shell.keyboard

import androidx.compose.runtime.Immutable
import com.limelight.shell.platform.ShellKeys

/*
 * The layouts of the text keyboard, the one that types into the interface's own text fields: which keys each language has, the symbols,
 * the PIN pad and the accents. The keys are the Full keyboard's [KeyDef]s, so the same caps draw them and the same [KeyGrid] moves
 * through them; what a press does is [TextInputState]'s.
 */

/**
 * The key codes of the text keyboard. Keys that exist on a real keyboard have their Android codes (Backspace, Shift, Space and the
 * arrows); the others are negative like [HIDE_CODE]. A character key's code holds the character it types ([ofChar]), so a code is
 * found once in the rows shown. The keys that are not characters have no legend: Backspace, Shift and the eye are drawn as symbols, Paste and
 * Done as a symbol over a translated label, and [TextInputState.label] names the two that switch pages.
 */
object TextKeys {
    const val BACKSPACE = ShellKeys.KEYCODE_DEL
    const val SHIFT = ShellKeys.KEYCODE_SHIFT_LEFT
    const val SPACE = ShellKeys.KEYCODE_SPACE
    const val LEFT = ShellKeys.KEYCODE_DPAD_LEFT
    const val RIGHT = ShellKeys.KEYCODE_DPAD_RIGHT

    /** Letters to symbols and back. */
    const val SYMBOLS = -2

    /** A language's own script to Latin letters and back. */
    const val SCRIPT = -3

    /** Shows or hides a secret field's characters. */
    const val REVEAL = -4
    const val PASTE = -5
    const val DONE = -6

    /** Above every Android key code. */
    private const val CHAR_BASE = 0x10000

    fun ofChar(char: Char): Int = CHAR_BASE + char.code

    /** The code of a second key for [char] on the same page, so the two are pressed and found apart. */
    internal fun ofRepeatedChar(char: Char): Int = 2 * CHAR_BASE + char.code

    /** The character (lower case) of a character key, null for any other key. */
    fun charOf(code: Int): Char? = if (code >= CHAR_BASE) (code % CHAR_BASE).toChar() else null
}

/**
 * The letters of one language: its three [rows], the [apostrophe] after the first one and the accents. [accents] lists, by key, what
 * holding the key offers, the most frequent first; the first one is also what the key types with L2 held if it is in [onL2].
 */
@Immutable
class TextLetters internal constructor(
    /** The language of the letters (`en` on the Latin page of a Ukrainian keyboard). */
    val tag: String,
    /** The language in itself. Data, not interface text: a desktop's Java runtime names languages in English only. */
    val name: String,
    internal val rows: List<String>,
    internal val apostrophe: Char,
    private val accents: Map<Char, String>,
    private val onL2: String,
) {
    /** The language has an L2 layer (English has none). */
    val hasL2: Boolean get() = onL2.isNotEmpty()

    /** What the key of [char] types with L2 held, drawn small above its letter; null when L2 changes nothing. */
    fun second(char: Char): Char? = accents[char]?.first()?.takeIf { it in onL2 }

    /** What holding the key of [char] offers: the character itself, then its accents; null for a key without any. */
    fun variants(char: Char): String? = accents[char]?.let { char + it }
}

/** The keyboard of one language: its [letters] and, for a script of its own, the [latin] letters its ABC key switches to. */
@Immutable
class TextLayout internal constructor(val letters: TextLetters, val latin: TextLetters? = null) {
    val tag: String get() = letters.tag

    /** The width of every row in letter keys: a script of its own has longer rows and one more key, its Latin page keeps them. */
    private val width: Int get() = if (latin != null) 14 else 12

    /** The letters page: numbers, three rows of letters with the punctuation of a name, and the bottom row. */
    fun letterRows(onLatin: Boolean, secret: Boolean): List<List<KeyDef>> {
        val shown = if (onLatin && latin != null) latin else letters
        val (first, second, third) = shown.rows
        return listOf(
            numbers(),
            chars(first) + char('-') + char(shown.apostrophe),
            chars(second) + done(300),
            listOf(key(TextKeys.SHIFT, 200, KeyKind.MODIFIER)) + chars(third) + chars(",.&"),
            bottom(secret),
        )
    }

    fun symbolRows(secret: Boolean): List<List<KeyDef>> = listOf(
        numbers(),
        // A script of its own has an @ in the number row too
        listOf(if (latin != null) char('@').copy(code = TextKeys.ofRepeatedChar('@')) else char('@')) + chars("#$%&*()-+=/"),
        chars("!?:;\"'_~|") + done(300),
        chars("[]{}<>^`\\\u20AC\u00A3\u00B0"),
        bottom(secret),
    )

    private fun numbers() = if (latin != null) chars("1234567890@") + backspace(300) else chars("1234567890") + backspace(200)

    /** The space bar takes what the other keys leave of the width. */
    private fun bottom(secret: Boolean): List<KeyDef> {
        val before = listOfNotNull(
            key(TextKeys.SYMBOLS, 200),
            if (latin != null) key(TextKeys.SCRIPT, 200) else null,
            key(TextKeys.LEFT, 100, glyph = KeyGlyph.ARROW),
        )
        val after = listOfNotNull(
            key(TextKeys.RIGHT, 100, glyph = KeyGlyph.ARROW),
            if (secret) key(TextKeys.REVEAL, 100) else null,
            key(TextKeys.PASTE, 200, glyph = KeyGlyph.HIDE),
        )
        val space = width * 100 - (before + after).sumOf { it.weight.toInt() }
        return before + key(TextKeys.SPACE, space, glyph = KeyGlyph.SPACE) + after
    }
}

/**
 * The layouts by language, for the app's languages the keyboard can type. The letters are where each country's hardware keyboard has
 * them (QWERTY, QWERTZ, ЙЦУКЕН), but French is QWERTY too: its accents are on the letters here, not in the number row.
 */
object TextLayouts {
    private val QWERTY = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    private val QWERTZ = listOf("qwertzuiop", "asdfghjkl", "yxcvbnm")

    private val english = TextLetters(
        "en", "English", QWERTY, '\'', // l10n-ignore
        accents = mapOf(
            'a' to "àáâäãåā", 'c' to "çćč", 'e' to "èéêëēė", 'i' to "ìíîïī", 'n' to "ñń", 'o' to "òóôöõøō", 's' to "ßśš",
            'u' to "ùúûüū", 'y' to "ýÿ", 'z' to "žźż",
        ),
        onL2 = "",
    )

    private val czech = TextLetters(
        "cs", "Čeština", QWERTZ, '\'', // l10n-ignore
        accents = mapOf(
            'a' to "á", 'c' to "č", 'd' to "ď", 'e' to "ěé", 'i' to "í", 'n' to "ň", 'o' to "ó", 'r' to "ř", 's' to "š", 't' to "ť",
            'u' to "ůú", 'y' to "ý", 'z' to "ž",
        ),
        onL2 = "áčďěíňóřšťůýž",
    )

    // Shift leaves ß as it is (its upper case is SS), so the capital ẞ has its own place
    private val german = TextLetters(
        "de", "Deutsch", QWERTZ, '\'', // l10n-ignore
        accents = mapOf(
            'a' to "äàáâ", 'c' to "ç", 'e' to "éèê", 'n' to "ñ", 'o' to "öóô", 's' to "ßẞ", 'u' to "üúû",
        ),
        onL2 = "äößü",
    )

    // ¿ and ¡ are on the symbols page's ? and !
    private val spanish = TextLetters(
        "es", "Español", QWERTY, '\'', // l10n-ignore
        accents = mapOf(
            'a' to "áàâäª", 'c' to "ç", 'e' to "éèêë", 'i' to "íìîï", 'n' to "ñ", 'o' to "óòôöº", 'u' to "úüùû", '?' to "¿", '!' to "¡",
        ),
        onL2 = "áéíñóú",
    )

    private val french = TextLetters(
        "fr", "Français", QWERTY, '\'', // l10n-ignore
        accents = mapOf(
            'a' to "àâæáä", 'c' to "ç", 'e' to "éèêë", 'i' to "îïí", 'n' to "ñ", 'o' to "ôœóö", 'u' to "ùûüú", 'y' to "ÿ",
        ),
        onL2 = "àçéîôùÿ",
    )

    private val portuguese = TextLetters(
        "pt-BR", "Português", QWERTY, '\'', // l10n-ignore
        accents = mapOf(
            'a' to "ãáâàª", 'c' to "ç", 'e' to "éêè", 'i' to "íî", 'n' to "ñ", 'o' to "óõôº", 'u' to "úü",
        ),
        onL2 = "ãçéíóú",
    )

    // The Ukrainian apostrophe is ’; ґ is on г, as on the phone keyboards
    private val ukrainian = TextLetters(
        "uk", "Українська", listOf("йцукенгшщзхї", "фівапролджє", "ячсмитьбю"), '\u2019', // l10n-ignore
        accents = mapOf('г' to "ґ"),
        onL2 = "ґ",
    )

    val all: List<TextLayout> =
        listOf(english, czech, german, spanish, french, portuguese).map { TextLayout(it) } + TextLayout(ukrainian, latin = english)

    /**
     * The layout for a language tag (`cs`, `de-AT`, `pt_BR`), or null for a language without one: Japanese, Korean and Chinese need
     * composition only a real input method does well, so the caller uses the system keyboard.
     */
    fun forTag(tag: String): TextLayout? {
        val language = tag.substringBefore('-').substringBefore('_')
        return all.firstOrNull { it.tag.substringBefore('-').equals(language, ignoreCase = true) }
    }

    /** The PIN pad: digits, Backspace, the cursor and Done; a [secret] field's eye is beside the 0. */
    fun digitRows(secret: Boolean): List<List<KeyDef>> = listOf(
        chars("123") + backspace(100),
        chars("456") + key(TextKeys.LEFT, 100, glyph = KeyGlyph.ARROW),
        chars("789") + key(TextKeys.RIGHT, 100, glyph = KeyGlyph.ARROW),
        (if (secret) listOf(key(TextKeys.REVEAL, 100), char('0')) else listOf(char('0').copy(weight = 200f))) + done(200),
    )
}

private fun char(char: Char) = KeyDef(TextKeys.ofChar(char), char.toString(), 100f, KeyKind.CHAR, KeyGlyph.TEXT)

private fun chars(chars: String) = chars.map(::char)

private fun key(code: Int, weight: Int, kind: KeyKind = KeyKind.SPECIAL, glyph: KeyGlyph = KeyGlyph.TEXT) =
    KeyDef(code, legend = "", weight.toFloat(), kind, glyph)

private fun backspace(weight: Int) = key(TextKeys.BACKSPACE, weight)

private fun done(weight: Int) = key(TextKeys.DONE, weight, KeyKind.HIDE, KeyGlyph.HIDE)
