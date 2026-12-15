package com.limelight.shell.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OverviewDockTest {
    @Test fun `a video starts on Play, Up reaches the timeline and then close`() {
        assertEquals(DockSlot.PLAY, dockDefault(video = true))
        assertEquals(DockSlot.SEEK, dockStep(DockSlot.PLAY, 0, -1, video = true))
        assertEquals(DockSlot.PLAY, dockStep(DockSlot.SEEK, 0, 1, video = true))
        assertEquals(DockSlot.CLOSE, dockStep(DockSlot.SEEK, 0, -1, video = true))
        assertEquals(DockSlot.SEEK, dockStep(DockSlot.CLOSE, 0, 1, video = true))
        assertEquals(DockSlot.SEEK, dockStep(DockSlot.MUTE, 0, -1, video = true))
    }

    @Test fun `Left and Right act on the timeline and the volume, and walk the transport to the sound`() {
        assertNull(dockStep(DockSlot.SEEK, -1, 0, video = true))
        assertNull(dockStep(DockSlot.VOLUME, 1, 0, video = true))
        assertEquals(DockSlot.BACK, dockStep(DockSlot.PLAY, -1, 0, video = true))
        assertEquals(DockSlot.MUTE, dockStep(DockSlot.NEXT, 1, 0, video = true))
        assertEquals(DockSlot.PREVIOUS, dockStep(DockSlot.PREVIOUS, -1, 0, video = true))
    }

    @Test fun `with the volume folded into Mute, Left and Right change it on Mute and the row has no slider`() {
        assertNull(dockStep(DockSlot.MUTE, 1, 0, video = true, muteOnly = true))
        assertNull(dockStep(DockSlot.MUTE, -1, 0, video = true, muteOnly = true))
        assertEquals(DockSlot.MUTE, dockStep(DockSlot.NEXT, 1, 0, video = true, muteOnly = true))
        assertFalse(DockSlot.VOLUME in dockRow(video = true, muteOnly = true))
        assertEquals(DockSlot.SEEK, dockStep(DockSlot.MUTE, 0, -1, video = true, muteOnly = true))
    }

    @Test fun `a screenshot never browses with Left and Right`() {
        assertEquals(DockSlot.NEXT, dockDefault(video = false))
        assertEquals(DockSlot.PREVIOUS, dockStep(DockSlot.NEXT, -1, 0, video = false))
        assertEquals(DockSlot.NEXT, dockStep(DockSlot.NEXT, 1, 0, video = false))
        assertEquals(DockSlot.CLOSE, dockStep(DockSlot.NEXT, 0, -1, video = false))
        assertEquals(DockSlot.NEXT, dockStep(DockSlot.CLOSE, 0, 1, video = false))
    }

    @Test fun `a video's dock starts on Play when it appears or the viewer pages onto a video`() {
        DockSlot.entries.forEach {
            assertEquals(DockSlot.PLAY, dockFocus(it, video = true, shown = true))
            assertEquals(DockSlot.PLAY, dockFocus(it, video = true, shown = false))
        }
        assertEquals(DockSlot.NEXT, dockFocus(DockSlot.PREVIOUS, video = false, shown = false))
    }

    @Test fun `paging onto a screenshot keeps shared stops and hands video-only ones to the nearest edge`() {
        listOf(DockSlot.CLOSE, DockSlot.PREVIOUS, DockSlot.NEXT).forEach { assertEquals(it, dockFocus(it, video = false, shown = true)) }
        listOf(DockSlot.SEEK, DockSlot.BACK).forEach {
            assertEquals(DockSlot.PREVIOUS, dockFocus(it, video = false, shown = true))
        }
        listOf(DockSlot.PLAY, DockSlot.FORWARD, DockSlot.MUTE, DockSlot.VOLUME).forEach {
            assertEquals(DockSlot.NEXT, dockFocus(it, video = false, shown = true))
        }
    }

    @Test fun `Left and Right on a hidden video dock seek at once and keep seeking while held`() {
        assertTrue(dockSeeksAtOnce(hidden = true, held = false, video = true))
        // The dock shows after the first press: the held key's repeats seek on, a new press walks the focus from Play
        assertTrue(dockSeeksAtOnce(hidden = false, held = true, video = true))
        assertFalse(dockSeeksAtOnce(hidden = false, held = false, video = true))
        // A screenshot never seeks
        assertFalse(dockSeeksAtOnce(hidden = true, held = false, video = false))
    }

    @Test fun `repeated seeks one way add up, a pause or the other way starts again`() {
        assertEquals(2 * SEEK_STEP, seekFlashTotal(SEEK_STEP, 1, 1_000, 1, 1_500))
        assertEquals(SEEK_STEP, seekFlashTotal(2 * SEEK_STEP, 1, 1_000, -1, 1_200))
        assertEquals(SEEK_STEP, seekFlashTotal(3 * SEEK_STEP, 1, 1_000, 1, 1_000 + SEEK_FLASH_CHAIN_MS + 1))
    }

    @Test fun `a long gallery shows a window of page dots around the current item`() {
        assertEquals(0 until 5, pageWindow(5, 4))
        assertEquals(0 until PAGE_DOTS, pageWindow(29, 2))
        assertEquals(1 until 1 + PAGE_DOTS, pageWindow(29, 5))
        assertEquals(29 - PAGE_DOTS until 29, pageWindow(29, 28))
        (0 until 29).forEach { assertTrue(it in pageWindow(29, it)) }
    }

    @Test fun `input brings the hidden overlay back and marks the reveal`() {
        val input = OverviewViewerInput(now = 0)
        input.hideIfIdle(3_000)
        assertFalse(input.controlsVisible)
        input.onInput(5_000)
        assertTrue(input.controlsVisible)
        assertEquals(5_000L, input.revealedAt)
        input.onInput(5_400)
        assertEquals(5_000L, input.revealedAt)
        input.hide(held = false)
        assertFalse(input.controlsVisible)
    }

    @Test fun `paused playback and dragged sliders hold the dock through taps and idle`() {
        val input = OverviewViewerInput(now = 0)
        input.hide(held = true)
        assertTrue(input.controlsVisible)
        input.hideIfIdle(4_000, held = true)
        assertTrue(input.controlsVisible)
        input.hideIfIdle(4_000, held = false)
        assertFalse(input.controlsVisible)
    }
}
