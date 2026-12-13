// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.binding.video.AmbientGeometry
import com.limelight.binding.video.AmbientGlow
import com.limelight.binding.video.AmbientRect
import com.limelight.binding.video.AmbientSettings
import com.limelight.binding.video.LetterboxDetector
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
    private var profileSerial = 0L
    private var profileCopy: IntArray? = null
    private fun hdrAmbient() = HdrAmbient({ now }, { after, pixels, size ->
        val next = copy?.takeIf { serial > after }
        if (next == null) 0L else {
            next.copyInto(pixels)
            size[0] = COPY_WIDTH
            size[1] = COPY_HEIGHT
            serial
        }
    }, { sent += it.copyOf() }, { after, pixels, size ->
        val next = profileCopy?.takeIf { profileSerial > after }
        if (next == null) 0L else {
            next.copyInto(pixels)
            size[0] = PROFILE_WIDTH
            size[1] = PROFILE_HEIGHT
            profileSerial
        }
    })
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

    @Test fun removeLetterboxingFillsTheGamesOwnBarsOnceTheyHoldAndGivesThemBackWhenOff() {
        val on = AmbientSettings(enabled = true, opacity = 60, removeLetterbox = true)
        // A 4:3 game in the 16:9 picture: black columns at its sides (an eighth of its width each), grey between them
        profileCopy = IntArray(PROFILE_WIDTH * PROFILE_HEIGHT) { if (it % PROFILE_WIDTH in 80 until 560) 0xFF808080.toInt() else 0xFF000000.toInt() }
        repeat(LetterboxDetector.SETTLE_SAMPLES) {
            // Until the cut holds, the fill is only in the window's own bars
            assertEquals(2f, sent.lastOrNull()?.get(Hdr.AMBIENT_BAR_COUNT) ?: 2f)
            profileSerial++
            now += LetterboxDetector.SAMPLE_INTERVAL_MS
            ambient.update(on, 1280f, 800f, picture, reducedMotion = true)
        }
        val trimmed = sent.last()
        // The presenter makes the copy at the picture's on-screen size, capped
        assertEquals(listOf(640f, 360f), trimmed.copyOfRange(Hdr.AMBIENT_PROFILE_SIZE, Hdr.AMBIENT_PROFILE_SIZE + 2).toList())
        // The window's bars and the game's: four rectangles around the 960 × 720 game
        assertEquals(4f, trimmed[Hdr.AMBIENT_BAR_COUNT])
        assertEquals(listOf(0f, 0f, 1280f, 40f, 0f, 760f, 1280f, 40f, 0f, 40f, 160f, 720f, 1120f, 40f, 160f, 720f),
            trimmed.copyOfRange(Hdr.AMBIENT_BARS, Hdr.AMBIENT_BARS + 16).toList())
        // Blur's crop is taken from the game's part of the copied picture
        val cropX = trimmed[Hdr.AMBIENT_CROP]
        val cropWidth = trimmed[Hdr.AMBIENT_CROP + 2]
        assertTrue(cropX >= .125f - 1e-6f && cropX + cropWidth <= .875f + 1e-6f)
        // Off: the whole picture again, with only the window's bars and no copy for the detection
        ambient.update(on.copy(removeLetterbox = false), 1280f, 800f, picture, reducedMotion = true)
        val whole = sent.last()
        assertEquals(2f, whole[Hdr.AMBIENT_BAR_COUNT])
        assertEquals(listOf(0f, 0f, 1280f, 40f, 0f, 760f, 1280f, 40f), whole.copyOfRange(Hdr.AMBIENT_BARS, Hdr.AMBIENT_BARS + 8).toList())
        assertEquals(0f, whole[Hdr.AMBIENT_PROFILE_SIZE])
    }

    @Test fun glowFollowsTheTrimInItsViewportAndCopy() {
        val glow = AmbientSettings(enabled = true, style = AmbientSettings.Style.GLOW, removeLetterbox = true)
        // A film in the 16:9 picture: black rows above and below it (a tenth of its height each)
        profileCopy = IntArray(PROFILE_WIDTH * PROFILE_HEIGHT) { if (it / PROFILE_WIDTH in 36 until 324) 0xFF808080.toInt() else 0xFF000000.toInt() }
        repeat(LetterboxDetector.SETTLE_SAMPLES) {
            profileSerial++
            now += LetterboxDetector.SAMPLE_INTERVAL_MS
            ambient.update(glow, 1280f, 800f, picture, reducedMotion = true)
        }
        val values = sent.last()
        assertEquals(listOf(0f, 112f, 1280f, 576f), values.copyOfRange(Hdr.AMBIENT_VIEWPORT, Hdr.AMBIENT_VIEWPORT + 4).toList())
        assertEquals(listOf(112f, 112f), values.copyOfRange(Hdr.AMBIENT_BAR_SIZES, Hdr.AMBIENT_BAR_SIZES + 2).toList())
        // The whole picture is copied so that its kept part has Glow's 256 × 115 pixels
        assertEquals(listOf(256f, 144f), values.copyOfRange(Hdr.AMBIENT_COPY_SIZE, Hdr.AMBIENT_COPY_SIZE + 2).toList())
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
        // Remove letterboxing's copy of a 1280 × 720 picture
        const val PROFILE_WIDTH = 640
        const val PROFILE_HEIGHT = 360
    }
}
