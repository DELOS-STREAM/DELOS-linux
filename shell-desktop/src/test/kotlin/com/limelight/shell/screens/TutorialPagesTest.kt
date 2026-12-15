package com.limelight.shell.screens

import com.limelight.shell.ps.PLAYSTATION_SUPPORTED
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TutorialPagesTest {
    private fun lessons(touch: Boolean, playStation: Boolean) =
        pages(touch, replay = false, tv = false, menuButtons = emptySet(), playStation = playStation, playStationPad = false).filterIsInstance<Page.Learn>().map { it.lesson }

    @Test
    fun `DELOS for Linux teaches no PlayStation it cannot stream`() {
        assertFalse(PLAYSTATION_SUPPORTED)
        for (touch in listOf(false, true)) {
            val shown = pages(touch, replay = false, tv = false, menuButtons = emptySet(), playStation = PLAYSTATION_SUPPORTED, playStationPad = false)
            assertFalse(shown.any { it is Page.Opening && it.chapter == Chapter.PLAYSTATION })
            assertFalse(shown.any { it is Page.Learn && it.lesson in setOf(Lesson.SWITCH, Lesson.PS_BUTTONS, Lesson.PS_TOUCH) })
        }
    }

    @Test
    fun `with PlayStation the switch and the PlayStation chapter stay`() {
        assertTrue(Lesson.SWITCH in lessons(touch = false, playStation = true))
        assertTrue(Lesson.PS_BUTTONS in lessons(touch = false, playStation = true))
        assertTrue(Lesson.PS_TOUCH in lessons(touch = true, playStation = true))
    }
}
