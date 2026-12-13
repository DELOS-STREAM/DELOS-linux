package com.limelight.binding.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ambient mode's Remove letterboxing (#289; DELOS for Apple LetterboxDetectorTests): which bars count, how long they must hold,
 * and how the cut moves.
 */
class LetterboxDetectorTest {
    /** A profile of [length] rows: [bar] rows at each end at [black] (compression noise), the rest a bright, varied picture. */
    private fun letterboxed(length: Int = 1080, bar: Int, black: Float = 0.03f) =
        FloatArray(length) { if (it < bar || it >= length - bar) black else 0.35f + 0.5f * (it % 7) / 7 }

    private val picture = FloatArray(1920) { 0.35f + 0.5f * (it % 5) / 5 }

    /** [detector] after [count] samples of [rows] (and a plain picture's columns). */
    private fun feed(detector: LetterboxDetector, rows: FloatArray, columns: FloatArray = picture, count: Int) =
        repeat(count) { detector.sample(rows, columns) }

    @Test fun steadyBarsAreCutAfterASecond() {
        val detector = LetterboxDetector()
        val rows = letterboxed(bar = 60)
        feed(detector, rows, count = LetterboxDetector.SETTLE_SAMPLES - 1)
        assertEquals("not before the run is long enough", LetterboxInset.NONE, detector.inset)
        assertTrue(detector.sample(rows, picture))
        assertEquals(60.0 / 1080, detector.inset.vertical, 1e-9)
        assertEquals(0.0, detector.inset.horizontal, 0.0)
    }

    @Test fun aPillarboxIsCutLeftAndRight() {
        val detector = LetterboxDetector()
        // A 4:3 picture in a 16:9 frame: 240 black columns on each side
        val columns = FloatArray(1920) { if (it < 240 || it >= 1680) 0.02f else 0.3f + 0.6f * (it % 3) / 3 }
        feed(detector, letterboxed(bar = 0), columns, LetterboxDetector.SETTLE_SAMPLES)
        assertEquals(0.125, detector.inset.horizontal, 1e-9)
        assertEquals(0.0, detector.inset.vertical, 0.0)
    }

    @Test fun aDarkSceneIsNoLetterbox() {
        // Symmetric dark edges that brighten slowly (a night sky above, dark ground below): no clear edge after the dark rows
        val soft = FloatArray(1080) { minOf(0.6f, minOf(it, 1079 - it) / 400f) }
        assertNull(LetterboxDetector.measure(soft))
        // Dark at the top only: the bars must be alike
        val sky = FloatArray(1080) { if (it < 120) 0.03f else 0.5f }
        assertNull(LetterboxDetector.measure(sky))
        val detector = LetterboxDetector()
        feed(detector, soft, count = 30)
        feed(detector, sky, count = 30)
        assertEquals(LetterboxInset.NONE, detector.inset)
    }

    @Test fun aBlackFrameOrThickBarsTellNothing() {
        assertNull(LetterboxDetector.measure(FloatArray(1080) { 0.01f }))
        // A thin picture band in the middle: bars over 30 % are a loading screen, not a letterbox
        assertNull(LetterboxDetector.measure(letterboxed(bar = 400)))
        // An encoder's few dark rows are no bars
        assertEquals(0.0, LetterboxDetector.measure(letterboxed(bar = 4))!!, 0.0)
    }

    @Test fun aFadeToBlackKeepsTheCutAndBreaksNoRun() {
        val detector = LetterboxDetector()
        val rows = letterboxed(bar = 60)
        val black = FloatArray(1080)
        // Black frames between the samples of a run neither count nor end it
        repeat(LetterboxDetector.SETTLE_SAMPLES) {
            detector.sample(rows, picture)
            detector.sample(black, black)
        }
        val cut = detector.inset
        assertTrue(cut.vertical > 0)
        // A fade through black and back: the cut stays
        feed(detector, black, black, 40)
        assertEquals(cut, detector.inset)
        feed(detector, rows, count = 5)
        assertEquals(cut, detector.inset)
    }

    @Test fun hysteresisKeepsTheCutThroughNoiseAndGivesWayToThePicture() {
        val detector = LetterboxDetector()
        feed(detector, letterboxed(bar = 60), count = LetterboxDetector.SETTLE_SAMPLES)
        val cut = detector.inset
        // Noise in the bars brighter than black but darker than picture: still bars
        feed(detector, letterboxed(bar = 60, black = 0.1f), count = 20)
        assertEquals(cut, detector.inset)
        // The game comes back full screen: the cut gives way after a few samples
        val full = letterboxed(bar = 0)
        feed(detector, full, count = LetterboxDetector.RELEASE_SAMPLES - 1)
        assertEquals(cut, detector.inset)
        assertTrue(detector.sample(full, picture))
        assertEquals(LetterboxInset.NONE, detector.inset)
    }

    @Test fun widerBarsNeedTheFullRunAgain() {
        val detector = LetterboxDetector()
        feed(detector, letterboxed(bar = 60), count = LetterboxDetector.SETTLE_SAMPLES)
        val wider = letterboxed(bar = 140)
        feed(detector, wider, count = LetterboxDetector.SETTLE_SAMPLES - 1)
        assertEquals(60.0 / 1080, detector.inset.vertical, 1e-9)
        feed(detector, wider, count = 1)
        assertEquals(140.0 / 1080, detector.inset.vertical, 1e-9)
    }

    @Test fun theProfilesAreEachRowsAndColumnsBrightestLuma() {
        // 4 × 3 pixels: the middle row white in its second column, everything else black
        val pixels = IntArray(12) { if (it == 5) 0xFFFFFFFF.toInt() else 0xFF000000.toInt() }
        assertEquals(listOf(0f, 1f, 0f), LetterboxDetector.profile(pixels, 4, 3, rows = true).map { Math.round(it * 1000) / 1000f })
        assertEquals(listOf(0f, 1f, 0f, 0f), LetterboxDetector.profile(pixels, 4, 3, rows = false).map { Math.round(it * 1000) / 1000f })
        // Pure red is BT.709's 0.2126: a clear edge
        val red = IntArray(1) { 0xFFFF0000.toInt() }
        assertTrue(LetterboxDetector.profile(red, 1, 1, rows = true)[0] >= LetterboxDetector.EDGE_LUMA)
    }

    @Test fun theTrimEasesBothWaysAndJumpsWithReducedMotion() {
        val trim = LetterboxTrim()
        val cut = LetterboxInset(0.1, 0.0)
        trim.move(cut, 10_000, reducedMotion = false)
        assertEquals(LetterboxInset.NONE, trim.shown(10_000))
        val half = trim.shown(10_000 + LetterboxTrim.DURATION_MS / 2).vertical
        assertTrue("CSS ease is past half way at half time: $half", half > 0.05 && half < 0.1)
        assertTrue(trim.moving(10_000 + LetterboxTrim.DURATION_MS / 2))
        assertEquals(cut, trim.shown(10_000 + LetterboxTrim.DURATION_MS))
        assertFalse(trim.moving(10_000 + LetterboxTrim.DURATION_MS))
        // Back to the whole picture from half way: no jump
        trim.move(LetterboxInset.NONE, 20_000, reducedMotion = false)
        trim.move(cut, 20_200, reducedMotion = false)
        val turned = trim.shown(20_200).vertical
        trim.move(LetterboxInset.NONE, 20_200, reducedMotion = false)
        assertEquals(turned, trim.shown(20_200).vertical, 1e-9)
        val reduced = LetterboxTrim()
        reduced.move(cut, 5_000, reducedMotion = true)
        assertEquals(cut, reduced.shown(5_000))
        assertFalse(reduced.moving(5_000))
    }

    @Test fun theTrimmedPictureKeepsItsPlaceAndSize() {
        val picture = AmbientRect(0f, 96f, 1920f, 1080f)
        assertEquals(picture to AmbientGeometry.WHOLE, AmbientGeometry.trimmed(picture, LetterboxInset.NONE))
        val (trimmed, shown) = AmbientGeometry.trimmed(picture, LetterboxInset(60.0 / 1080, 0.0))
        assertEquals(AmbientRect(0f, 156f, 1920f, 960f), trimmed)
        assertEquals(60f / 1080, shown.y, 1e-6f)
        assertEquals(960f / 1080, shown.height, 1e-6f)
        // The fill around it: the bars across the screen above and below
        val bars = AmbientBars.of(trimmed, 1920f, 1272f)!!
        assertTrue(bars.topAndBottom)
        assertEquals(listOf(156f, 156f), bars.rectangles(1920f, 1272f).map { it.height })
    }

    @Test fun aPillarboxInsideTopAndBottomBarsIsFilledOnAllSides() {
        val (trimmed, _) = AmbientGeometry.trimmed(AmbientRect(0f, 96f, 1920f, 1080f), LetterboxInset(0.0, 0.125))
        val bars = AmbientBars.of(trimmed, 1920f, 1272f)!!
        val rects = bars.rectangles(1920f, 1272f)
        assertEquals(listOf(1920f, 1920f, 240f, 240f), rects.map { it.width })
        assertEquals(listOf(96f, 96f, 1080f, 1080f), rects.map { it.height })
        // Glow lights the pair with the larger area: the side bars
        assertFalse(bars.topAndBottom)
    }

    @Test fun glowReadsTheEdgesOfTheKeptPartOnly() {
        // Black rows 0–15 and 128–143 (a letterbox), white below the top one and black above the bottom one
        val pixels = IntArray(256 * 144) { val y = it / 256; if (y in 16 until 24) 0xFFFFFFFF.toInt() else 0xFF000000.toInt() }
        val whole = AmbientGeometry.bandProfiles(pixels, 256, 144, 64, topAndBottom = true)
        assertTrue("the whole picture's top band is the black bar", whole[0].all { it < 0.05f })
        val kept = AmbientGeometry.bandProfiles(pixels, 256, 144, 64, true, AmbientRect(0f, 16f / 144, 1f, 112f / 144))
        assertTrue("the kept part's top band is its white edge", kept[0].all { it > 0.95f })
    }
}
