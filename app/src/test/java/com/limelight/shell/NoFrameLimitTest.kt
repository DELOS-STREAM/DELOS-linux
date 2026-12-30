package com.limelight.shell

import android.os.Handler
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/** Every start that waits for a picture nobody sends any more has an end. */
@RunWith(RobolectricTestRunner::class)
class NoFrameLimitTest {
    private var ended = 0
    private val limit = NoFrameLimit(Handler(Looper.getMainLooper())) { ended++ }

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test fun aSurfaceLostWhileConnectingEndsTheStart() {
        limit.surfaceLost(connecting = true)
        pass(NO_FRAME_MS - 1)
        assertEquals(0, ended)
        pass(1)
        assertEquals(1, ended)
    }

    @Test fun aSurfaceLostAfterTheConnectionDoesNotMakeItLonger() {
        limit.connected()
        pass(NO_FRAME_MS - 100)
        limit.surfaceLost(connecting = false)
        pass(100)
        assertEquals(1, ended)
        pass(2 * NO_FRAME_MS)
        assertEquals("told once", 1, ended)
    }
}
