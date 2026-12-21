package com.limelight.shell.screens

import android.view.KeyEvent
import com.limelight.shell.settings.StreamMenuKeyboard
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The tutorial's stream lesson opens the stream with the stream menu buttons (Select + Start by default), pressed in either order. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TutorialChordTest {
    private val select = KeyEvent.KEYCODE_BUTTON_SELECT
    private val start = KeyEvent.KEYCODE_BUTTON_START
    private val device = TutorialDevice(pad = PadKind.HANDHELD)
    private val control = TutorialPlan.streamControl(TutorialInput.CONTROLLER, device)!!
    // One chord for the whole tutorial, as the screen keeps it: made before the stream lesson is reached
    private val chord = TutorialChord(control.chord)
    private var opened = 0
    private var wrong = 0

    private fun key(lesson: LessonId, state: LessonState, code: Int, action: Int) {
        val c = KeyContext(Page.Learn(lesson, 3, 5), lesson, null, state, control, chord, StreamMenuKeyboard.Combo(), WayOut.HOLD_Y,
            false, TutorialInput.CONTROLLER, device)
        handleKey(KeyEvent(0, 0, action, code, 0), c, {}, { _, _ -> }, {}, {}, { opened++ }, { wrong++ }, {}, {})
    }

    private fun press(lesson: LessonId, vararg order: Pair<Int, Int>) {
        val state = LessonState(false)
        for ((code, action) in order) key(lesson, state, code, action)
    }

    @Test fun selectThenStartOpensTheStream() {
        assertEquals(setOf(select, start), control.chord)
        press(LessonId.STREAM, select to DOWN, start to DOWN, start to UP, select to UP)
        assertEquals(1, opened)
        assertEquals(0, wrong)
    }

    @Test fun startThenSelectOpensTheStream() {
        press(LessonId.STREAM, start to DOWN, select to DOWN, select to UP, start to UP)
        assertEquals(1, opened)
    }

    @Test fun oneButtonAloneOpensNothing() {
        press(LessonId.STREAM, select to DOWN, select to UP, start to DOWN, start to UP)
        assertEquals(0, opened)
    }

    @Test fun theChordOpensNothingBeforeTheStreamLesson() {
        press(LessonId.MOVE, select to DOWN, start to DOWN, start to UP, select to UP)
        assertEquals(0, opened)
        press(LessonId.STREAM, select to DOWN, start to DOWN, start to UP, select to UP)
        assertEquals(1, opened)
    }

    private companion object {
        const val DOWN = KeyEvent.ACTION_DOWN
        const val UP = KeyEvent.ACTION_UP
    }
}
