package com.limelight.shell.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * [SideMenuLayer] lays its content out where its [SideMenuStyle] puts the panel: the floating box keeps its content
 * [SIDE_MENU_PADDING] inside a frame [SideMenuStyle.INSET] from the left and top edges.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class SideMenuLayerTest {
    /** Where the side menu's header lands, in stage pixels, on [stage]. */
    private fun headerAt(stage: StageMetrics, drag: (() -> Float)? = null): Offset {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        var at: Offset? = null
        activity.setContent {
            CompositionLocalProvider(LocalStage provides stage, LocalReducedMotion provides true, LocalDelosColors provides com.limelight.shell.ps.playStationColors(dark = true), LocalFeedback provides Feedback(activity)) {
                Box(Modifier.fillMaxSize()) {
                    SideMenuLayer(visible = true, haze = HazeState(), need = 0f, drag = drag,
                        header = { Box(Modifier.size(10.dp).onGloballyPositioned { at = it.positionInRoot() }) }) {
                        SideMenuScroll(rememberFocusedListNavigation(listOf("a"), allowUpExit = false)) { }
                    }
                }
            }
        }
        ShadowLooper.idleMainLooper()
        controller.destroy()
        val density = activity.resources.displayMetrics.density
        val position = requireNotNull(at) { "the header was never placed" }
        return Offset(position.x / density / stage.dpPerPx, position.y / density / stage.dpPerPx)
    }

    @Test fun aLargeStageFloatsTheBoxWithItsContentInsideTheGap() {
        val stage = StageMetrics(dpPerPx = 1f)
        val at = headerAt(stage)
        assertEquals(SideMenuStyle.INSET + SIDE_MENU_PADDING, at.x, 1f)
        assertEquals(SideMenuStyle.INSET + SIDE_MENU_PADDING, at.y, 1f)
    }

    @Test fun aDraggedBoxFollowsTheFingerByItsFramesRightEdge() {
        val stage = StageMetrics(dpPerPx = 1f)
        val frame = SideMenuStyle.frame(stage, need = 0f)
        // Half open: half the frame's right edge to the left of its place
        val at = headerAt(stage) { .5f }
        assertEquals(SideMenuStyle.INSET + SIDE_MENU_PADDING - frame.right / 2, at.x, 1f)
    }

    /** Too low for the header and its rows: the header scrolls with them, in the same place. */
    @Test fun aLowBoxKeepsItsHeaderAtTheTopOfTheRowsThatScroll() {
        val stage = StageMetrics(dpPerPx = .2f, stageHeight = 600f)
        assertTrue(SideMenuStyle.frame(stage, need = 0f).height < SideMenuStyle.HEADER_STANDS)
        val at = headerAt(stage)
        // A pixel of this tiny stage is five of its own
        assertEquals(SideMenuStyle.INSET + SIDE_MENU_PADDING, at.x, 3f)
    }
}
