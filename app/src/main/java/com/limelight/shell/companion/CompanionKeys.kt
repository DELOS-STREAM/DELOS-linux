package com.limelight.shell.companion

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.limelight.shell.keyboard.FullKeyboardKeys
import com.limelight.shell.keyboard.KeyDef
import com.limelight.shell.keyboard.KeyGlyph
import com.limelight.shell.keyboard.KeyGrid
import com.limelight.shell.keyboard.KeyKind
import com.limelight.shell.keyboard.KeyLabel
import com.limelight.shell.keyboard.KeySpan
import com.limelight.shell.keyboard.TextLayout
import com.limelight.shell.keyboard.TextLayouts
import com.limelight.shell.keyboard.isModifierCode
import com.limelight.shell.keyboard.isShiftCode
import com.limelight.shell.keyboard.keyLabel
import com.limelight.shell.platform.ShellKeys

/*
 * The logic of the companion's keyboard (docs/DUAL_SCREEN.md): which keys it has, where they lie and what the fingers on them send. No drawing here, so it
 * is unit tested (CompanionKeysTest).
 */

/**
 * The keys of the companion's keyboard: five rows made of the Full keyboard's own keys ([FullKeyboardKeys]: codes and US signs) in the letter order of the
 * app's language ([TextLayouts]). A Latin letter sends its own key, which types that letter whatever layout the PC has. A script of its own (Ukrainian) sends
 * the key at the letter's place, as a real keyboard does, and shows that key's Latin sign too: which one is typed is the PC's language switch.
 */
internal object CompanionKeys {
    /** Swaps the letters for F1 to F12, the signs and the navigation keys; it sends nothing. */
    const val FN = -20

    private val full = FullKeyboardKeys.rows.flatten().associateBy { it.code }

    /** The bottom row, the same under the letters and under the Fn rows. */
    private val bottom = listOf(
        wide(ShellKeys.KEYCODE_CTRL_LEFT, 1.4f), KeyDef(FN, "Fn", 1.2f, KeyKind.SPECIAL, KeyGlyph.TEXT), wide(ShellKeys.KEYCODE_META_LEFT, 1.2f),
        wide(ShellKeys.KEYCODE_ALT_LEFT, 1.2f), wide(ShellKeys.KEYCODE_SPACE, 3.4f),
        wide(ShellKeys.KEYCODE_DPAD_LEFT, 1f), wide(ShellKeys.KEYCODE_DPAD_DOWN, 1f), wide(ShellKeys.KEYCODE_DPAD_RIGHT, 1f),
    )
    private val escape = wide(ShellKeys.KEYCODE_ESCAPE, 1.15f).copy(legend = "Esc")
    private val backspace = wide(ShellKeys.KEYCODE_DEL, 1.3f)

    /** The layout for a language tag, English for a language the keyboard has no letters of (Japanese, Korean, Chinese). */
    fun layout(tag: String): TextLayout = TextLayouts.forTag(tag) ?: TextLayouts.all.first()

    fun letters(layout: TextLayout): List<List<KeyDef>> {
        val (first, second, third) = layout.letters.rows
        val latin = layout.latin?.rows
        // The longer rows of a script of its own take their room from the wide keys
        val script = latin != null
        return listOf(
            listOf(escape) + chars("1234567890") + backspace,
            listOf(wide(ShellKeys.KEYCODE_TAB, if (script) 1.2f else 1.45f)) +
                if (latin != null) places(first, latin[0] + "[]") else chars("$first/"),
            listOf(wide(ShellKeys.KEYCODE_CAPS_LOCK, if (script) 1.4f else 1.6f)) +
                (if (latin != null) places(second, latin[1] + ";'") else chars(second)) + wide(ShellKeys.KEYCODE_ENTER, if (script) 1.6f else 1.9f),
            listOf(wide(ShellKeys.KEYCODE_SHIFT_LEFT, if (script) 1.6f else 1.9f)) +
                // The slash key of the Cyrillic layouts types the full stop and the comma
                (if (latin != null) places(third, latin[2] + ",.") + char('/').copy(legend = ",.") else chars("$third,.")) + wide(ShellKeys.KEYCODE_DPAD_UP, 1.2f),
            bottom,
        )
    }

    /** What Fn shows instead of the letters. */
    val functions: List<List<KeyDef>> = listOf(
        listOf(escape) + functionKeys(1..6) + backspace,
        listOf(wide(ShellKeys.KEYCODE_TAB, 1.15f)) + functionKeys(7..12) + wide(ShellKeys.KEYCODE_FORWARD_DEL, 1.3f),
        listOf(wide(ShellKeys.KEYCODE_CAPS_LOCK, 1.6f)) + chars("`-=[]\\;'/") + wide(ShellKeys.KEYCODE_ENTER, 1.9f),
        listOf(
            wide(ShellKeys.KEYCODE_SHIFT_LEFT, 1.9f), wide(ShellKeys.KEYCODE_INSERT, 1.2f), wide(ShellKeys.KEYCODE_MOVE_HOME, 1.2f), wide(ShellKeys.KEYCODE_MOVE_END, 1.2f),
            wide(ShellKeys.KEYCODE_PAGE_UP, 1.2f), wide(ShellKeys.KEYCODE_PAGE_DOWN, 1.2f), wide(ShellKeys.KEYCODE_DPAD_UP, 1.2f),
        ),
        bottom,
    )

    /**
     * What [key] shows now ([keyLabel]), with what the small sign over it says: a digit's or a sign's other character, and on a script's letter the Latin sign the
     * same key types.
     */
    fun label(key: KeyDef, shift: Boolean, caps: Boolean): KeyLabel {
        val own = keyLabel(key, shift, caps)
        if (own.secondary != null || key.kind != KeyKind.CHAR || key.legend.length != 1) return own
        if (key.legend[0].isDigit()) return KeyLabel(own.primary, keyLabel(key, !shift, caps).primary)
        val latin = full.getValue(key.code)
        return if (latin.legend == key.legend) own else KeyLabel(own.primary, keyLabel(latin, shift, caps).primary)
    }

    /** Function keys lie one step back; the space bar is as bright as the letters. */
    fun quiet(key: KeyDef): Boolean = key.quiet && key.code != ShellKeys.KEYCODE_SPACE

    private fun wide(code: Int, weight: Float) = full.getValue(code).copy(weight = weight, marginStart = false, marginEnd = false)

    private fun functionKeys(numbers: IntRange) = numbers.map { wide(ShellKeys.KEYCODE_F1 + it - 1, 1f) }

    /** The key that types [c] without Shift. */
    private fun char(c: Char): KeyDef {
        val key = full.values.first { if (it.glyph == KeyGlyph.STACKED) it.legend[1] == c else it.legend == c.uppercase() }
        return key.copy(weight = 1f)
    }

    private fun chars(text: String) = text.map(::char)

    /** The letters [text] on the keys that type [latin] on a US keyboard. */
    private fun places(text: String, latin: String) = text.mapIndexed { i, c -> char(latin[i]).copy(legend = c.uppercase(), glyph = KeyGlyph.TEXT) }
}

/** Where the keys of [rows] lie on the plate: rows of one height, the keys of a row by their weights ([KeyGrid.layoutSpans]). */
internal class CompanionKeyPlate(val rows: List<List<KeyDef>>) {
    fun spans(row: Int, width: Float, gap: Float): List<KeySpan> = KeyGrid.layoutSpans(rows[row], width, gap, sep = 0f)

    fun rowHeight(height: Float, gap: Float): Float = (height - gap * (rows.size - 1)) / rows.size

    /** The key nearest to a finger at [x], [y]: one between two keys, or on the plate's edge, still presses a key. */
    fun keyAt(x: Float, y: Float, width: Float, height: Float, gap: Float): KeyDef {
        val row = ((y + gap / 2) / (rowHeight(height, gap) + gap)).toInt().coerceIn(rows.indices)
        val col = spans(row, width, gap).indexOfFirst { x < it.end + gap / 2 }
        return rows[row][if (col < 0) rows[row].lastIndex else col]
    }
}

/** The bubble over the key [code] with the character it types. */
internal class CompanionKeyPopup(val code: Int, val text: String)

/**
 * The fingers on the companion's keyboard and what they [send] to the PC: a key goes down when its finger lands and up when it lifts; the PC repeats a held
 * key itself, so nothing is sent twice.
 *
 * A tap on Shift, Ctrl, Alt or Win latches it: it stays down on the PC for the next key and goes up with it (or before the key after that, when that one
 * lands first); a second tap lets it go. Held longer than [TAP_MS], or while another key was pressed, it is an ordinary key. Caps Lock only shows what this
 * keyboard pressed, the PC's own is not known.
 *
 * Whatever is down is remembered, and [releaseAll] lets go of all of it: a key must never stay pressed in a game. Used on the main thread only.
 */
@Stable
internal class CompanionKeyState(caps: Boolean = false, private val onCaps: (Boolean) -> Unit = {}, private val send: (code: Int, down: Boolean) -> Unit) {
    /** The keys under a finger. */
    var pressed by mutableStateOf<Set<Int>>(emptySet())
        private set
    var latched by mutableStateOf<Set<Int>>(emptySet())
        private set
    var capsOn by mutableStateOf(caps)
        private set
    var fn by mutableStateOf(false)
        private set

    /** The last bubble; it shows while [popupOn] and fades out in its place after that. */
    var popup by mutableStateOf<CompanionKeyPopup?>(null)
        private set
    var popupOn by mutableStateOf(false)
        private set

    val shifted: Boolean get() = pressed.any(::isShiftCode) || latched.any(::isShiftCode)

    private class Finger(val code: Int, val since: Long) {
        /** A modifier: it was latched when the finger landed, or another key was pressed with it, so lifting lets it go. */
        var ends = false
    }

    private val fingers = HashMap<Long, Finger>()

    /** What is down on the PC, in the order it went down. */
    private val down = LinkedHashSet<Int>()

    /** The key that is down with the latched modifiers: they go up with it. */
    private var carrier: Int? = null

    fun press(id: Long, key: KeyDef, now: Long) {
        val code = key.code
        // A second finger on a held key adds nothing
        if (code in pressed) return
        val finger = Finger(code, now)
        fingers[id] = finger
        when {
            code == CompanionKeys.FN -> fn = !fn
            isModifierCode(code) -> if (code in latched) {
                latched = latched - code
                finger.ends = true
            } else {
                sendDown(code)
            }
            else -> {
                if (carrier != null) releaseLatched()
                for (other in fingers.values) if (isModifierCode(other.code)) other.ends = true
                val text = CompanionKeys.label(key, shifted, capsOn).primary
                if (latched.isNotEmpty()) carrier = code
                if (code == ShellKeys.KEYCODE_CAPS_LOCK) {
                    capsOn = !capsOn
                    onCaps(capsOn)
                }
                sendDown(code)
                if (key.hasPopup && text.length == 1) {
                    popup = CompanionKeyPopup(code, text)
                    popupOn = true
                }
            }
        }
        pressed = pressed + code
    }

    /** The finger lifted; [cancelled]: the system took the gesture away, so nothing may stay behind it. */
    fun lift(id: Long, now: Long, cancelled: Boolean = false) {
        val finger = fingers.remove(id) ?: return
        val code = finger.code
        when {
            code == CompanionKeys.FN -> Unit
            isModifierCode(code) && !finger.ends && !cancelled && now - finger.since <= TAP_MS -> latched = latched + code
            else -> {
                sendUp(code)
                if (carrier == code) releaseLatched()
            }
        }
        pressed = pressed - code
        if (popup?.code == code) popupOn = false
    }

    /** Lets go of every key and modifier, the last one first. The fingers still on the keyboard do nothing until they land again. */
    fun releaseAll() {
        // Not down.reversed(): that is Java 21's own method of the set, which older Android versions lack
        for (code in down.toList().asReversed()) send(code, false)
        down.clear()
        fingers.clear()
        carrier = null
        pressed = emptySet()
        latched = emptySet()
        popupOn = false
    }

    private fun releaseLatched() {
        carrier = null
        for (code in latched.toList().asReversed()) sendUp(code)
        latched = emptySet()
    }

    private fun sendDown(code: Int) {
        down.add(code)
        send(code, true)
    }

    private fun sendUp(code: Int) {
        if (down.remove(code)) send(code, false)
    }

    companion object {
        /** A modifier held no longer than this was tapped. */
        const val TAP_MS = 350L
    }
}
