package com.limelight.shell.keyboard

import androidx.compose.ui.text.TextRange
import com.limelight.shell.MenuDirection
import com.limelight.shell.platform.ShellKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextInputStateTest {
    /** A field as Compose keeps one: UTF-16 indexes, deletes in code points. */
    private class Field(override var text: String = "") : TextTarget {
        override var selection = TextRange(text.length)

        override fun commit(text: String) {
            val start = selection.min
            this.text = this.text.replaceRange(start, selection.max, text)
            selection = TextRange(start + text.length)
        }

        override fun delete(before: Int, after: Int) {
            val start = text.offsetByCodePoints(selection.min, -before)
            val end = text.offsetByCodePoints(selection.max, after)
            text = text.removeRange(start, end)
            selection = TextRange(start)
        }

        override fun select(index: Int) {
            selection = TextRange(index)
        }
    }

    private class Host : TextInputHost {
        var done = 0
        var closed = 0
        var onDone: () -> Unit = {}
        var onPaste: () -> Unit = {}
        override fun done() { done++; onDone() }
        override fun close() { closed++ }
        override fun paste() = onPaste()
        override fun haptic(haptic: KeyHaptic) = Unit
    }

    private val host = Host()
    private val state = TextInputState(host)
    private var field = Field()
    private var now = 1_000L

    private fun open(tag: String = "en", spec: TextFieldSpec = TextFieldSpec(), text: String = "") {
        field = Field(text)
        state.open(TextLayouts.forTag(tag)!!, spec, field)
    }

    private fun down(button: Int) = state.onKey(button, down = true, repeatCount = 0, canceled = false, now = now)

    private fun up(button: Int, canceled: Boolean = false) = state.onKey(button, down = false, repeatCount = 0, canceled = canceled, now = now)

    private fun press(button: Int) {
        down(button)
        now += 50
        up(button)
        now += 1_000
        state.tick(now)
    }

    private fun move(direction: MenuDirection) = press(
        when (direction) {
            MenuDirection.UP -> ShellKeys.KEYCODE_DPAD_UP
            MenuDirection.DOWN -> ShellKeys.KEYCODE_DPAD_DOWN
            MenuDirection.LEFT -> ShellKeys.KEYCODE_DPAD_LEFT
            MenuDirection.RIGHT -> ShellKeys.KEYCODE_DPAD_RIGHT
        },
    )

    /** Moves the focus to [code] with the D-pad only. */
    private fun focus(code: Int) {
        val to = state.grid.find(code) ?: error("no key $code")
        while (state.focus.row != to.row) move(if (state.focus.row < to.row) MenuDirection.DOWN else MenuDirection.UP)
        while (state.focus.col != to.col) move(if (state.focus.col < to.col) MenuDirection.RIGHT else MenuDirection.LEFT)
    }

    private fun key(code: Int) {
        focus(code)
        press(A)
    }

    private fun key(char: Char) = key(TextKeys.ofChar(char))

    private fun hold(char: Char) {
        focus(TextKeys.ofChar(char))
        down(A)
        now += TextInputState.HOLD_MS
        state.tick(now)
        up(A)
    }

    /** The key that types [char] by itself or from its strip, and the strip's index (0: the key itself). */
    private fun source(char: Char): Pair<Char, Int>? {
        for (code in state.rows.flatten().map { it.code }) {
            val key = TextKeys.charOf(code) ?: continue
            val index = (state.letters.variants(key) ?: key.toString()).indexOf(char)
            if (index >= 0) return key to index
        }
        return null
    }

    private fun type(char: Char) {
        val lower = if (char == 'ẞ') char else char.lowercaseChar()
        val (key, index) = source(lower) ?: error("${state.layout.tag} cannot type $char")
        if (char != lower) press(Y)
        if (index == 0) {
            key(key)
            return
        }
        hold(key)
        repeat(index - 1) { move(MenuDirection.RIGHT) }
        press(A)
    }

    // ---- Focus ----

    @Test
    fun theDpadReachesEveryKeyFromEveryKeyOnEveryPage() {
        val opened = TextLayouts.all.flatMap { layout ->
            listOf(false, true).flatMap { secret ->
                listOf(layout.letterRows(false, secret), layout.letterRows(true, secret), layout.symbolRows(secret))
            }
        } + listOf(TextLayouts.digitRows(false), TextLayouts.digitRows(true))
        for (rows in opened) {
            val grid = KeyGrid(rows)
            val all = rows.flatMapIndexed { r, row -> row.indices.map { KeyPos(r, it) } }
            for (start in all) {
                val first = grid.land(start)
                val seen = hashSetOf(first)
                val queue = ArrayDeque(listOf(first))
                while (queue.isNotEmpty()) {
                    val at = queue.removeFirst()
                    for (direction in MenuDirection.entries) grid.move(at.pos, at.anchorX, direction)?.let { if (seen.add(it)) queue += it }
                }
                assertEquals("from $start", all.toSet(), seen.map { it.pos }.toSet())
            }
        }
    }

    @Test
    fun theFocusStartsOnTheFirstLetterOrDigit() {
        open("uk")
        assertEquals('й', TextKeys.charOf(state.grid.key(state.focus).code))
        open(spec = TextFieldSpec(digits = true))
        assertEquals('1', TextKeys.charOf(state.grid.key(state.focus).code))
    }

    @Test
    fun anEdgeNudgesAndKeepsTheFocus() {
        open()
        val before = state.focus
        move(MenuDirection.LEFT)
        assertEquals(before, state.focus)
        assertEquals(1, state.nudgeCount)
        assertEquals(MenuDirection.LEFT, state.nudgeDirection)
    }

    @Test
    fun theHatMovesOnceAndRepeatsWhileHeld() {
        open()
        state.onMotion(1f, 0f, 0f, 0f, 0f, now)
        assertEquals(1, state.focus.col)
        assertEquals(now + PAD_REPEAT_DELAY_MS, state.wakeAt)
        now += PAD_REPEAT_DELAY_MS
        state.tick(now)
        assertEquals(2, state.focus.col)
        state.onMotion(0f, 0f, 0f, 0f, 0f, now)
        assertNull(state.wakeAt)
    }

    // ---- What can be typed ----

    @Test
    fun everyLetterOfEveryAlphabetCanBeTypedInBothCases() {
        val latin = "abcdefghijklmnopqrstuvwxyz"
        val alphabets = mapOf(
            "en" to latin,
            "cs" to latin + "áčďéěíňóřšťúůýž",
            "de" to latin + "äöüß",
            "es" to latin + "áéíóúüñ",
            "fr" to latin + "àâæçéèêëîïôœùûüÿ",
            "pt-BR" to latin + "áâãàçéêíóôõú",
            "uk" to "абвгґдеєжзиіїйклмнопрстуфхцчшщьюя’",
        )
        assertEquals(TextLayouts.all.map { it.tag }.toSet(), alphabets.keys)
        for ((tag, alphabet) in alphabets) {
            open(tag)
            alphabet.forEach(::type)
            assertEquals(tag, alphabet, field.text)
            open(tag)
            // ß has no capital of one letter; its own capital ẞ is typed as itself
            val capitals = alphabet.map { if (it == 'ß') 'ẞ' else it.uppercaseChar() }
            capitals.forEach(::type)
            assertEquals(tag, capitals.joinToString(""), field.text)
        }
    }

    @Test
    fun ukrainianTypesLatinAfterTheSwitchAndGoesBack() {
        open("uk")
        key('ф')
        key(TextKeys.SCRIPT)
        assertEquals("en", state.letters.tag)
        "abcdefghijklmnopqrstuvwxyz'".forEach(::type)
        key(TextKeys.SCRIPT)
        key('я')
        assertEquals("фabcdefghijklmnopqrstuvwxyz'я", field.text)
    }

    @Test
    fun everySymbolTypesItself() {
        for (layout in TextLayouts.all) {
            open(layout.tag)
            key(TextKeys.SYMBOLS)
            val symbols = state.rows.flatten().filter { it.kind == KeyKind.CHAR }
            symbols.forEach { key(it.code) }
            assertEquals(layout.tag, symbols.joinToString("") { it.legend }, field.text)
        }
    }

    @Test
    fun spanishOpensItsSentencesFromTheSymbols() {
        open("es")
        key(TextKeys.SYMBOLS)
        hold('?')
        press(A)
        hold('!')
        press(A)
        assertEquals("¿¡", field.text)
    }

    // ---- L2 ----

    @Test
    fun l2TypesTheSmallAccentWhileItIsHeld() {
        open("cs")
        down(L2)
        "escu".forEach { key(it) }
        press(Y)
        key('r')
        up(L2)
        key('e')
        assertEquals("ěščůŘe", field.text)
    }

    @Test
    fun l2ShowsWhatTheKeyWillType() {
        open("de")
        val s = state.grid.key(state.grid.find(TextKeys.ofChar('s'))!!)
        assertEquals(KeyLabel("s", "ß"), state.label(s))
        press(Y)
        assertEquals(KeyLabel("S", "ß"), state.label(s))
        state.onMotion(0f, 0f, 0f, 0f, 1f, now)
        assertEquals(KeyLabel("ß", "S"), state.label(s))
        state.onMotion(0f, 0f, 0f, 0f, 0f, now)
        assertEquals(KeyLabel("S", "ß"), state.label(s))
    }

    @Test
    fun aKeyWithoutAnAccentIsTheSameWithL2AndEnglishHasNoLayer() {
        open("cs")
        assertTrue(state.hasAccents)
        down(L2)
        key('b')
        assertEquals("b", field.text)
        open("en")
        assertFalse(state.hasAccents)
        down(L2)
        key('e')
        assertEquals("e", field.text)
    }

    @Test
    fun anAccentLetGoTogetherWithL2IsStillTheOneThatWasShown() {
        open("uk")
        focus(TextKeys.ofChar('г'))
        down(L2)
        down(A)
        up(L2)
        up(A)
        assertEquals("ґ", field.text)
    }

    // ---- Hold ----

    @Test
    fun aHoldOpensTheStripOnTheFirstAccentAndAOnlyThenTypes() {
        open("cs")
        focus(TextKeys.ofChar('e'))
        down(A)
        assertTrue(state.holding)
        assertEquals(now + TextInputState.HOLD_MS, state.wakeAt)
        now += TextInputState.HOLD_MS - 1
        state.tick(now)
        assertNull(state.strip)
        now++
        state.tick(now)
        assertEquals(AccentStrip(TextKeys.ofChar('e'), listOf("e", "ě", "é"), 1), state.strip)
        assertFalse(state.holding)
        up(A)
        assertEquals("", field.text)
        move(MenuDirection.RIGHT)
        move(MenuDirection.RIGHT)
        assertEquals(2, state.strip!!.index)
        assertEquals(1, state.nudgeCount)
        press(A)
        assertNull(state.strip)
        assertEquals("é", field.text)
    }

    @Test
    fun bClosesTheStripWithoutDeletingOrClosingTheKeyboard() {
        open("de", text = "x")
        hold('a')
        assertNotNull(state.strip)
        press(B)
        assertNull(state.strip)
        assertEquals("x", field.text)
        assertTrue(state.open)
    }

    @Test
    fun aShortPressOrAKeyWithoutAccentsTypesOnRelease() {
        open("cs")
        focus(TextKeys.ofChar('e'))
        down(A)
        now += TextInputState.HOLD_MS - 1
        up(A)
        focus(TextKeys.ofChar('b'))
        down(A)
        now += 5_000
        state.tick(now)
        assertNull(state.strip)
        up(A)
        assertEquals("eb", field.text)
    }

    @Test
    fun aReleaseThatArrivesBeforeALateTimerIsStillAHold() {
        open("cs")
        focus(TextKeys.ofChar('e'))
        down(A)
        now += TextInputState.HOLD_MS + 20
        up(A)
        assertNotNull(state.strip)
        assertEquals("", field.text)
    }

    @Test
    fun theFocusLeavingAHeldKeyTypesThatKeyAndOpensNoStrip() {
        open("cs")
        focus(TextKeys.ofChar('e'))
        down(A)
        now += 100
        down(ShellKeys.KEYCODE_DPAD_RIGHT)
        now += TextInputState.HOLD_MS
        state.tick(now)
        up(A)
        assertNull(state.strip)
        assertEquals("e", field.text)
    }

    @Test
    fun aCancelledPressTypesNothing() {
        open()
        down(A)
        up(A, canceled = true)
        assertEquals("", field.text)
    }

    // ---- Touch ----

    @Test
    fun aFingerTypesHoldsAndPicksAVariant() {
        open("cs")
        val e = TextKeys.ofChar('e')
        state.touchDown(e, now)
        state.touchUp(e, false, now + 50)
        state.touchDown(e, now + 100)
        state.tick(now + 100 + TextInputState.HOLD_MS)
        state.touchUp(e, false, now + 600)
        state.touchChoice(2)
        assertEquals("eé", field.text)
        assertEquals(InputMode.TOUCH, state.input)
    }

    @Test
    fun overlappingTouchesTypeBothKeysInOrder() {
        open()
        val a = TextKeys.ofChar('a')
        val b = TextKeys.ofChar('b')
        state.touchDown(a, now)
        state.touchDown(b, now + 40)
        state.touchUp(a, false, now + 60)
        state.touchUp(b, false, now + 90)
        assertEquals("ab", field.text)
        state.tick(now + 1_000)
        assertTrue(state.pressed.isEmpty())
        assertFalse(state.popupOn)
        assertNull(state.wakeAt)
    }

    // ---- Shift ----

    @Test
    fun shiftIsForOneCharacter() {
        open()
        press(Y)
        key('a')
        key('b')
        assertEquals("Ab", field.text)
    }

    @Test
    fun aQuickSecondPressLocksShiftUntilTheNextOne() {
        open()
        quickShiftTwice()
        assertEquals(TextShift.CAPS, state.shift)
        key('a')
        key('b')
        press(Y)
        key('c')
        assertEquals("ABc", field.text)
    }

    @Test
    fun aSlowSecondPressTurnsShiftOff() {
        open()
        press(Y)
        press(Y)
        assertEquals(TextShift.OFF, state.shift)
    }

    @Test
    fun theShiftKeyWorksLikeY() {
        open()
        key(TextKeys.SHIFT)
        key('a')
        assertEquals("A", field.text)
    }

    @Test
    fun wordsStartWithACapitalWhereTheFieldAsks() {
        open(spec = TextFieldSpec(capitalizeWords = true))
        assertEquals(TextShift.AUTO, state.shift)
        "ab".forEach { key(it) }
        press(X)
        "cd".forEach { key(it) }
        assertEquals("Ab Cd", field.text)
        repeat(2) { press(L1) }
        assertEquals(TextShift.AUTO, state.shift)
        press(R1)
        assertEquals(TextShift.OFF, state.shift)
        repeat(4) { press(B) }
        assertEquals("d", field.text)
        assertEquals(TextShift.AUTO, state.shift)
    }

    @Test
    fun aFieldThatDoesNotAskGetsNoCapitals() {
        open()
        assertEquals(TextShift.OFF, state.shift)
        key('a')
        press(X)
        key('b')
        assertEquals("a b", field.text)
    }

    @Test
    fun capsStaysOnAcrossWordsOfACapitalizingField() {
        open(spec = TextFieldSpec(capitalizeWords = true), text = "x")
        quickShiftTwice()
        key('a')
        press(X)
        "bc".forEach { key(it) }
        assertEquals("xA BC", field.text)
    }

    // ---- Pages ----

    @Test
    fun thePageKeysNameWhereTheyGo() {
        open("uk")
        assertEquals("?123" to "ABC", pageLabels())
        key(TextKeys.SCRIPT)
        assertEquals("?123" to "АБВ", pageLabels())
        key(TextKeys.SYMBOLS)
        assertEquals("ABC" to "АБВ", pageLabels())
        key(TextKeys.SCRIPT)
        assertFalse(state.symbols)
        assertEquals("uk", state.letters.tag)
        key(TextKeys.SYMBOLS)
        assertEquals("АБВ" to "ABC", pageLabels())
    }

    @Test
    fun shiftIsLeftAloneOnTheSymbolsPage() {
        open()
        key(TextKeys.SYMBOLS)
        press(Y)
        assertEquals(TextShift.OFF, state.shift)
        assertEquals(TextKeys.SYMBOLS, state.grid.key(state.focus).code)
    }

    // ---- Secret fields ----

    @Test
    fun aSecretFieldOpensOnLatinInUkrainianWithTheSwitchAvailable() {
        open("uk", TextFieldSpec(secret = true))
        assertEquals("en", state.letters.tag)
        key(TextKeys.SCRIPT)
        assertEquals("uk", state.letters.tag)
        open("uk")
        assertEquals("uk", state.letters.tag)
    }

    @Test
    fun aRevealedSecretIsHiddenAgainHoweverTheKeyboardCloses() {
        val closings = listOf<() -> Unit>(
            { state.close() },
            { press(START) },
            { press(ShellKeys.KEYCODE_BACK) },
            { key(TextKeys.DONE) },
            { open(spec = TextFieldSpec(secret = true)) },
        )
        for (close in closings) {
            open(spec = TextFieldSpec(secret = true), text = "k")
            assertFalse(state.revealed)
            key(TextKeys.REVEAL)
            assertTrue(state.revealed)
            close()
            assertFalse(state.revealed)
        }
    }

    // ---- Deleting and closing ----

    @Test
    fun bDeletesAndClosesOnlyFromAnEmptyFieldAndOnRelease() {
        open(text = "a")
        press(B)
        assertEquals("", field.text)
        assertTrue(state.open)
        down(B)
        assertTrue(state.open)
        up(B)
        assertFalse(state.open)
        assertEquals(1, host.closed)
        assertEquals(0, host.done)
        assertFalse("the closed keyboard takes no keys", down(A))
    }

    @Test
    fun bHeldEmptiesTheFieldAndDoesNotCloseIt() {
        open(text = "abc")
        down(B)
        now += PAD_REPEAT_DELAY_MS
        repeat(10) {
            state.tick(now)
            now += PAD_REPEAT_INTERVAL_MS
        }
        up(B)
        assertEquals("", field.text)
        assertTrue(state.open)
    }

    @Test
    fun startAndTheDoneKeyFinish() {
        open(text = "a")
        press(START)
        assertFalse(state.open)
        open(text = "a")
        key(TextKeys.DONE)
        assertFalse(state.open)
        assertEquals(2, host.done)
        assertEquals(0, host.closed)
    }

    @Test
    fun theHostCanOpenTheNextFieldFromDone() {
        open(text = "a")
        host.onDone = { open(text = "next") }
        press(START)
        assertTrue(state.open)
        key('q')
        assertEquals("nextq", field.text)
    }

    @Test
    fun theReleaseOfThePressThatOpenedTheKeyboardDoesNothing() {
        open()
        for (button in listOf(A, B, START, ShellKeys.KEYCODE_BACK)) up(button)
        assertTrue(state.open)
        assertEquals("", field.text)
    }

    @Test
    fun aSelectionIsReplacedDeletedOrLeftAtItsEnds() {
        open(text = "abcd")
        field.selection = TextRange(1, 3)
        key('x')
        assertEquals("axd", field.text)
        field.selection = TextRange(3, 1)
        press(B)
        assertEquals("a", field.text)
        open(text = "abcd")
        field.selection = TextRange(1, 3)
        press(R1)
        assertEquals(TextRange(3), field.selection)
        field.selection = TextRange(1, 3)
        press(L1)
        assertEquals(TextRange(1), field.selection)
    }

    // ---- Limits, paste, surrogate pairs ----

    @Test
    fun theMaximumLengthStopsKeysAndCutsAPaste() {
        open(spec = TextFieldSpec(maxLength = 4), text = "ab")
        host.onPaste = { state.insert("XYZ") }
        key(TextKeys.PASTE)
        assertEquals("abXY", field.text)
        key('c')
        assertEquals("abXY", field.text)
        field.selection = TextRange(0, 2)
        key('c')
        assertEquals("cXY", field.text)
    }

    @Test
    fun aTextAlreadyTooLongTakesNothingMore() {
        open(spec = TextFieldSpec(maxLength = 2), text = "abcd")
        key('c')
        assertEquals("abcd", field.text)
    }

    @Test
    fun aPasteIsNotCutInsideASurrogatePair() {
        open(spec = TextFieldSpec(maxLength = 4), text = "ab")
        state.insert("c😀")
        assertEquals("abc", field.text)
    }

    @Test
    fun aPasteLosesItsLineBreaks() {
        open()
        state.insert("a6f1\r\n")
        assertEquals("a6f1", field.text)
    }

    @Test
    fun aPinTakesOnlyDigitsAndHasNoSpaceOrShift() {
        open(spec = TextFieldSpec(digits = true, secret = true, maxLength = 4))
        state.insert("12a")
        assertEquals("", field.text)
        press(X)
        press(Y)
        assertEquals("", field.text)
        assertEquals(TextShift.OFF, state.shift)
        "9072".forEach { key(it) }
        assertEquals("9072", field.text)
        state.insert("1")
        assertEquals("9072", field.text)
    }

    @Test
    fun theCursorAndBackspaceTakeASurrogatePairWhole() {
        open(text = "a😀b")
        press(L1)
        press(L1)
        assertEquals(TextRange(1), field.selection)
        press(R1)
        assertEquals(TextRange(3), field.selection)
        press(B)
        assertEquals("ab", field.text)
        repeat(3) { press(L1) }
        assertEquals(TextRange(0), field.selection)
        repeat(3) { press(R1) }
        assertEquals(TextRange(2), field.selection)
    }

    private fun quickShiftTwice() {
        repeat(2) {
            down(Y)
            now += 50
            up(Y)
            now += 100
        }
    }

    private fun pageLabels(): Pair<String, String> {
        fun label(code: Int) = state.label(state.grid.key(state.grid.find(code)!!)).primary
        return label(TextKeys.SYMBOLS) to label(TextKeys.SCRIPT)
    }

    private companion object {
        const val A = ShellKeys.KEYCODE_BUTTON_A
        const val B = ShellKeys.KEYCODE_BUTTON_B
        const val X = ShellKeys.KEYCODE_BUTTON_X
        const val Y = ShellKeys.KEYCODE_BUTTON_Y
        const val L1 = ShellKeys.KEYCODE_BUTTON_L1
        const val R1 = ShellKeys.KEYCODE_BUTTON_R1
        const val L2 = ShellKeys.KEYCODE_BUTTON_L2
        const val START = ShellKeys.KEYCODE_BUTTON_START
    }
}
