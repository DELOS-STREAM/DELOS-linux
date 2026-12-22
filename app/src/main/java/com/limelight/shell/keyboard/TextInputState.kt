package com.limelight.shell.keyboard

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import com.limelight.shell.DirectionalRepeater
import com.limelight.shell.MenuDirection
import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.ui.Motion

/** The text field the keyboard types into. An edit shows in [text] and [selection] as soon as it returns. */
interface TextTarget {
    val text: String
    val selection: TextRange

    /** Replaces the selection with [text], the cursor after it. */
    fun commit(text: String)

    /** Deletes [before] code points (not UTF-16 units) before the cursor and [after] after it. */
    fun delete(before: Int, after: Int)

    /** Puts the cursor at [index] of [text]. */
    fun select(index: Int)
}

/** What the text keyboard asks of whoever shows it. It has already closed itself when it calls [done] or [close]. */
interface TextInputHost {
    /** Start or the Done key: the field is finished. */
    fun done()

    /** B on an empty field, or Back: the keyboard went away without finishing. */
    fun close()

    /** The Paste key: hand the clipboard's text to [TextInputState.insert], now or later. */
    fun paste()

    fun haptic(haptic: KeyHaptic)
}

/** What the keyboard has to know about the field it types into. */
@Immutable
data class TextFieldSpec(
    /** In UTF-16 units, as Compose's `InputTransformation.maxLength` counts. */
    val maxLength: Int = Int.MAX_VALUE,
    /** Names and searches: Shift comes on by itself at the start of each word. */
    val capitalizeWords: Boolean = false,
    /** A password or a key: dots, a key that shows them, Latin letters first. */
    val secret: Boolean = false,
    /** A PIN: the number pad, and nothing but digits goes in. */
    val digits: Boolean = false,
)

/** Shift: off, on by itself at the start of a word, on for one character, or locked. */
enum class TextShift { OFF, AUTO, ONCE, CAPS }

/** The open accent strip: the [choices] above the key [code], the one at [index] chosen. */
@Immutable
data class AccentStrip(val code: Int, val choices: List<String>, val index: Int)

/**
 * Everything the text keyboard does: the page of keys it shows, the focused key, Shift, the accents (L2 and the strip a held key opens),
 * the pressed keys and their popup, and the edits it makes to its [TextTarget]. The composables only read it.
 *
 * It has no timers of its own: every input carries its time ([com.limelight.shell.platform.SystemClock.uptimeMillis] base), and whoever
 * shows the keyboard calls [tick] once [wakeAt] has come (not before it). Used on the main thread only.
 */
@Stable
class TextInputState(private val host: TextInputHost) {
    var open by mutableStateOf(false)
        private set

    var layout by mutableStateOf(TextLayouts.all.first())
        private set

    var field by mutableStateOf(TextFieldSpec())
        private set

    /** The symbols page is up. */
    var symbols by mutableStateOf(false)
        private set

    /** A language with a script of its own shows its Latin letters. */
    var latin by mutableStateOf(false)
        private set

    internal var grid by mutableStateOf(KeyGrid(emptyList()))
        private set

    val rows: List<List<KeyDef>> get() = grid.rows

    /** The letters typed now; their tag is the typing language to show. */
    val letters: TextLetters get() = layout.latin?.takeIf { latin } ?: layout.letters

    var focus by mutableStateOf(KeyPos(0, 0))
        private set

    var input by mutableStateOf(InputMode.CONTROLLER)
        private set

    var shift by mutableStateOf(TextShift.OFF)
        private set

    /** A secret field's characters are shown. Hidden again whenever the keyboard closes. */
    var revealed by mutableStateOf(false)
        private set

    var strip by mutableStateOf<AccentStrip?>(null)
        private set

    /** A key with accents is held and its strip has not opened yet: the hint's ring fills over [HOLD_MS]. */
    var holding by mutableStateOf(false)
        private set

    var pressed by mutableStateOf<Set<Int>>(emptySet())
        private set

    var popup by mutableStateOf<KeyPopup?>(null)
        private set

    var popupOn by mutableStateOf(false)
        private set

    /** Counts the moves that hit an edge, of the keyboard or of the open strip; the ring nudges toward [nudgeDirection] for each. */
    var nudgeCount by mutableIntStateOf(0)
        private set
    internal var nudgeDirection by mutableStateOf(MenuDirection.RIGHT)
        private set

    /** When [tick] is next due, null while nothing waits. */
    var wakeAt by mutableStateOf<Long?>(null)
        private set

    private var l2Key by mutableStateOf(false)
    private var l2Axis by mutableStateOf(false)

    /** L2 is held: the keys type their small accent. */
    val accentsHeld: Boolean get() = l2Key || l2Axis

    /** The keys shown have an L2 layer (for the hint). */
    val hasAccents: Boolean get() = onLetters && letters.hasL2

    private val onLetters: Boolean get() = !this.field.digits && !symbols

    /** The key A or a finger holds, with what it types as it was shown when it went down. */
    private class Held(val key: KeyDef, val text: String?, var stripAt: Long, var repeatAt: Long = NEVER)

    /** A button that stands for a key, held; it repeats at [repeatAt]. */
    private class Bound(val code: Int, var repeatAt: Long)

    private var target: TextTarget? = null
    private var anchorX = 0f
    private var held: Held? = null
    private val bound = HashMap<Int, Bound>()

    /** B, Back or Start is down and acts when it is let go, so its release does not reach the screen under the closed keyboard. */
    private var armed: Int? = null
    private var shiftAt = NEVER
    private val pressStart = HashMap<Int, Long>()

    /** Keys let go that still show as pressed, and until when. */
    private val releases = HashMap<Int, Long>()
    private var popupOffAt = NEVER
    private val dpad = DpadTracker()
    private val analog = DirectionalRepeater()

    /** Opens the keyboard for [target], the cursor at the end of its text. Ukrainian starts a [TextFieldSpec.secret] field in Latin. */
    fun open(layout: TextLayout, field: TextFieldSpec, target: TextTarget) {
        close()
        this.layout = layout
        this.field = field
        this.target = target
        symbols = false
        latin = layout.latin != null && field.secret
        shift = TextShift.OFF
        shiftAt = NEVER
        l2Key = false
        l2Axis = false
        input = InputMode.CONTROLLER
        target.select(target.text.length)
        autoCapital(target)
        grid = KeyGrid(pageRows())
        land(KeyPos(if (field.digits) 0 else 1, 0))
        open = true
    }

    /** The keyboard goes away (the field lost the focus); the host is not told. */
    fun close() {
        if (!open) return
        open = false
        revealed = false
        strip = null
        held = null
        holding = false
        bound.clear()
        armed = null
        pressStart.clear()
        releases.clear()
        pressed = emptySet()
        popupOn = false
        popupOffAt = NEVER
        dpad.reset()
        analog.reset()
        target = null
        wakeAt = null
    }

    /** What [key] shows: what it types now, and small above it what L2 changes (or, while L2 is held, what the key is without it). */
    fun label(key: KeyDef): KeyLabel {
        val char = TextKeys.charOf(key.code)
        return when {
            char != null -> {
                val second = letters.second(char)
                if (second != null && accentsHeld) KeyLabel(cased(second), cased(char)) else KeyLabel(cased(char), second?.let(::cased))
            }
            key.code == TextKeys.SYMBOLS -> KeyLabel(if (!symbols) "?123" else if (latin) LATIN else ownScript)
            key.code == TextKeys.SCRIPT -> KeyLabel(if (latin) ownScript else LATIN)
            else -> KeyLabel(key.legend)
        }
    }

    private val ownScript: String get() = if (layout.latin != null) CYRILLIC else LATIN

    /** One character in the case Shift gives it; ß, which has no capital of one letter, stays. */
    private fun cased(char: Char): String = (if (shift == TextShift.OFF) char else char.uppercaseChar()).toString()

    // ---- Controller ----

    /**
     * A key of a controller or a TV remote (the volume keys are the caller's to leave out). Consumed while the keyboard is open. Only the
     * D-pad uses the system's repeats; the other buttons repeat on [wakeAt].
     */
    fun onKey(keyCode: Int, down: Boolean, repeatCount: Int, canceled: Boolean, now: Long): Boolean {
        if (!open) return false
        openDueStrip(now)
        val direction = dpadDirection(keyCode)
        when {
            direction != null -> if (dpad.onKey(direction, down)) move(direction)
            keyCode == ShellKeys.KEYCODE_BUTTON_L2 -> l2Key = down
            !down -> buttonUp(keyCode, canceled, now)
            repeatCount == 0 -> buttonDown(keyCode, now)
        }
        schedule()
        return true
    }

    /** The axes of a controller: the D-pad's hat, the left stick and how far L2 is pulled (0 to 1; many pads send no key for it). */
    fun onMotion(hatX: Float, hatY: Float, stickX: Float, stickY: Float, l2: Float, now: Long): Boolean {
        if (!open) return false
        openDueStrip(now)
        l2Axis = l2 >= L2_THRESHOLD
        dpad.onHat(hatX, hatY, now)?.let(::move)
        val stick = analogDirection(stickX, stickY)
        if (analog.shouldMove(stick, now)) move(stick!!)
        schedule()
        return true
    }

    private fun buttonDown(button: Int, now: Long) {
        input = InputMode.CONTROLLER
        if (strip != null) {
            when (button) {
                ShellKeys.KEYCODE_BUTTON_A, ShellKeys.KEYCODE_DPAD_CENTER -> pick()
                ShellKeys.KEYCODE_BUTTON_B, ShellKeys.KEYCODE_BACK -> strip = null
            }
            return
        }
        when (button) {
            ShellKeys.KEYCODE_BUTTON_A, ShellKeys.KEYCODE_DPAD_CENTER -> hold(grid.key(focus), now)
            ShellKeys.KEYCODE_BUTTON_B -> if (target?.text.isNullOrEmpty()) arm(button, TextKeys.BACKSPACE, now) else bind(button, TextKeys.BACKSPACE, now)
            ShellKeys.KEYCODE_BACK -> armed = button
            ShellKeys.KEYCODE_BUTTON_X -> if (!field.digits) bind(button, TextKeys.SPACE, now)
            ShellKeys.KEYCODE_BUTTON_Y -> if (onLetters) bind(button, TextKeys.SHIFT, now, repeats = false)
            ShellKeys.KEYCODE_BUTTON_L1 -> bind(button, TextKeys.LEFT, now)
            ShellKeys.KEYCODE_BUTTON_R1 -> bind(button, TextKeys.RIGHT, now)
            ShellKeys.KEYCODE_BUTTON_START -> arm(button, TextKeys.DONE, now)
        }
    }

    private fun buttonUp(button: Int, canceled: Boolean, now: Long) {
        when (button) {
            ShellKeys.KEYCODE_BUTTON_A, ShellKeys.KEYCODE_DPAD_CENTER -> if (input == InputMode.CONTROLLER) letGo(canceled, now)
            armed -> {
                armed = null
                releasePress(if (button == ShellKeys.KEYCODE_BUTTON_START) TextKeys.DONE else TextKeys.BACKSPACE, now)
                if (!canceled) leave(finished = button == ShellKeys.KEYCODE_BUTTON_START)
            }
            else -> bound.remove(button)?.let {
                releasePress(it.code, now)
                host.haptic(KeyHaptic.RELEASE)
            }
        }
    }

    private fun arm(button: Int, code: Int, now: Long) {
        armed = button
        showPress(code, now)
        host.haptic(KeyHaptic.PRESS)
    }

    /** [button] works as the key [code]: once now, then again while it is held. */
    private fun bind(button: Int, code: Int, now: Long, repeats: Boolean = true) {
        bound[button] = Bound(code, if (repeats) now + PAD_REPEAT_DELAY_MS else NEVER)
        showPress(code, now)
        host.haptic(KeyHaptic.PRESS)
        edit(code, now)
    }

    private fun move(direction: MenuDirection) {
        input = InputMode.CONTROLLER
        val current = strip
        if (current != null) {
            val index = current.index + when (direction) {
                MenuDirection.LEFT -> -1
                MenuDirection.RIGHT -> 1
                else -> 0
            }
            if (index == current.index || index !in current.choices.indices) nudge(direction) else strip = current.copy(index = index)
            return
        }
        val next = grid.move(focus, anchorX, direction) ?: return nudge(direction)
        focus = next.pos
        anchorX = next.anchorX
        // The key that is held still types when it is let go, but a strip would open over a key the focus has left
        held?.stripAt = NEVER
        held?.repeatAt = NEVER
        holding = false
    }

    private fun nudge(direction: MenuDirection) {
        nudgeDirection = direction
        nudgeCount++
    }

    private fun land(pos: KeyPos) {
        val landed = grid.land(pos)
        focus = landed.pos
        anchorX = landed.anchorX
    }

    // ---- Touch ----

    /** A finger went down on the key [code]; false when it is not on the keyboard shown. A touch beside an open strip closes it. */
    fun touchDown(code: Int, now: Long): Boolean {
        if (!open) return false
        val key = grid.find(code)?.let(grid::key) ?: return false
        openDueStrip(now)
        strip = null
        input = InputMode.TOUCH
        hold(key, now)
        schedule()
        return true
    }

    fun touchUp(code: Int, canceled: Boolean, now: Long) {
        if (!open) return
        openDueStrip(now)
        if (held?.key?.code == code) letGo(canceled, now) else releasePress(code, now)
        schedule()
    }

    /** A finger tapped the choice at [index] of the open strip. */
    fun touchChoice(index: Int) {
        val current = strip ?: return
        if (index !in current.choices.indices) return
        input = InputMode.TOUCH
        strip = current.copy(index = index)
        host.haptic(KeyHaptic.PRESS)
        pick()
        schedule()
    }

    // ---- Keys ----

    /** A key goes down: it acts when it is let go, unless it has accents and is held for [HOLD_MS]. A key still held acts first (rollover). */
    private fun hold(key: KeyDef, now: Long) {
        letGo(canceled = false, now)
        if (!open) return
        val label = label(key)
        val typed = TextKeys.charOf(key.code)
        val hasStrip = typed != null && letters.variants(typed) != null
        held = Held(key, if (typed != null) label.primary else null, if (hasStrip) now + HOLD_MS else NEVER)
        holding = hasStrip
        // Backspace acts at once and repeats, like a button that stands for it
        if (key.code == TextKeys.BACKSPACE) {
            held?.repeatAt = now + PAD_REPEAT_DELAY_MS
            edit(key.code, now)
        }
        showPress(key.code, now)
        if (key.hasPopup) {
            popup = KeyPopup(key.code, label.primary)
            popupOn = true
            popupOffAt = NEVER
        }
        host.haptic(KeyHaptic.PRESS)
    }

    private fun letGo(canceled: Boolean, now: Long) {
        val released = held ?: return
        held = null
        holding = false
        releasePress(released.key.code, now)
        if (popupOn) popupOffAt = now + POPUP_MS
        host.haptic(KeyHaptic.RELEASE)
        if (canceled || released.key.code == TextKeys.BACKSPACE) return
        if (released.text != null) insert(released.text) else activate(released.key.code, now)
    }

    private fun openDueStrip(now: Long) {
        val key = held?.takeIf { it.stripAt <= now }?.key ?: return
        val choices = letters.variants(TextKeys.charOf(key.code)!!)!!.map(::cased)
        held = null
        holding = false
        popupOn = false
        releasePress(key.code, now)
        strip = AccentStrip(key.code, choices, index = 1)
        host.haptic(KeyHaptic.LATCH)
    }

    private fun pick() {
        val picked = strip ?: return
        strip = null
        insert(picked.choices[picked.index])
    }

    /** What a key that types no character does when it is pressed. */
    private fun activate(code: Int, now: Long) {
        when (code) {
            TextKeys.SYMBOLS -> showPage(symbols = !symbols, latin = latin)
            // From the symbols it goes straight to the other script's letters
            TextKeys.SCRIPT -> showPage(symbols = false, latin = !latin)
            TextKeys.REVEAL -> revealed = !revealed
            TextKeys.PASTE -> host.paste()
            TextKeys.DONE -> leave(finished = true)
            else -> edit(code, now)
        }
    }

    /** The keys a button can stand for too. */
    private fun edit(code: Int, now: Long) {
        when (code) {
            TextKeys.BACKSPACE -> backspace()
            TextKeys.SPACE -> insert(" ")
            TextKeys.LEFT -> moveCursor(forward = false)
            TextKeys.RIGHT -> moveCursor(forward = true)
            TextKeys.SHIFT -> toggleShift(now)
        }
    }

    private fun leave(finished: Boolean) {
        close()
        if (finished) host.done() else host.close()
    }

    private fun showPage(symbols: Boolean, latin: Boolean) {
        this.symbols = symbols
        this.latin = latin
        val before = grid.key(focus).code
        grid = KeyGrid(pageRows())
        val pos = KeyPos(focus.row, focus.col.coerceAtMost(rows[focus.row].lastIndex))
        // The key that switched the page stays under the focus, and so does the column the player came down
        if (grid.key(pos).code == before) focus = pos else land(pos)
    }

    private fun pageRows() = when {
        field.digits -> TextLayouts.digitRows(field.secret)
        symbols -> layout.symbolRows(field.secret)
        else -> layout.letterRows(latin, field.secret)
    }

    /** On for one character; a second press within [DOUBLE_PRESS_MS] locks it. */
    private fun toggleShift(now: Long) {
        shift = when (shift) {
            TextShift.CAPS -> TextShift.OFF
            TextShift.ONCE -> if (shiftAt != NEVER && now - shiftAt < DOUBLE_PRESS_MS) TextShift.CAPS else TextShift.OFF
            TextShift.OFF -> TextShift.ONCE
            // The capital that came by itself is not wanted here
            TextShift.AUTO -> TextShift.OFF
        }
        shiftAt = if (shift == TextShift.ONCE) now else NEVER
    }

    // ---- Text ----

    /**
     * Types [text] over the selection: a key's character or the clipboard. Line breaks and other control characters are left out (the
     * fields have one line), a PIN takes only digits, and what does not fit in [TextFieldSpec.maxLength] is cut.
     */
    fun insert(text: String) {
        val target = target ?: return
        val clean = text.filterNot(Char::isISOControl)
        if (field.digits && clean.any { it !in '0'..'9' }) return
        val room = field.maxLength - (target.text.length - target.selection.length)
        val fitting = if (clean.length <= room) clean else clean.substring(0, boundary(clean, room.coerceAtLeast(0)))
        if (fitting.isEmpty()) return
        target.commit(fitting)
        if (shift == TextShift.ONCE) shift = TextShift.OFF
        autoCapital(target)
    }

    private fun backspace() {
        val target = target ?: return
        val selection = target.selection
        if (!selection.collapsed) target.commit("") else if (selection.start > 0) target.delete(1, 0)
        autoCapital(target)
    }

    private fun moveCursor(forward: Boolean) {
        val target = target ?: return
        val selection = target.selection
        val index = when {
            !selection.collapsed -> if (forward) selection.max else selection.min
            forward -> next(target.text, selection.end)
            else -> previous(target.text, selection.start)
        }
        target.select(index)
        autoCapital(target)
    }

    /** Shift follows the cursor in a field that capitalizes words, unless the player set it. */
    private fun autoCapital(target: TextTarget) {
        if (!field.capitalizeWords || shift == TextShift.ONCE || shift == TextShift.CAPS) return
        val cursor = target.selection.min
        shift = if (cursor == 0 || target.text[cursor - 1].isWhitespace()) TextShift.AUTO else TextShift.OFF
    }

    private fun previous(text: String, index: Int): Int = if (index <= 0) 0 else boundary(text, index - 1)

    private fun next(text: String, index: Int): Int = when {
        index >= text.length -> text.length
        splitsPair(text, index + 1) -> index + 2
        else -> index + 1
    }

    /** [index], or the one before it when it lies inside a surrogate pair. */
    private fun boundary(text: String, index: Int): Int = if (splitsPair(text, index)) index - 1 else index

    private fun splitsPair(text: String, index: Int): Boolean =
        index in 1 until text.length && text[index - 1].isHighSurrogate() && text[index].isLowSurrogate()

    // ---- Time ----

    /** Does what is due at [now]: opens the strip of a held key, repeats held buttons, lets go of keys that were only tapped. */
    fun tick(now: Long) {
        if (!open) return
        openDueStrip(now)
        dpad.repeat(now)?.let(::move)
        held?.takeIf { it.repeatAt <= now }?.let {
            it.repeatAt = now + PAD_REPEAT_INTERVAL_MS
            edit(it.key.code, now)
        }
        // A strip stops the buttons held behind it
        if (strip == null) {
            for (button in bound.values) {
                if (button.repeatAt > now) continue
                button.repeatAt = now + PAD_REPEAT_INTERVAL_MS
                edit(button.code, now)
            }
        }
        val due = releases.filterValues { it <= now }.keys
        if (due.isNotEmpty()) {
            releases.keys.removeAll(due)
            pressed = pressed - due
        }
        if (popupOffAt <= now) {
            popupOn = false
            popupOffAt = NEVER
        }
        schedule()
    }

    private fun schedule() {
        if (!open) return
        var next = minOf(minOf(held?.stripAt ?: NEVER, held?.repeatAt ?: NEVER), dpad.repeatAt ?: NEVER, popupOffAt)
        if (strip == null) for (button in bound.values) next = minOf(next, button.repeatAt)
        for (at in releases.values) next = minOf(next, at)
        wakeAt = next.takeIf { it != NEVER }
    }

    private fun showPress(code: Int, now: Long) {
        releases.remove(code)
        pressStart[code] = now
        pressed = pressed + code
    }

    /** The key stops showing as pressed, but not before it was shown for [Motion.PRESS_HOLD]: a tap is still seen. */
    private fun releasePress(code: Int, now: Long) {
        val until = (pressStart.remove(code) ?: return) + Motion.PRESS_HOLD
        if (until <= now) pressed = pressed - code else releases[code] = until
    }

    companion object {
        /** Android's long-press time: a key held this long opens its accents. */
        const val HOLD_MS = 400L

        /** Two presses of Shift this close lock it. */
        const val DOUBLE_PRESS_MS = 400L

        /** The popup stays this long after the release, as the Full keyboard's. */
        private const val POPUP_MS = 75L
        private const val L2_THRESHOLD = .5f
        private const val NEVER = Long.MAX_VALUE

        /** The page keys' legends, the same in every language. */
        private const val LATIN = "ABC" // l10n-ignore
        private const val CYRILLIC = "АБВ" // l10n-ignore
    }
}
