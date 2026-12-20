package com.limelight.shell.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** The shell lets a sounding cue finish before it releases its tracks for a stream (#299). */
class CueRemainingTest {
    @Test fun `a cue halfway through still sounds for its second half`() {
        assertEquals(500L, cueRemainingMs(playing = true, frames = 48_000, head = 24_000, sampleRate = 48_000))
    }

    @Test fun `a cue that has reached its end or is stopped sounds no more`() {
        assertEquals(0L, cueRemainingMs(playing = true, frames = 48_000, head = 48_000, sampleRate = 48_000))
        assertEquals(0L, cueRemainingMs(playing = false, frames = 48_000, head = 0, sampleRate = 48_000))
    }
}
