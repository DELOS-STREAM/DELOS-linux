package com.limelight.shell.screens

import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.ui.Glyph
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The tutorial remaster's plan (owner, 2026-12-16): which inputs and lessons each device profile gets, what they ask for, where Back goes. */
class TutorialPlanTest {
    private val odin = TutorialDevice(pad = PadKind.HANDHELD)
    private val phoneXbox = TutorialDevice(pad = PadKind.XBOX)
    private val phoneDualSense = TutorialDevice(pad = PadKind.PLAYSTATION)
    private val tv = TutorialDevice(tv = true, touchscreen = false, menuButtons = setOf(ShellKeys.KEYCODE_BUTTON_SELECT, ShellKeys.KEYCODE_BUTTON_START))
    private val tvNoChord = tv.copy(menuButtons = emptySet())
    private val desktop = TutorialDevice(touchscreen = false, keyboard = true, deviceBack = false)
    private val deck = TutorialDevice(touchscreen = true, keyboard = true, pad = PadKind.DECK, deviceBack = false)

    private fun lessons(input: TutorialInput, device: TutorialDevice) = TutorialPlan.pages(input, device, TutorialRun.FIRST).filterIsInstance<Page.Learn>().map { it.lesson }

    @Test
    fun `a TV offers its remote and a controller, never touch`() {
        assertEquals(listOf(TutorialInput.REMOTE, TutorialInput.CONTROLLER), TutorialPlan.inputCards(tv))
    }

    @Test
    fun `other devices offer only the inputs they have`() {
        assertEquals(listOf(TutorialInput.CONTROLLER, TutorialInput.TOUCH), TutorialPlan.inputCards(odin))
        assertEquals(listOf(TutorialInput.CONTROLLER, TutorialInput.KEYBOARD), TutorialPlan.inputCards(desktop))
        assertEquals(listOf(TutorialInput.CONTROLLER, TutorialInput.TOUCH, TutorialInput.KEYBOARD), TutorialPlan.inputCards(deck))
    }

    @Test
    fun `a device with one input has no input page`() {
        val pages = TutorialPlan.pages(TutorialInput.CONTROLLER, TutorialDevice(touchscreen = false), TutorialRun.FIRST)
        assertFalse(pages.any { it is Page.Input })
        assertTrue(pages.first() is Page.Learn)
    }

    @Test
    fun `every input of every profile gets the five lessons it can complete`() {
        val all = LessonId.entries
        for (device in listOf(odin, phoneXbox, phoneDualSense, desktop, deck)) for (input in TutorialPlan.inputCards(device)) {
            assertEquals("$device $input", all, lessons(input, device))
        }
        assertEquals(all, lessons(TutorialInput.REMOTE, tv))
        assertEquals(all, lessons(TutorialInput.CONTROLLER, tv))
    }

    @Test
    fun `a pad on a TV without stream menu buttons gets no stream lesson`() {
        assertEquals(LessonId.entries - LessonId.STREAM, lessons(TutorialInput.CONTROLLER, tvNoChord))
        // The remote's Back still opens the menu
        assertEquals(LessonId.entries, lessons(TutorialInput.REMOTE, tvNoChord))
    }

    @Test
    fun `a replay and a returning player start on the intro, the first run on the inputs`() {
        assertTrue(TutorialPlan.pages(TutorialInput.CONTROLLER, odin, TutorialRun.REPLAY).first() is Page.Intro)
        assertTrue(TutorialPlan.pages(TutorialInput.CONTROLLER, odin, TutorialRun.FIRST).first() is Page.Input)
        assertTrue(TutorialPlan.pages(TutorialInput.CONTROLLER, odin, TutorialRun.RETURNING).first() is Page.Intro)
        assertTrue(TutorialPlan.pages(TutorialInput.CONTROLLER, odin, TutorialRun.FIRST).last() is Page.End)
    }

    @Test
    fun `Back steps one page back and stops at the first`() {
        val pages = TutorialPlan.pages(TutorialInput.CONTROLLER, odin, TutorialRun.FIRST)
        for (i in 1 until pages.size) assertEquals(i - 1, TutorialPlan.backTarget(i))
        assertNull(TutorialPlan.backTarget(0))
        // No chapter cards: Back from a lesson lands on the page before it, which never moves on by itself
        val stream = pages.indexOfFirst { it is Page.Learn && it.lesson == LessonId.STREAM }
        assertTrue(pages[TutorialPlan.backTarget(stream)!!] is Page.Learn)
    }

    @Test
    fun `the stream lesson asks for the control the device has`() {
        // A pad: the stream menu buttons together (Guide is the PC's, DELOS-android#320), and a handheld's Back
        val selectStart = setOf(ShellKeys.KEYCODE_BUTTON_SELECT, ShellKeys.KEYCODE_BUTTON_START)
        val handheld = TutorialPlan.streamControl(TutorialInput.CONTROLLER, odin)!!
        assertEquals(selectStart, handheld.chord)
        assertTrue(handheld.glyphs.none { GUIDE in it })
        assertTrue(handheld.backIsAction)
        // The Windows Back preference keeps Back for the Game Bar: the buttons alone
        val windows = TutorialPlan.streamControl(TutorialInput.CONTROLLER, odin.copy(windowsBack = true))!!
        assertEquals(selectStart, windows.chord)
        assertFalse(windows.backIsAction)
        // Buttons the player turned off: no lesson that asks for them
        assertNull(TutorialPlan.streamControl(TutorialInput.CONTROLLER, odin.copy(menuButtons = emptySet())))
        // A Steam Deck: R4, its own button let go, as in a stream (L4 is Guide, the Steam button Steam's); no glyph draws it, no chord,
        // no system Back
        val deckControl = TutorialPlan.streamControl(TutorialInput.CONTROLLER, deck)!!
        assertEquals(ShellKeys.KEYCODE_DECK_R4, deckControl.key)
        assertTrue(deckControl.glyphs.isEmpty())
        assertTrue(deckControl.chord.isEmpty())
        assertFalse(deckControl.backIsAction)
        // No other control has a button of its own
        assertNull(handheld.key)
        // A TV: the stored chord, no Guide
        assertEquals(tv.menuButtons, TutorialPlan.streamControl(TutorialInput.CONTROLLER, tv)!!.chord)
        // A remote: its Back
        val remote = TutorialPlan.streamControl(TutorialInput.REMOTE, tv)!!
        assertEquals(listOf(listOf(Glyph.B)), remote.glyphs)
        assertTrue(remote.backIsAction)
        // A keyboard: Ctrl+Shift+M (three caps in one chord)
        assertEquals(3, TutorialPlan.streamControl(TutorialInput.KEYBOARD, desktop)!!.glyphs.single().size)
        // A pad on a phone: the buttons, or the phone's Back gesture (one sentence more); on a computer the buttons alone
        assertTrue(TutorialPlan.streamControl(TutorialInput.CONTROLLER, phoneXbox)!!.backIsAction)
        assertFalse(TutorialPlan.streamControl(TutorialInput.CONTROLLER, desktop)!!.backIsAction)
        assertEquals(selectStart, TutorialPlan.streamControl(TutorialInput.CONTROLLER, desktop)!!.chord)
    }

    @Test
    fun `touch lessons use gestures, never pad buttons`() {
        for (id in LessonId.entries) for (step in TutorialPlan.lesson(id, TutorialInput.TOUCH, odin).steps) {
            assertTrue("$id ${step.glyphs}", step.glyphs.flatten().none { it is Glyph.Pad })
        }
    }

    @Test
    fun `a remote never asks for a key it lacks`() {
        // OK (A), Back (B), the arrows and a held OK: nothing else
        val allowed = setOf(Glyph.A, Glyph.B, Glyph.DPAD_HORIZONTAL, Glyph.DPAD_DOWN)
        for (id in LessonId.entries) for (step in TutorialPlan.lesson(id, TutorialInput.REMOTE, tv).steps) {
            assertTrue("$id ${step.glyphs}", step.glyphs.flatten().all { it in allowed })
        }
    }

    @Test
    fun `Back is the lesson only where it teaches it`() {
        assertTrue(TutorialPlan.backIsLesson(LessonId.BACK, TutorialInput.CONTROLLER, odin))
        assertTrue(TutorialPlan.backIsLesson(LessonId.STREAM, TutorialInput.CONTROLLER, odin))
        assertFalse(TutorialPlan.backIsLesson(LessonId.STREAM, TutorialInput.CONTROLLER, odin.copy(windowsBack = true)))
        assertFalse(TutorialPlan.backIsLesson(LessonId.MOVE, TutorialInput.CONTROLLER, odin))
        assertFalse(TutorialPlan.backIsLesson(LessonId.INFO, TutorialInput.REMOTE, tv))
    }

    @Test
    fun `every input has a way out`() {
        assertEquals(WayOut.SKIP_PILL, TutorialPlan.wayOut(TutorialInput.REMOTE))
        assertEquals(WayOut.TAP_PILLS, TutorialPlan.wayOut(TutorialInput.TOUCH))
        assertEquals(WayOut.HOLD_Y, TutorialPlan.wayOut(TutorialInput.CONTROLLER))
        assertEquals(WayOut.HOLD_Y, TutorialPlan.wayOut(TutorialInput.KEYBOARD))
    }

    @Test
    fun `only the steps A itself does never offer Continue`() {
        val move = TutorialPlan.lesson(LessonId.MOVE, TutorialInput.CONTROLLER, odin).steps
        assertFalse(move[0].selfConfirming)
        assertTrue(move[1].selfConfirming)
        assertTrue(TutorialPlan.lesson(LessonId.LEAVE, TutorialInput.CONTROLLER, odin).steps.single().selfConfirming)
        assertFalse(TutorialPlan.lesson(LessonId.STREAM, TutorialInput.CONTROLLER, odin).steps.single().selfConfirming)
    }

    @Test
    fun `the input in use starts the tutorial where the device offers it`() {
        assertEquals(TutorialInput.TOUCH, TutorialPlan.startInput(odin, TutorialInput.TOUCH))
        assertEquals(TutorialInput.REMOTE, TutorialPlan.startInput(tv, TutorialInput.TOUCH))
        assertEquals(TutorialInput.CONTROLLER, TutorialPlan.startInput(desktop, TutorialInput.REMOTE))
    }

    @Test
    fun `the controller kind follows the pad and the device`() {
        assertEquals(PadKind.PLAYSTATION, com.limelight.shell.padKind(com.limelight.shell.ui.PadFamily.DUALSENSE, deck = false, builtIn = true))
        assertEquals(PadKind.HANDHELD, com.limelight.shell.padKind(com.limelight.shell.ui.PadFamily.XBOX, deck = false, builtIn = true))
        assertEquals(PadKind.DECK, com.limelight.shell.padKind(com.limelight.shell.ui.PadFamily.GENERIC, deck = true, builtIn = true))
        assertEquals(PadKind.OTHER, com.limelight.shell.padKind(com.limelight.shell.ui.PadFamily.NINTENDO, deck = false, builtIn = false))
        assertEquals(PadKind.XBOX, com.limelight.shell.padKind(com.limelight.shell.ui.PadFamily.GENERIC, deck = false, builtIn = false))
    }

    @Test
    fun `every input the device has wears its badge at once`() {
        val handheld = TutorialDevice(touchscreen = true, keyboard = true, keyboardConnected = true)
        val p = { input: TutorialInput, d: TutorialDevice, pad: Boolean, current: TutorialInput -> TutorialPlan.presence(input, d, pad, current) }
        // A pad in hand does not hide the touch screen or the keyboard
        assertEquals(TutorialPlan.Presence.CONNECTED, p(TutorialInput.CONTROLLER, handheld, true, TutorialInput.CONTROLLER))
        assertEquals(TutorialPlan.Presence.AVAILABLE, p(TutorialInput.TOUCH, handheld, true, TutorialInput.CONTROLLER))
        assertEquals(TutorialPlan.Presence.CONNECTED, p(TutorialInput.KEYBOARD, handheld, true, TutorialInput.CONTROLLER))
        // Touching the screen does not take the pad's badge away
        assertEquals(TutorialPlan.Presence.CONNECTED, p(TutorialInput.CONTROLLER, handheld, true, TutorialInput.TOUCH))
        assertEquals(null, p(TutorialInput.CONTROLLER, handheld, false, TutorialInput.TOUCH))
        // A keyboard card offered without a keyboard plugged in (a handheld's made-up mouse) has no badge
        assertEquals(null, p(TutorialInput.KEYBOARD, TutorialDevice(keyboard = true, keyboardConnected = false), false, TutorialInput.TOUCH))
        // A TV's own gamepad-like devices are no controller in hand
        val tv = TutorialDevice(tv = true, touchscreen = false)
        assertEquals(null, p(TutorialInput.CONTROLLER, tv, true, TutorialInput.REMOTE))
        assertEquals(TutorialPlan.Presence.CONNECTED, p(TutorialInput.REMOTE, tv, true, TutorialInput.REMOTE))
    }
}
