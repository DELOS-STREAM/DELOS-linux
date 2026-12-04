package com.limelight.shell.ui

import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import org.junit.Assert.assertEquals
import org.junit.Test

/** Shared rings sample the item's animation, never a separately delayed or faster ring animation. */
class EntranceVisibilityTest {
    @Test
    fun everyStaggerPlaceKeepsTheRingHiddenUntilItsItemAndUsesTheExactItemCurve() {
        for (index in 0..Motion.STAGGER_CAP) {
            for (base in listOf(Motion.ROW_DELAY, Motion.MENU_DELAY)) {
                val delay = Motion.staggerDelay(index, base, Motion.STAGGER_ROW)
                val item = TargetBasedAnimation(
                    tween<Float>(Motion.ROW_IN, delayMillis = delay, easing = EaseOut),
                    Float.VectorConverter, 0f, 1f,
                )
                var time = 0L
                val entrance = EntranceVisibility { item.getValueFromNanos(time * 1_000_000L) }
                for (millis in 0L..(delay + Motion.ROW_IN + 1).toLong()) {
                    time = millis
                    val ringAlpha = entrance.alphaSince(null)
                    assertEquals("place $index at $millis ms", item.getValueFromNanos(time * 1_000_000L), ringAlpha, 0f)
                    if (millis <= delay) assertEquals(0f, ringAlpha, 0f)
                    if (millis >= delay + Motion.ROW_IN) assertEquals(1f, ringAlpha, 0f)
                }
            }
        }
    }

    @Test
    fun enclosingScreenOrPopoverOpacityIsNotAppliedTwiceByTheHost() {
        val screen = EntranceVisibility { .4f }
        val row = EntranceVisibility { .6f }.apply { parent = screen }
        assertEquals(.6f, row.alphaSince(screen), 0f)
        assertEquals(.4f * .6f, .4f * row.alphaSince(screen), 0f)
        assertEquals(1f, screen.alphaSince(screen), 0f)
    }

    @Test
    fun nestedContainersContributeEveryEntranceBelowTheHost() {
        val screen = EntranceVisibility { .3f }
        val group = EntranceVisibility { .5f }.apply { parent = screen }
        val item = EntranceVisibility { .7f }.apply { parent = group }
        assertEquals(.5f * .7f, item.alphaSince(screen), 0f)
        assertEquals(.7f, item.alphaSince(group), 0f)
    }

    @Test
    fun switchingFocusToAnEnteringSiblingUsesItsLiveProgressWithoutAnOldRingFlash() {
        var firstProgress = 1f
        var secondProgress = 0f
        val first = EntranceVisibility { firstProgress }
        val second = EntranceVisibility { secondProgress }
        var focused = first
        assertEquals(1f, focused.alphaSince(null), 0f)
        focused = second
        assertEquals(0f, focused.alphaSince(null), 0f)
        firstProgress = .8f
        secondProgress = .25f
        assertEquals(.25f, focused.alphaSince(null), 0f)
        secondProgress = 1f
        assertEquals(1f, focused.alphaSince(null), 0f)
    }

    @Test
    fun reducedMotionSharesTheExistingItemFadeAndAddsNoRingMovement() {
        var progress = 0f
        val entrance = EntranceVisibility { progress }
        for (value in listOf(0f, .1f, .5f, .9f, 1f)) {
            progress = value
            assertEquals(value, entrance.alphaSince(null), 0f)
            assertEquals(0f, Motion.rise(Motion.RISE, value, reduced = true), 0f)
        }
    }

    @Test
    fun customKeyboardEntranceUsesItsExistingClockAndSettledItemsStayVisible() {
        var progress = 0f
        val keyboardRow = EntranceVisibility { progress }
        assertEquals(0f, keyboardRow.alphaSince(null), 0f)
        progress = .63f
        assertEquals(.63f, keyboardRow.alphaSince(null), 0f)
        progress = 1f
        repeat(3) { assertEquals(1f, keyboardRow.alphaSince(null), 0f) }
    }
}
