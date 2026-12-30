package com.limelight.shell

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.PI

/** The capture effect over a stream without the menu: there while it runs, gone after it, and the game keeps its input. */
@RunWith(RobolectricTestRunner::class)
// Without the lens (Android 12) and with it: the renderer of the test image for Android 13 does not compile its shader
@Config(sdk = [32, 35], application = Application::class, qualifiers = "w960dp-h540dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StreamShotOverlayTest {
    private lateinit var activity: ComponentActivity
    private val decor get() = activity.window.decorView as ViewGroup
    private val time = TestRecomposer()
    private val overlay by lazy { StreamShotOverlay(activity, time.recomposer) }
    private val video = Rect(60, 0, 900, 540)

    @Before fun setUp() {
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContentView(FrameLayout(activity))
    }

    private fun pass(ms: Int) = time.run(ms)

    @Test fun itIsThereOnlyWhileItRuns() {
        overlay.play(video, 1f)
        val view = decor.getChildAt(1)
        assertTrue(overlay.running && view.isAttachedToWindow)
        pass(400)
        overlay.show(Bitmap.createBitmap(84, 54, Bitmap.Config.ARGB_8888), video)
        pass(400)
        assertTrue(overlay.running)
        pass(ScreenshotEffect.DURATION_MS)
        assertFalse(overlay.running)
        assertNull("nothing is left over the stream", view.parent)
    }

    @Test fun aSecondPressStartsItAgainInTheSameView() {
        overlay.play(video, 1f)
        pass(900)
        val view = decor.getChildAt(1)
        overlay.play(video, 1f)
        pass(900)
        assertTrue("it runs its whole time again", overlay.running)
        assertSame(view, decor.getChildAt(1))
        pass(700)
        assertNull(view.parent)
    }

    @Test fun itTakesNoTouchAndNoFocus() {
        overlay.play(video, 1f)
        pass(100)
        val view = decor.getChildAt(1)
        val touch = MotionEvent.obtain(0, SystemClock.uptimeMillis(), MotionEvent.ACTION_DOWN, 300f, 200f, 0)
        assertFalse(view.dispatchTouchEvent(touch))
        touch.recycle()
        assertFalse(view.hasFocusable())
        overlay.end()
        assertFalse(overlay.running)
    }

    /** From the middle of the picture the sparks fly to every side, from the menu's camera into the screen. */
    @Test fun theMotesFanOutWhereThereIsRoom() {
        fun quarters(everywhere: Boolean) = ScreenshotEffect(everywhere).motes().map { (((it.angle + 2 * PI) % (2 * PI)) / (PI / 2)).toInt() }.toSet()
        assertEquals(setOf(0, 1, 2, 3), quarters(true))
        assertFalse("not up and to the right of the camera", 3 in quarters(false))
    }
}
