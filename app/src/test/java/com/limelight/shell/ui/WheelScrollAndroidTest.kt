package com.limelight.shell.ui

import android.app.Application
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * [smoothWheelScrolling] on Android, fed real `ACTION_SCROLL` events: a mouse's wheel notch glides the list one wheel line on the spring; a touchpad's scroll, a high-resolution wheel's fraction and a Ctrl scroll stay the platform's.
 */
@RunWith(RobolectricTestRunner::class)
// Its own SDK, so its own Robolectric sandbox: Compose's UI dispatcher is a static that a second Compose test in one sandbox finds
// stale (its frames never come), which broke PsInternetIndicatorTest or this one, whichever ran second
@Config(sdk = [35], application = Application::class)
class WheelScrollAndroidTest {
    private val page = ScrollState(0)
    private lateinit var controller: org.robolectric.android.controller.ActivityController<ComponentActivity>
    private lateinit var activity: ComponentActivity

    @Before fun setUp() {
        WheelScroller.reset()
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        activity = controller.get()
        activity.setContent {
            Column(Modifier.fillMaxSize().smoothWheelScrolling(page).verticalScroll(page)) { Box(Modifier.height(5000.dp)) }
        }
        ShadowLooper.idleMainLooper()
    }

    @After fun tearDown() {
        controller.destroy()
        WheelScroller.reset()
    }

    private fun scroll(vertical: Float, source: Int = InputDevice.SOURCE_MOUSE, meta: Int = 0) {
        val properties = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE }
        val coords = MotionEvent.PointerCoords().apply { x = 50f; y = 50f; setAxisValue(MotionEvent.AXIS_VSCROLL, vertical) }
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, MotionEvent.ACTION_SCROLL, 1, arrayOf(properties), arrayOf(coords), meta, 0, 1f, 1f, 0, 0, source, 0)
        activity.window.decorView.dispatchGenericMotionEvent(event)
        event.recycle()
    }

    /**
     * One test for every case: only the first Compose test of a Robolectric sandbox gets Compose's frames (see the class's
     * configuration), and the glide runs on them.
     */
    @Test fun onlyAMouseWheelsWholeNotchIsOurs() {
        // A wheel turned towards the user (AXIS_VSCROLL -1): ours, and the list glides on by one wheel line
        scroll(-1f)
        assertNotNull(WheelScroller.claimed)
        repeat(120) { ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS) }
        assertEquals(Motion.WHEEL_LINE.toFloat(), page.value.toFloat(), 1f)
        WheelScroller.reset()
        // A touchpad's scroll stays the platform's
        scroll(-1f, source = InputDevice.SOURCE_MOUSE or InputDevice.SOURCE_TOUCHPAD)
        assertNull(WheelScroller.claimed)
        // So does a Ctrl scroll
        scroll(-1f, meta = android.view.KeyEvent.META_CTRL_ON)
        assertNull(WheelScroller.claimed)
        // A fraction of a notch (a high-resolution wheel, a precise touchpad), and within the touchpad hold a whole notch after it
        scroll(-.25f)
        assertNull(WheelScroller.claimed)
        scroll(-1f)
        assertNull(WheelScroller.claimed)
    }
}
