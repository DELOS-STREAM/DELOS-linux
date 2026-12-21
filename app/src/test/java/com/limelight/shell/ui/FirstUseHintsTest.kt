package com.limelight.shell.ui

import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.ShellKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The first-use hints' rules (owner, 2026-12-16): a hint has no timer, it stays until its feature is used or it is closed, and either
 * ends it for good; B closes a hint first and does nothing else, unless Back is what the hint teaches.
 */
class FirstUseHintsTest {
    @Test
    fun `a hint shows until it ends, and at most three times when it never does`() {
        assertTrue(FirstUseHints.eligible(done = false, showings = 0))
        assertTrue(FirstUseHints.eligible(done = false, showings = FirstUseHints.MAX_SHOWINGS - 1))
        assertFalse(FirstUseHints.eligible(done = false, showings = FirstUseHints.MAX_SHOWINGS))
        // Used or closed: never again
        assertFalse(FirstUseHints.eligible(done = true, showings = 0))
    }

    @Test
    fun `a hint's bubble grows out of its pointer's tip`() {
        val size = androidx.compose.ui.geometry.Size(1000f, 200f)
        // Down: the tip at the caret's x on the lower edge (stage px times px per stage px)
        val down = hintTip(HintCaret(HintCaret.Side.DOWN, 250f), 2f, size)
        assertEquals(.5f, down.pivotFractionX, 1e-4f)
        assertEquals(1f, down.pivotFractionY, 0f)
        // To the start: the tip on the start edge at the caret's y
        val start = hintTip(HintCaret(HintCaret.Side.START, 50f), 2f, size)
        assertEquals(0f, start.pivotFractionX, 0f)
        assertEquals(.5f, start.pivotFractionY, 1e-4f)
        // No pointer: its centre
        assertEquals(androidx.compose.ui.graphics.TransformOrigin.Center, hintTip(null, 2f, size))
    }

    @Test
    fun `B and Esc close the hint and nothing else`() {
        for (backIsAction in listOf(false, true)) {
            assertEquals(HintKeyStep.CLOSE, FirstUseHints.key(ShellKeys.KEYCODE_BUTTON_B, 0, backIsAction))
            assertEquals(HintKeyStep.CLOSE, FirstUseHints.key(ShellKeys.KEYCODE_ESCAPE, 0, backIsAction))
        }
    }

    @Test
    fun `the system's Back closes it too, unless Back is what it teaches`() {
        assertEquals(HintKeyStep.CLOSE, FirstUseHints.key(ShellKeys.KEYCODE_BACK, 0, backIsAction = false))
        // A TV remote's stream hint: Back opens the stream menu, which ends the hint
        assertEquals(HintKeyStep.ACT, FirstUseHints.key(ShellKeys.KEYCODE_BACK, 0, backIsAction = true))
        // A Back Android made of an unused B is B: it closes
        assertEquals(HintKeyStep.CLOSE, FirstUseHints.key(ShellKeys.KEYCODE_BACK, KeyEvent.FLAG_FALLBACK, backIsAction = true))
    }

    @Test
    fun `a key is named once, a text with glyphs draws no controls beside it`() {
        val down = listOf(listOf(Glyph.DPAD_DOWN))
        // Steam Deck, 2026-12-19: the text said "press ↓ / S" and the bubble's end showed ↓ / S / wheel again
        assertEquals(emptyList<List<Glyph>>(), HintContent("**Scroll** or press {DOWN} for more. {B} takes you back.", glyphs = down).sideGlyphs)
        assertEquals(emptyList<List<Glyph>>(), HintRow("**Hold** {GUIDE} for Guide.", glyphs = listOf(listOf(Glyph.Pad(GlyphRole.GUIDE)))).sideGlyphs)
        // A gesture or a key named by its label keeps the controls beside it: they are the only place the key shows
        assertEquals(down, HintContent("**Swipe up** for more.", glyphs = down).sideGlyphs)
        assertEquals(down, HintRow("Hold PS", glyphs = down).sideGlyphs)
        // An unknown token is plain text, not a glyph
        assertEquals(down, HintContent("{NOPE}", glyphs = down).sideGlyphs)
    }

    @Test
    fun `every translation of a hint names the same keys as the English text`() {
        // The text is the one place a hint names its keys: a translation that loses a token loses the key
        val res = listOf(File("src/main/res"), File("app/src/main/res"), File("../app/src/main/res")).first { it.isDirectory }
        fun hints(dir: File): Map<String, List<String>> = dir.resolve("strings_hints.xml").readText().let { xml ->
            Regex("""<string name="([a-z0-9_]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).findAll(xml)
                .associate { m -> m.groupValues[1] to Regex("""\{([A-Z_]+)\}""").findAll(m.groupValues[2]).map { it.groupValues[1] }.sorted().toList() }
        }
        val english = hints(res.resolve("values"))
        val languages = res.listFiles { f -> f.name.startsWith("values-") && f.resolve("strings_hints.xml").isFile }.orEmpty()
        assertTrue(languages.size >= 9)
        for (dir in languages) for ((name, tokens) in hints(dir)) assertEquals("${dir.name}/$name", english[name], tokens)
    }

    @Test
    fun `other keys pass on to the screen or the game`() {
        for (code in listOf(ShellKeys.KEYCODE_BUTTON_A, ShellKeys.KEYCODE_DPAD_DOWN, ShellKeys.KEYCODE_BUTTON_MODE, ShellKeys.KEYCODE_BUTTON_Y)) {
            assertEquals(HintKeyStep.PASS, FirstUseHints.key(code, 0, backIsAction = false))
        }
    }
}
