package com.limelight.shell

import android.content.Context
import android.os.Looper
import android.view.SurfaceView
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class StreamPictureCopyTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private var asked = 0
    private val view = SurfaceView(context)
    private val copy = StreamPictureCopy({ asked++; view }, { null })

    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test fun nothingIsCopiedWhileNoGlassShows() {
        idle(500)
        assertEquals(0, asked)
        assertNull(copy.frame)
    }

    @Test fun aPictureWithoutASurfaceYetIsWaitedForAndGivesNoFrame() {
        copy.run(true)
        idle(200)
        // About every 33 ms the copier looks again: the stream's surface may come later
        assertTrue("asked $asked times", asked >= 4)
        assertNull(copy.frame)
        copy.run(false)
    }

    @Test fun turningTheGlassOffStopsTheCopies() {
        copy.run(true)
        idle(100)
        copy.run(false)
        val before = asked
        idle(500)
        assertEquals(before, asked)
        assertNull(copy.frame)
    }
}
