package com.limelight.shell.screens

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntSize
import com.limelight.shell.BarItem
import com.limelight.shell.DockGeometry
import com.limelight.shell.LocalFocusTracker
import com.limelight.shell.icon
import com.limelight.shell.ui.Feedback
import com.limelight.shell.FocusTracker
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalFeedback
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.StageMetrics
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

/** The tutorial's stream lessons draw the stream menu's real dock: a tile added to the menu must not break them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TutorialDockTest {
    // Frames 16 ms apart: the default clock stands still, so the focused tile's endless pulse would never let the looper rest
    @Before fun setUp() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    }

    @Test fun theStreamLessonDrawsTheMenusDock() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        var size = IntSize.Zero
        activity.setContent {
            CompositionLocalProvider(LocalStage provides StageMetrics(dpPerPx = .2f), LocalReducedMotion provides true,
                LocalDelosColors provides com.limelight.shell.ps.playStationColors(dark = true), LocalFeedback provides Feedback(activity), LocalFocusTracker provides FocusTracker()) {
                Box(Modifier.fillMaxSize()) { LeaveDock(Modifier.onSizeChanged { size = it }) {} }
            }
        }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        controller.destroy()
        assertTrue("the dock was never laid out", size.width > 0 && size.height > 0)
    }

    @Test fun everyTileOfARowHasItsOwnPicture() {
        for (playStation in listOf(false, true)) {
            val icons = BarItem.entries.map { it.icon(playStation) }
            assertEquals(icons.size, icons.toSet().size)
        }
        assertEquals("the tutorial shows a controller's menu, without the touch tile", false, BarItem.TOUCH in DockGeometry.PC_ITEMS)
    }
}
