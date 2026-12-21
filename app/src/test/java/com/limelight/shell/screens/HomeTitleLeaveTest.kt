package com.limelight.shell.screens

import com.limelight.shell.ui.Motion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Home's title on a game change and on a change of face (M1): what leaves keeps leaving, nothing vanishes in one frame. */
class HomeTitleLeaveTest {
    private data class Game(val id: String, val running: Boolean = false)

    @Test
    fun `quick moves let every old title fade to its end, each the way its own move went`() {
        val items = LeavingItems(Game("a")) { it.id }
        val a = items.current
        val b = items.show(Game("b"), leftWith = 1)
        // A second move before the first old title has faded: both old titles are still leaving, in their own places
        val c = items.show(Game("c"), leftWith = -1)
        assertEquals(listOf("a", "b"), items.leaving.map { it.value.id })
        assertEquals(listOf(a.serial, b.serial), items.leaving.map { it.serial })
        assertEquals(listOf(1, -1), items.leaving.map { it.leftWith })
        assertEquals("c", c.value.id)
        // The first one is gone when its fade ends; the second keeps fading
        items.gone(items.leaving.first())
        assertEquals(listOf("b"), items.leaving.map { it.value.id })
    }

    @Test
    fun `the same game only takes its new state and a game that comes back while leaving enters afresh`() {
        val items = LeavingItems(Game("a")) { it.id }
        val first = items.current
        // The same game changes (it started running): nothing leaves and it keeps its place
        val running = items.show(Game("a", running = true), leftWith = 1)
        assertTrue(items.leaving.isEmpty())
        assertEquals(first.serial, running.serial)
        assertTrue(running.value.running)
        // Away and straight back: the old "a" goes on fading while the new "a" has a new place of its own
        items.show(Game("b"), leftWith = 1)
        val back = items.show(Game("a"), leftWith = -1)
        assertEquals(listOf("a", "b"), items.leaving.map { it.value.id })
        assertNotEquals(first.serial, back.serial)
        assertTrue(items.leaving.none { it.serial == back.serial })
    }

    @Test
    fun `a title's face changes when the logo replaces the name or the name comes back, not when the logo is renewed`() {
        assertEquals(TitleFace.LOGO, TitleFace.of(logo = true, resolved = false))
        assertEquals(TitleFace.LOGO, TitleFace.of(logo = true, resolved = true))
        assertEquals(TitleFace.NAME, TitleFace.of(logo = false, resolved = true))
        assertEquals(TitleFace.PENDING, TitleFace.of(logo = false, resolved = false))
        // The faces are what the crossfade is keyed by: a renewed logo is the same face, swapped in place
        val items = LeavingItems(TitleFaceShown(TitleFace.NAME, null)) { it.face }
        items.show(TitleFaceShown(TitleFace.LOGO, null), leftWith = 0)
        assertEquals(listOf(TitleFace.NAME), items.leaving.map { it.value.face })
        items.gone(items.leaving.first())
        items.show(TitleFaceShown(TitleFace.LOGO, null), leftWith = 0)
        assertTrue(items.leaving.isEmpty())
    }

    @Test
    fun `an old face fades out over the info row's fade, as on the iPad`() {
        assertEquals(1f, Motion.faceLeave(0f), 1e-4f)
        assertTrue(Motion.faceLeave(Motion.FADE / 2f) in 0.01f..0.99f)
        assertEquals(0f, Motion.faceLeave(Motion.FADE.toFloat()), 1e-4f)
        assertEquals(0f, Motion.faceLeave(Motion.FADE * 2f), 1e-4f)
    }
}
