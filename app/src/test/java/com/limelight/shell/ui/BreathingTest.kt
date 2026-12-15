package com.limelight.shell.ui

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Breathing rows (docs/DESIGN_SYSTEM.md, "Breathing row"): the focus air holds in every frame. A model of the app's own focus motion,
 * millisecond by millisecond: the element's scale on [EaseSpring] over [Motion.FOCUS], its ring fading on [EaseOut] (focusEffects:
 * [Motion.FOCUS_RING_IN] / [Motion.FOCUS_RING_OUT]; a text field: [Motion.FOCUS] both ways), and the gap's opening on [EaseOut] over
 * [Breathing.OPEN] / [Breathing.CLOSE] to [Breathing.target]. Every look, size and resting gap the app uses, for a gained focus, a
 * focus handed over between two neighbours and a focus that comes back while the gap is still closing.
 */
class BreathingTest {
    @Test
    fun aLabelSlidesOnlyAsFarAsTheFocusAirNeeds() {
        // A label resting closer than the focus air slides the rest of the way; one that already has it, or more, stays put
        assertEquals(8f, Breathing.labelSlide(16f), 0f)
        assertEquals(FocusSpacing.AIR, Breathing.labelSlide(0f), 0f)
        assertEquals(0f, Breathing.labelSlide(FocusSpacing.AIR), 0f)
        assertEquals(0f, Breathing.labelSlide(40f), 0f)
    }

    @Test
    fun aGainedFocusKeepsTheFocusAirInEveryFrame() {
        for (case in CASES) for (size in case.sizes) for (rest in RESTS) {
            val target = Breathing.target(case.look, size, rest)
            var t = 0f
            while (t <= END) {
                val air = rest + push(target, t, gaining = true) - lit(case, size, t, gaining = true)
                assertTrue("${case.name} $size at $rest, $t ms: air $air", air >= FocusSpacing.AIR - EPSILON)
                t += STEP
            }
        }
    }

    @Test
    fun aFocusHandedToTheNeighbourKeepsTheAirAndTheClearSpaceInEveryFrame() {
        // The old element loses the focus as the new one gains it: the gap between them opens by the larger of their two openings
        for (case in CASES) for (old in case.sizes) for (new in case.sizes) for (rest in RESTS) {
            val oldTarget = Breathing.target(case.look, old, rest)
            val newTarget = Breathing.target(case.look, new, rest)
            var t = 0f
            while (t <= END) {
                val gap = rest + maxOf(push(oldTarget, t, gaining = false), push(newTarget, t, gaining = true))
                val rNew = lit(case, new, t, gaining = true)
                val rOld = lit(case, old, t, gaining = false)
                assertTrue("${case.name} $old → $new at $rest, $t ms: air", gap - rNew >= FocusSpacing.AIR - EPSILON)
                assertTrue("${case.name} $old → $new at $rest, $t ms: clear", gap - rNew - rOld >= FocusSpacing.CLEAR - EPSILON)
                t += STEP
            }
        }
    }

    @Test
    fun aFocusThatComesBackWhileTheGapClosesKeepsTheAir() {
        // Lost at 0, back at [back]: the scale, the ring and the opening each restart from where they are towards focused
        for (case in CASES) for (size in case.sizes) for (rest in RESTS) for (back in listOf(10f, 40f, 80f, 150f, 250f, 400f)) {
            val target = Breathing.target(case.look, size, rest)
            val scaleThen = scale(case.look, back, gaining = false)
            val ringThen = ring(case, back, gaining = false)
            val pushThen = push(target, back, gaining = false)
            var t = back
            while (t <= back + END) {
                val dt = t - back
                val s = scaleThen + (case.look.scale - scaleThen) * EaseSpring.transform(fraction(dt, Motion.FOCUS))
                val a = ringThen + (1f - ringThen) * EaseOut.transform(fraction(dt, case.ringIn))
                val lit = (s - 1f) * size / 2f + (if (case.look.ringScales) s else 1f) * ringOf(case.look) * a
                val gap = rest + pushThen + (target - pushThen) * EaseOut.transform(fraction(dt, Breathing.OPEN))
                assertTrue("${case.name} $size at $rest back at $back, $t ms", gap - lit >= FocusSpacing.AIR - EPSILON)
                t += STEP
            }
        }
    }

    @Test
    fun aGapRestsAtItsDesignValueButNeverUnderTheFocusAir() {
        assertEquals(36f, Breathing.rest(36f), 0f)
        assertEquals(FocusSpacing.AIR, Breathing.rest(16f), 0f)
        // A 183 px pill (Save) opens a 24 px gap by its whole reach at the spring's top, a whole pixel
        assertEquals(17f, Breathing.target(FocusSpacing.PILL, 183f, 24f), 0f)
        // A gap wide enough already opens nothing
        assertEquals(0f, Breathing.target(FocusSpacing.PILL, 183f, 48f), 0f)
        // A look whose ring lies inside its edge (a key) never opens a gap
        assertEquals(0f, Breathing.target(FocusLook(1f, outset = -4f, band = 4f), 74f, 24f), 0f)
    }

    @Test
    fun theGroupSplitsAtTheOpenedGapsAndKeepsItsAnchor() {
        val openings = floatArrayOf(10f, 4f)
        assertArrayEquals(floatArrayOf(0f, 10f, 14f), Breathing.shifts(openings, BreathAnchor.START), 1e-4f)
        assertArrayEquals(floatArrayOf(-7f, 3f, 7f), Breathing.shifts(openings, BreathAnchor.CENTER), 1e-4f)
        assertArrayEquals(floatArrayOf(-14f, -4f, 0f), Breathing.shifts(openings, BreathAnchor.END), 1e-4f)
        // The middle one of three focused: both gaps open by its target, the row stays centred around it
        val progress = floatArrayOf(0f, 1f, 0f)
        val target = floatArrayOf(17f, 17f, 17f)
        val open = Breathing.openings(progress, target, target)
        assertArrayEquals(floatArrayOf(17f, 17f), open, 1e-4f)
        assertArrayEquals(floatArrayOf(-17f, 0f, 17f), Breathing.shifts(open, BreathAnchor.CENTER), 1e-4f)
        // At rest nothing moves
        assertArrayEquals(floatArrayOf(0f, 0f, 0f), Breathing.shifts(Breathing.openings(FloatArray(3), target, target), BreathAnchor.CENTER), 1e-4f)
    }

    @Test
    fun aPairOpensByTheLargerOfItsTwoElements() {
        val pair = BreathingPair(FocusSpacing.PILL, 76f, null, 0f, 32f)
        // A 76 px pill at the spring's top reaches 12.04 across its height: 12.04 + 24 - 32 → 5
        assertEquals(5f, pair.opening(1f, 1f), 0f)
        assertEquals(2.5f, pair.opening(.5f, 0f), 1e-4f)
        assertEquals(0f, pair.opening(0f, 1f), 0f)
    }

    /** A focus look and how its ring fades in ([ringIn]) and out ([ringOut]), with the sizes along the axis the app gives it. */
    class Case(val name: String, val look: FocusLook, val ringIn: Int, val ringOut: Int, val sizes: List<Float>)

    companion object {
        private const val STEP = 1f
        private const val END = 900f
        private const val EPSILON = 1e-3f
        private val RESTS = listOf(24f, 28f, 30f, 31f, 32f, 34f, 36f, 44f)

        private val EFFECTS_IN = Motion.FOCUS_RING_IN
        private val EFFECTS_OUT = Motion.FOCUS_RING_OUT

        /** Every look in a breathing group, with its sizes along either axis. */
        val CASES = listOf(
            Case("pill", FocusSpacing.PILL, EFFECTS_IN, EFFECTS_OUT, listOf(64f, 76f, 120f, 183f, 300f, 450f, 610f, 900f)),
            Case("text field", FIELD_LOOK, Motion.FOCUS, Motion.FOCUS, listOf(FIELD_HEIGHT, 560f, 790f)),
            Case("top navigation", StatusBarLayout.NAV_LOOK, EFFECTS_IN, EFFECTS_OUT, listOf(56f, 64f)),
            Case("tile", FocusSpacing.TILE, EFFECTS_IN, EFFECTS_OUT, listOf(176f, 300f, 472f)),
            Case("details toggle", FocusLook(1.06f, outset = 3f, band = 3f), EFFECTS_IN, EFFECTS_OUT, listOf(51f, 154f, 240f)),
            Case("chip", FocusLook(scale = 1.05f, outset = 3f, band = 3f, ringScales = false), EFFECTS_IN, EFFECTS_OUT, listOf(44f, 60f, 200f, 400f)),
            Case("overview button", FocusLook(scale = 1.06f, outset = 7f, band = 4f), EFFECTS_IN, EFFECTS_OUT, listOf(86f, 300f, 600f)),
            Case("tv tab", FocusLook(1.04f, outset = 2f, band = 4f), EFFECTS_IN, EFFECTS_OUT, listOf(66f, 120f, 280f)),
        )

        private fun fraction(t: Float, millis: Int): Float = (t / millis).coerceIn(0f, 1f)

        private fun ringOf(look: FocusLook): Float = if (look.band > 0f) look.outset + look.band else 0f

        /** The element's scale [t] ms after it gained ([gaining]) or lost the focus. */
        private fun scale(look: FocusLook, t: Float, gaining: Boolean): Float {
            val p = EaseSpring.transform(fraction(t, Motion.FOCUS))
            return if (gaining) 1f + (look.scale - 1f) * p else look.scale - (look.scale - 1f) * p
        }

        /** The ring's alpha [t] ms after the focus came or went. */
        private fun ring(case: Case, t: Float, gaining: Boolean): Float =
            if (gaining) EaseOut.transform(fraction(t, case.ringIn)) else 1f - EaseOut.transform(fraction(t, case.ringOut))

        /** How far the element's lit focus edge reaches past its edge at rest [t] ms after the focus came or went. */
        fun lit(case: Case, size: Float, t: Float, gaining: Boolean): Float {
            val s = scale(case.look, t, gaining)
            return (s - 1f) * size / 2f + (if (case.look.ringScales) s else 1f) * ringOf(case.look) * ring(case, t, gaining)
        }

        /** What the element opens its gap by [t] ms after the focus came or went ([Breathing.OPEN], [Breathing.CLOSE]). */
        fun push(target: Float, t: Float, gaining: Boolean): Float =
            if (gaining) target * EaseOut.transform(fraction(t, Breathing.OPEN)) else target * (1f - Motion.EaseInOut.transform(fraction(t, Breathing.CLOSE)))

        /** The least focus air a [pair] keeps through a gained focus of either element and a handover between them. */
        fun leastAir(pair: BreathingPair, before: Case?, after: Case?): Float {
            var least = Float.MAX_VALUE
            val rest = pair.rest
            val tb = pair.before?.let { Breathing.target(it, pair.beforeSize, rest) } ?: 0f
            val ta = pair.after?.let { Breathing.target(it, pair.afterSize, rest) } ?: 0f
            var t = 0f
            while (t <= END) {
                if (before != null) least = minOf(least, rest + maxOf(push(tb, t, true), push(ta, t, false)) - lit(before, pair.beforeSize, t, true))
                if (after != null) least = minOf(least, rest + maxOf(push(ta, t, true), push(tb, t, false)) - lit(after, pair.afterSize, t, true))
                t += STEP
            }
            return least
        }
    }
}
