package com.limelight.shell.ui

import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** DELOS for Linux's animation player ([playPass], [readFrame]): animated artwork plays at the file's own speed. */
class AnimatedArtPlayerTest {
    @Test
    fun `a pass lasts the file's durations even when decoding takes time`() = runBlocking {
        var clock = 0L
        val shown = ArrayList<Pair<Int, Long>>()
        playPass(List(10) { 40L }, now = { clock }, sleep = { clock += it }) { i ->
            shown += i to clock
            clock += 30 // decoding the frame
        }
        assertEquals(400L, clock)
        assertEquals(List(10) { it * 40L }, shown.map { it.second })
    }

    @Test
    fun `a frame that decodes longer than it lasts is followed at once`() = runBlocking {
        var clock = 0L
        val sleeps = ArrayList<Long>()
        playPass(listOf(40L, 40L, 40L), now = { clock }, sleep = { sleeps += it; clock += it }) { i -> clock += if (i == 0) 100 else 5 }
        // Frame 0 ran 60 ms late: frames 1 and 2 follow at once and the pass still ends on time
        assertEquals(listOf(10L), sleeps)
        assertEquals(120L, clock)
    }

    @Test
    fun `frames decoded one after another match frames decoded on their own`() {
        val bytes = javaClass.getResourceAsStream("/animation/partial-frames.webp")!!.readBytes()
        val codec = Codec.makeFromData(Data.makeFromBytes(bytes))
        assertTrue(codec.framesInfo.drop(1).any { it.requiredFrame >= 0 }, "the fixture must have frames built on the one before")
        val sequential = Bitmap().apply { allocPixels(codec.imageInfo) }
        val alone = Bitmap().apply { allocPixels(codec.imageInfo) }
        for (i in 0 until codec.frameCount) {
            codec.readFrame(sequential, i, sequential = i > 0)
            codec.readFrame(alone, i, sequential = false)
            assertContentEquals(alone.readPixels()!!, sequential.readPixels()!!, "frame $i")
        }
    }
}
