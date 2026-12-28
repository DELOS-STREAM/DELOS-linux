package com.limelight.shell

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** One pull of a trigger is one step, whatever its pad sends for it. */
class TriggerPullsTest {
    // The hints' hook is always there and lets through what is not theirs
    private val keys = GlobalKeys().apply { hint = { false } }
    private val steps = mutableListOf<Int>().also { list -> keys.listener = { list += it } }
    private val pulls = TriggerPulls()

    private val l2 = KeyEvent.KEYCODE_BUTTON_L2
    private val r2 = KeyEvent.KEYCODE_BUTTON_R2

    @Test
    fun `a pad with axes alone steps once per pull, when it is let go`() {
        for (v in listOf(0f, .2f, .6f, 1f, .9f)) keys.triggers(1, 0f, v)
        assertEquals(emptyList<Int>(), steps)
        for (v in listOf(.3f, .1f, 0f, 0f)) keys.triggers(1, 0f, v)
        assertEquals(listOf(r2), steps)
        keys.triggers(1, 1f, 0f)
        keys.triggers(1, 0f, 0f)
        assertEquals(listOf(r2, l2), steps)
    }

    @Test
    fun `a pad with the axis and the key still steps once`() {
        // The key may come before or after the axis at both ends of the pull
        for (order in listOf("KkAa", "KAka", "KAak", "AKka", "AKak")) {
            val ended = order.count {
                when (it) {
                    'K' -> pulls.key(1, l2, true)
                    'k' -> pulls.key(1, l2, false)
                    'A' -> pulls.axis(1, l2, 1f)
                    else -> pulls.axis(1, l2, 0f)
                }
            }
            // A key that came and went before the axis moved is a pull of its own
            assertEquals(order, if (order == "KkAa") 2 else 1, ended)
        }
    }

    @Test
    fun `a trembling trigger near the threshold does not step again`() {
        assertFalse(pulls.axis(1, l2, .52f))
        assertFalse(pulls.axis(1, l2, .45f))
        assertFalse(pulls.axis(1, l2, .55f))
        assertTrue(pulls.axis(1, l2, .1f))
        assertFalse(pulls.axis(1, l2, .2f))
    }

    @Test
    fun `two pads do not mix their pulls`() {
        assertFalse(pulls.axis(1, l2, 1f))
        assertFalse(pulls.axis(2, l2, 0f))
        assertTrue(pulls.axis(1, l2, 0f))
    }

    @Test
    fun `a recorded button gets no step from the axis`() {
        keys.capture = { true }
        keys.triggers(1, 1f, 0f)
        keys.triggers(1, 0f, 0f)
        assertEquals(emptyList<Int>(), steps)
        keys.capture = null
        keys.triggers(1, 0f, 0f)
        assertEquals(emptyList<Int>(), steps)
    }
}
