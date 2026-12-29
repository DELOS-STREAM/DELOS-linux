package com.limelight.xbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Why a picture stands still: the player reads the right cause, and a game that shows one picture for long is left alone. */
class XboxStandstillTest {
    private val still = XboxStandstill()
    private var given = 0
    private var decoded = 0

    private fun seconds(n: Int, frames: Int = 60, toDecoder: Int = frames, out: Int = 0, busy: Boolean = false): XboxFailure? {
        var end: XboxFailure? = null
        repeat(n) { given += toDecoder; decoded += out; end = still.second(frames, given, busy, decoded) }
        return end
    }

    @Test fun aDecoderThatGivesNothingBackIsToBlame() {
        assertNull(seconds(100, out = 60))
        assertNull(seconds(9))
        assertEquals(XboxFailure.DECODER, seconds(1))
    }

    @Test fun aDecoderThatHangsOnOnePictureToo() {
        assertNull(seconds(1, out = 60))
        assertEquals("nothing new reaches it", XboxFailure.DECODER, seconds(10, toDecoder = 0, busy = true))
    }

    @Test fun picturesHeldBackForAKeyframeAreTheConnections() {
        assertNull(seconds(1, out = 60))
        assertNull(seconds(14, toDecoder = 0))
        assertEquals(XboxFailure.CONNECTION_LOST, seconds(1, toDecoder = 0))
    }

    @Test fun aStillPictureIsNoFailureAndOneThatMovesEndsTheCount() {
        assertNull(seconds(600, frames = 0))
        assertNull(seconds(9))
        assertNull(seconds(1, out = 1))
        assertNull(seconds(9))
    }
}
