package com.limelight.shell.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Test

/** The shared row ring fades with the entrance of the row it is on, and only that row's. */
class RowGlideEntranceTest {
    private val glide = RowGlide(CoroutineScope(Dispatchers.Unconfined))

    @Test
    fun withoutAnEnteringRowTheRingIsFullyThere() {
        assertEquals(1f, glide.entranceAlpha, 0f)
    }

    @Test
    fun anotherRowsEntranceDoesNotFadeTheRing() {
        // The ring is not on this row yet (no focus): its entrance is not the ring's
        glide.entering("other row", EntranceVisibility { 0.25f })
        assertEquals(1f, glide.entranceAlpha, 0f)
    }

    @Test
    fun theEntranceOfTheHostItselfDoesNotCountTwice() {
        val host = EntranceVisibility { 0.5f }
        glide.entranceBoundary = host
        assertEquals(1f, host.alphaSince(host), 0f)
        glide.refresh()
        assertEquals(1f, glide.entranceAlpha, 0f)
    }
}
