package com.limelight.shell.ps

import com.limelight.shell.ui.BreathingTest
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.Motion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The PlayStation sign-in's pills rest at the design's 36 however long a translation makes them, and breathe apart around the focused
 * one so it keeps the focus air in every frame (docs/DESIGN_SYSTEM.md, "Breathing row", L11).
 */
class PsPillsTest {
    private fun pill(width: Float) = BreathingTest.Case("pill $width", FocusSpacing.PILL, Motion.FOCUS_RING_IN, Motion.FOCUS_RING_OUT, listOf(width))

    @Test
    fun theSignInPillsRestAtTheDesignsGapAndKeepTheAirForLongTranslations() {
        // From a short English "Sign in" (about 220 px) to a long label at 130 % (900 px), either pill focused or the focus moving across
        var keep = 150f
        while (keep <= 900f) {
            var signIn = 150f
            while (signIn <= 900f) {
                val pair = PsPills.signIn(keep, signIn)
                assertEquals(PsPills.SIGN_IN_GAP, pair.rest + pair.opening(0f, 0f), 0f)
                val least = BreathingTest.leastAir(pair, pill(keep), pill(signIn))
                assertTrue("keep $keep sign in $signIn: $least", least >= FocusSpacing.AIR - EPSILON)
                signIn += 50f
            }
            keep += 50f
        }
    }

    private companion object {
        const val EPSILON = .001f
    }
}
