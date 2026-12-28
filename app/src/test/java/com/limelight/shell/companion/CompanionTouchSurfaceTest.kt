package com.limelight.shell.companion

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import com.limelight.shell.ui.LocalStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration
import kotlin.math.hypot
import kotlin.math.roundToInt

/** The touch surface as it is drawn: a finger lights the dots round it in the glow's colour, beyond the glow too, and lets them go again. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "+w472dp-h411dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CompanionTouchSurfaceTest {
    private object Still : TouchPad {
        override val deadline = TouchPad.NEVER
        override var haptics: TouchHaptics = NoTouchHaptics
        override fun down(time: Long, id: Long, x: Float, y: Float) = Unit
        override fun place(id: Long, x: Float, y: Float) = Unit
        override fun moved(time: Long, lifting: Boolean) = Unit
        override fun up(time: Long, id: Long) = Unit
        override fun expire(time: Long) = Unit
        override fun cancel() = Unit
    }

    @Before fun setUp() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    }

    @Test
    fun `a finger colours the dots beyond its glow and lets them go`() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        var unit = 0f
        activity.setContent {
            androidx.compose.runtime.CompositionLocalProvider(LocalCompanionFills provides CompanionPalette.fills(com.limelight.shell.ps.playStationColors(dark = true), com.limelight.shell.side.PlatformSide.PLAYSTATION)) { CompanionStage {
                unit = LocalStage.current.dpPerPx * activity.resources.displayMetrics.density
                TouchSurface(Still, SolidColor(Color.Black), Color.Blue, Modifier.fillMaxSize())
            } }
        }
        rest(200)
        val view = activity.window.decorView
        val width = view.width / unit
        val height = view.height / unit
        val (cx, cy) = width / 2f to height * .41f
        // A dot the glow does not reach any more, with colour enough to tell
        var dot = Triple(0f, 0f, 0f)
        TouchDots.lit(cx, cy, width, height) { x, y, shine -> if (hypot(x - cx, y - cy) > 200f && shine > dot.third) dot = Triple(x, y, shine) }
        assertTrue(dot.third > .15f)
        fun colour(): Int {
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
            return picture.getPixel((dot.first * unit).roundToInt(), (dot.second * unit).roundToInt())
        }
        fun blueness(pixel: Int) = android.graphics.Color.blue(pixel) - android.graphics.Color.red(pixel)

        val before = colour()
        val now = SystemClock.uptimeMillis()
        view.dispatchTouchEvent(MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, cx * unit, cy * unit, 0))
        rest(400)
        assertTrue("${Integer.toHexString(before)} to ${Integer.toHexString(colour())}", blueness(colour()) > blueness(before) + 20)
        view.dispatchTouchEvent(MotionEvent.obtain(now, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, cx * unit, cy * unit, 0))
        rest(3000)
        assertEquals(before, colour())
        controller.destroy()
    }

    private fun rest(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
}
