package com.limelight.shell.settings

import com.limelight.binding.video.GpuFit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the device benchmark measures, in which order, and how its result reads per stream size. */
class DeviceBenchmarkTest {
    private val ipad = GpuDisplay(2752, 2064, 120f, hdr = true)
    private val odin = GpuDisplay(1920, 1080, 60f)

    private fun stream(w: Int, h: Int, fps: Float = 60f, hdr: Boolean = false, supersampling: Int = 1) =
        GpuStream(w, h, fps, hdr, pearl = true, pearlMode = true, supersamplingLevel = supersampling, frameGenMultiplier = 2)

    @Test fun `the player's own stream runs first, then the screen-shaped classes up to the display, then the same in HDR`() {
        val plan = DeviceBenchmark.plan(ipad, stream(1920, 1200), emptyList(), "16:10")
        assertEquals("1920x1200", "${plan.sizes.first().streamWidth}x${plan.sizes.first().streamHeight}")
        assertEquals(listOf("1280x800", "1920x1200", "2560x1600"), plan.table.map { "${it.streamWidth}x${it.streamHeight}" })
        assertTrue(plan.table.none { it.tenBit })
        assertEquals(plan.table.map { "${it.streamWidth}x${it.streamHeight}" }, plan.hdrTable.map { "${it.streamWidth}x${it.streamHeight}" })
        assertTrue(plan.hdrTable.all { it.tenBit })
        // HDR comes after every SDR size, so a first start has both before the result shows
        assertEquals(plan.hdrTable.map { it.key() }, plan.sizes.takeLast(plan.hdrTable.size).map { it.key() })
        // The own size is not measured twice
        assertEquals(plan.sizes.size, plan.sizes.distinctBy { it.key() }.size)
        assertEquals(plan.own!!.key(), plan.sizes.first().key())
    }

    @Test fun `a small screen still measures Full HD, an SDR screen no HDR, the consoles' sizes too`() {
        val plan = DeviceBenchmark.plan(GpuDisplay(1280, 720, 60f), null, listOf(stream(2560, 1440)), "16:9")
        assertEquals(listOf("1280x720", "1920x1080"), plan.table.map { "${it.streamWidth}x${it.streamHeight}" })
        assertTrue(plan.hdrTable.isEmpty())
        assertNull(plan.own)
        assertEquals("2560x1440", plan.sizes.first().let { "${it.streamWidth}x${it.streamHeight}" })
    }

    @Test fun `rows read each size as Pearl, Tide alone and both together, marking the player's own`() {
        val plan = DeviceBenchmark.plan(ipad, stream(1920, 1200), emptyList(), "16:10")
        val costs = plan.table.associate { it.key() to GpuFit.Cost(5f, 4f, 1f, 0.5f) }
        val rows = DeviceBenchmark.rows(plan, costs, GpuFit.Slowdown.NONE, 60f, 120f, 2) { 0f }
        assertEquals(3, rows.size)
        assertEquals(listOf(false, true, false), rows.map { it.own })
        val row = rows[1]
        // Pearl 0.5 + 5 = 5.5 ms; Tide alone 0.5 × 2 + 4 = 5 ms; both 5 + 5 = 10 ms of a 16.7 ms frame
        assertEquals(5.5f, row.pearl.ms!!, 0.01f)
        assertEquals(5f, row.tide.ms!!, 0.01f)
        assertEquals(10f, row.both.ms!!, 0.01f)
        assertEquals(GpuFit.Fit.FITS, row.both.fit)
        assertEquals(GpuFit.Fit.EDGE, DeviceBenchmark.row(plan.table[1], GpuFit.Cost(9f, 6f, 1f, 0.5f), GpuFit.Slowdown.NONE, 60f, 120f, 2, 0f, false).both.fit)
    }

    @Test fun `a chip that slows down under sustained load turns fitting cells yellow, never red, and shows full-speed ms`() {
        val plan = DeviceBenchmark.plan(ipad, stream(1920, 1200), emptyList(), "16:10")
        // The iPad Pro M5 at 1920x1200 HDR: Pearl 5.2 ms at full speed, ×2.27 once slowed
        val ipadM5 = GpuFit.Slowdown(2.27f, 1.5f, 1.65f, 1.55f)
        val row = DeviceBenchmark.row(plan.table[1], GpuFit.Cost(5.2f, 9.6f, 1f, 0.62f), ipadM5, 60f, 120f, 2, 0f, false)
        // Pearl: 5.8 ms at full speed, 12.8 ms slowed of 16.7 (0.77): still green, shown at full speed
        assertEquals(GpuFit.Fit.FITS, row.pearl.fit)
        assertEquals(5.82f, row.pearl.ms!!, 0.01f)
        // Both: 16.0 ms at full speed fits a frame, slowed it does not: yellow
        assertEquals(GpuFit.Fit.EDGE, row.both.fit)
        // At 120 fps even full speed does not fit: red
        assertEquals(GpuFit.Fit.TOO_SLOW, DeviceBenchmark.row(plan.table[1], GpuFit.Cost(5.2f, 9.6f, 1f, 0.62f), ipadM5, 120f, 240f, 2, 0f, false).both.fit)
    }

    @Test fun `each row carries its size's HDR result with HDR's own costs and shown frame`() {
        val plan = DeviceBenchmark.plan(ipad, stream(1920, 1200, hdr = true), emptyList(), "16:10")
        val costs = plan.table.associate { it.key() to GpuFit.Cost(5f, 4f, 1f, 0.5f) } +
            plan.hdrTable.drop(1).associate { it.key() to GpuFit.Cost(7f, 6f, 1f, 0.5f) }
        val rows = DeviceBenchmark.rows(plan, costs, GpuFit.Slowdown.NONE, 60f, 120f, 2) { hdr -> if (hdr) 1f else 0f }
        // The smallest size's HDR was not measured: no HDR result for it
        assertNull(rows[0].hdr)
        val hdr = rows[1].hdr!!
        assertTrue(hdr.size.tenBit)
        assertTrue(hdr.own)
        // HDR reads its own costs and shown frame: 8 ms against SDR's 5.5 ms
        assertEquals(8f, hdr.pearl.ms!!, 0.01f)
        assertEquals(5.5f, rows[1].pearl.ms!!, 0.01f)
    }

    @Test fun `a screen no faster than the game has no room for Tide, sizes without a result are left out`() {
        val plan = DeviceBenchmark.plan(odin, stream(1920, 1080), emptyList(), "16:9")
        val rows = DeviceBenchmark.rows(plan, mapOf(plan.table.first().key() to GpuFit.Cost(3f, 4f, 1f, 0.5f)), GpuFit.Slowdown.NONE, 60f, 60f, 2) { 0f }
        assertEquals(1, rows.size)
        assertNull(rows.single().tide.ms)
        assertNull(rows.single().both.ms)
        assertEquals(GpuFit.Fit.FITS, rows.single().pearl.fit)
    }

    @Test fun `a result that does not fit names the highest offered frame rate where it would`() {
        // 144 fps on a 144 Hz screen: Tide has no room until a game frame spans two refreshes (72 fps); Pearl's 9.5 ms fits from 90 fps
        val rates = DeviceBenchmark.frameRates(144, 144f)
        assertEquals(listOf(30, 60, 72, 90, 120, 144), rates)
        val plan = DeviceBenchmark.plan(odin, stream(1920, 1080), emptyList(), "16:9")
        val row = DeviceBenchmark.row(plan.table.first(), GpuFit.Cost(9f, 1f, 1f, 0.5f), GpuFit.Slowdown.NONE, 144f, 144f, 2, 0f, false, rates)
        assertEquals(GpuFit.Fit.TOO_SLOW, row.pearl.fit)
        assertEquals(90, row.pearl.maxFps)
        assertNull(row.tide.ms)
        assertEquals(72, row.tide.maxFps)
        // A result that fits names none; the profile's own uncommon rate is offered too, nothing above the screen
        assertNull(DeviceBenchmark.row(plan.table.first(), GpuFit.Cost(1f, 1f, 1f, 0.5f), GpuFit.Slowdown.NONE, 60f, 144f, 2, 0f, false, rates).pearl.maxFps)
        assertEquals(listOf(30, 60, 100), DeviceBenchmark.frameRates(100, 60f))
    }

    @Test fun `progress follows the steps' run times, each step ending where the next begins`() {
        // 4 sizes: warm-up 1 s, 3.5 s a size, the hold to 25 s of load (10 s) and the sustained check's passes 3.5 s = 28.5 s
        assertEquals(0f..(1f / 28.5f), DeviceBenchmark.span(GpuFit.Step.WARMUP, 0, 4))
        assertEquals((1f / 28.5f)..(2f / 28.5f), DeviceBenchmark.span(GpuFit.Step.PEARL, 0, 4))
        assertEquals(DeviceBenchmark.span(GpuFit.Step.TIDE, 1, 4).endInclusive, DeviceBenchmark.span(GpuFit.Step.PRESENT, 1, 4).start, 0.0001f)
        assertEquals(DeviceBenchmark.span(GpuFit.Step.PRESENT, 3, 4).endInclusive, DeviceBenchmark.span(GpuFit.Step.HEAT, 3, 4).start, 0.0001f)
        assertEquals(1f, DeviceBenchmark.span(GpuFit.Step.HEAT, 3, 4).endInclusive, 0.0001f)
        // One size has no heat check: its presentation ends the run
        assertEquals(1f, DeviceBenchmark.span(GpuFit.Step.PRESENT, 0, 1).endInclusive, 0.0001f)
        assertFalse(DeviceBenchmark.span(GpuFit.Step.HEAT, 0, 0).endInclusive > 0f)
    }
}
