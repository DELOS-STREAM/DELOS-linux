package com.limelight.shell.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrailerQualityTest {
    private data class Variant(val name: String, val width: Int, val height: Int, val bitrate: Long)

    private fun ladder(vararg variants: Variant) =
        TrailerQuality.ladder(variants.asList(), { it.width.toLong() * it.height }, { it.bitrate }).map { it.name }

    private fun TrailerQuality.playing(aheadMs: Long = 20_000L, loadedToEnd: Boolean = false) = update(true, false, aheadMs, loadedToEnd)

    private fun TrailerQuality.buffering() = update(false, true, 0L, false)

    private fun steamTrailer() = TrailerQuality().apply { rungs = 4 }

    @Test fun `the best variant leads whatever order the playlist lists them in`() {
        // Steam's ladder (2026-12-04 master playlists), listed out of order
        val order = ladder(
            Variant("480p", 854, 480, 1_400_000),
            Variant("1080p", 1920, 1080, 5_800_000),
            Variant("360p", 640, 360, 1_000_000),
            Variant("720p", 1280, 720, 2_600_000),
        )
        assertEquals(listOf("1080p", "720p", "480p", "360p"), order)
    }

    @Test fun `of two variants of one size the one with more bits per second is better`() {
        assertEquals(listOf("rich", "lean"), ladder(Variant("lean", 1920, 1080, 3_000_000), Variant("rich", 1920, 1080, 6_000_000)))
    }

    @Test fun `the trailer starts at the best variant and the first buffering is no stall`() {
        val quality = steamTrailer()
        assertEquals(0, quality.rung)
        assertFalse(quality.buffering())
        assertFalse(quality.playing(aheadMs = 2_500L))
        assertEquals(0, quality.rung)
    }

    @Test fun `running dry while playing steps down exactly one variant`() {
        val quality = steamTrailer()
        quality.playing()
        assertTrue(quality.buffering())
        assertEquals(1, quality.rung)
        // Still waiting, and the switch's own buffering: no further step until it played again
        assertFalse(quality.buffering())
        assertFalse(quality.buffering())
        assertEquals(1, quality.rung)
    }

    @Test fun `each further stall steps down one more and the lowest variant stays`() {
        val quality = steamTrailer()
        repeat(5) {
            quality.playing()
            quality.buffering()
        }
        assertEquals(3, quality.rung)
        quality.playing()
        assertFalse(quality.buffering())
        assertEquals(3, quality.rung)
    }

    @Test fun `the buffering of a seek is no stall`() {
        val quality = steamTrailer()
        quality.playing()
        quality.restart()
        assertFalse(quality.buffering())
        assertEquals(0, quality.rung)
    }

    @Test fun `the part ahead draining below the resume threshold steps down once it was full`() {
        val quality = steamTrailer()
        assertFalse(quality.playing(aheadMs = 3_000L))
        assertFalse(quality.playing(aheadMs = TrailerQuality.RESUME_AHEAD_MS))
        assertTrue(quality.playing(aheadMs = 4_000L))
        assertEquals(1, quality.rung)
        // The new variant starts with little ahead: no step until it filled up and drained again
        assertFalse(quality.playing(aheadMs = 1_000L))
        assertEquals(1, quality.rung)
    }

    @Test fun `the end of the trailer draining the part ahead is no stall`() {
        val quality = steamTrailer()
        quality.playing()
        assertFalse(quality.playing(aheadMs = 1_000L, loadedToEnd = true))
        assertEquals(0, quality.rung)
    }

    @Test fun `a trailer with one variant never steps`() {
        val quality = TrailerQuality()
        quality.playing()
        assertFalse(quality.buffering())
        assertEquals(0, quality.rung)
    }
}
