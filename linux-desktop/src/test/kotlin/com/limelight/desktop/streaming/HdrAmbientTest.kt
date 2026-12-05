// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.binding.video.AmbientGeometry
import com.limelight.binding.video.AmbientGlow
import com.limelight.binding.video.AmbientRect
import com.limelight.binding.video.AmbientSettings
import com.limelight.desktop.nativeapi.AmbientGlowFrames
import com.limelight.desktop.nativeapi.NativeHdrPresentation as Hdr
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ambient mode in the HDR stream window: what the presenter is told, from the shared maths and the presenter's Glow copies. */
class HdrAmbientTest {
    private var now = 1_000L
    private val sent = mutableListOf<FloatArray>()
    private var serial = 0L
    private var copy: IntArray? = null
    private fun hdrAmbient(handOff: AmbientGlowFrames? = null) = HdrAmbient({ now }, { after, pixels, size ->
        val next = copy?.takeIf { serial > after }
        if (next == null) 0L else {
            next.copyInto(pixels)
            size[0] = COPY_WIDTH
            size[1] = COPY_HEIGHT
            serial
        }
    }, { sent += it.copyOf() }, handOff)
    private val ambient = hdrAmbient()

    /** A 16:9 picture in a 16:10 window: 40-pixel bars above and below it. */
    private val picture = AmbientRect(0f, 40f, 1280f, 720f)

    @Test fun onlyChangesReachThePresenterAndAPictureWithoutBarsIsOff() {
        val on = AmbientSettings(enabled = true, opacity = 60)
        ambient.update(on, 1280f, 800f, AmbientRect(0f, 0f, 1280f, 800f))
        ambient.update(on, 1280f, 800f, AmbientRect(0f, 0f, 1280f, 800f))
        assertEquals(1, sent.size)
        assertEquals(0f, sent.last()[Hdr.AMBIENT_ENABLED])
        ambient.update(on, 1280f, 800f, picture)
        val blur = sent.last()
        assertEquals(1f, blur[Hdr.AMBIENT_ENABLED])
        assertEquals(.6f, blur[Hdr.AMBIENT_OPACITY], 1e-6f)
        assertEquals(AmbientSettings.BLUR_SATURATION, blur[Hdr.AMBIENT_SATURATION])
        assertEquals(2f, blur[Hdr.AMBIENT_BAR_COUNT])
        assertEquals(listOf(0f, 0f, 1280f, 40f, 0f, 760f, 1280f, 40f), blur.copyOfRange(Hdr.AMBIENT_BARS, Hdr.AMBIENT_BARS + 8).toList())
        ambient.update(on.copy(enabled = false), 1280f, 800f, picture)
        assertEquals(0f, sent.last()[Hdr.AMBIENT_ENABLED])
        assertEquals(3, sent.size)
    }

    @Test fun glowStepsWithThePresentersCopiesAndHoldsWithoutNewOnes() {
        val glow = AmbientSettings(enabled = true, style = AmbientSettings.Style.GLOW)
        ambient.update(glow, 1280f, 800f, picture)
        // Black until the first copy: no slice has any strength
        assertTrue(strengths(sent.last(), 0).all { it == 0f })
        // Green along the top edge, black elsewhere but for a grey square that moves, so each copy is a new picture
        for (frame in 1..25) {
            copy = greenTop(frame)
            serial++
            now += 40
            ambient.update(glow, 1280f, 800f, picture)
        }
        val lit = sent.last()
        assertTrue(strengths(lit, 0).all { it > .3f })
        assertTrue(strengths(lit, 1).all { it == 0f })
        // No new copy: nothing changes, so nothing is sent
        val count = sent.size
        now += 500
        ambient.update(glow, 1280f, 800f, picture)
        assertEquals(count, sent.size)
    }

    @Test fun theHdrWindowsGlowGoesOnFromTheDelosWindowsAtTheHandOff() {
        // The DELOS window's glow (its AmbientPass) lit by green along the top edge of its SDR pictures
        val delos = AmbientGlowFrames()
        for (frame in 1..25) {
            now += 40
            delos.copied(greenTop(frame), COPY_WIDTH, COPY_HEIGHT, true, now)
        }
        val glow = AmbientSettings(enabled = true, style = AmbientSettings.Style.GLOW)
        // The HDR window's first fill shows the same light and Glow's time before its own first copy: no jump to black
        hdrAmbient(handOff = delos).update(glow, 1280f, 800f, picture)
        val first = sent.last()
        assertTrue(strengths(first, 0).all { it > .3f })
        assertEquals(delos.time, first[Hdr.AMBIENT_TIME])
        val light = AmbientGeometry.sliceData(delos.glow!!, FloatArray(AmbientGeometry.sliceDataLength(AmbientGlow.SLICES_ALONG_WIDTH)))
        assertEquals(light.toList(), first.copyOfRange(Hdr.AMBIENT_SLICES, Hdr.AMBIENT_SLICES + light.size).toList())
        // The DELOS window's glow is its own: the HDR window's steps leave it as it was
        val before = delos.glow!!.edges[0].envelope.copyOf()
        val carried = hdrAmbient(handOff = delos)
        carried.update(glow, 1280f, 800f, picture)
        copy = IntArray(COPY_WIDTH * COPY_HEIGHT) { 0xFF000000.toInt() }
        serial++
        now += 40
        carried.update(glow, 1280f, 800f, picture)
        assertTrue(strengths(sent.last(), 0).zip(before.toList()).all { (after, was) -> after < was })
        assertEquals(before.toList(), delos.glow!!.edges[0].envelope.toList())
    }

    /** A Glow copy green along the top edge, black elsewhere but for a grey square at [frame], so each copy is a new picture. */
    private fun greenTop(frame: Int) = IntArray(COPY_WIDTH * COPY_HEIGHT) { i ->
        val x = i % COPY_WIDTH
        val y = i / COPY_WIDTH
        when {
            y < COPY_HEIGHT / 10 -> 0xFF00FF00.toInt()
            y in 60..70 && x in frame..frame + 20 -> 0xFF3C3C3C.toInt()
            else -> 0xFF000000.toInt()
        }
    }

    /** Edge [edge]'s slice strengths in the values sent (AmbientGeometry.sliceData's layout). */
    private fun strengths(values: FloatArray, edge: Int): List<Float> {
        val slices = values[Hdr.AMBIENT_COUNT].toInt()
        assertEquals(AmbientGlow.SLICES_ALONG_WIDTH, slices)
        assertTrue(AmbientGeometry.sliceDataLength(slices) <= values.size - Hdr.AMBIENT_SLICES)
        return List(slices) { values[Hdr.AMBIENT_SLICES + 4 * (edge * slices + it) + 3] }
    }

    private companion object {
        // AmbientGeometry.glowCopySize for 64 slices along a 16:9 picture
        const val COPY_WIDTH = 256
        const val COPY_HEIGHT = 144
    }
}
