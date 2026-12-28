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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * [SideMenuLayer] lays its content out where its [SideMenuStyle] puts the panel: the floating box keeps its content
 * [SIDE_MENU_PADDING] inside a frame [SideMenuStyle.BOX_INSET] from the left and top edges; the edge panel starts its content at the
 * padding from the left edge, under the status bar's content area.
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
                    SideMenuLayer(visible = true, haze = HazeState(), need = 0f, backdrop = HazeState(), drag = drag,
                        header = { Box(Modifier.size(10.dp).onGloballyPositioned { at = it.positionInRoot() }) }) { }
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
        assertEquals(SideMenuStyle.BOX, SideMenuStyle.of(tv = false, stage = stage))
        val at = headerAt(stage)
        assertEquals(SideMenuStyle.BOX_INSET + SIDE_MENU_PADDING, at.x, 1f)
        assertEquals(SideMenuStyle.BOX_INSET + SIDE_MENU_PADDING, at.y, 1f)
    }

    @Test fun aDraggedBoxFollowsTheFingerByItsFramesRightEdge() {
        val stage = StageMetrics(dpPerPx = 1f)
        val frame = SideMenuStyle.BOX.frame(stage, need = 0f)
        // Half open: half the frame's right edge to the left of its place
        val at = headerAt(stage) { .5f }
        assertEquals(SideMenuStyle.BOX_INSET + SIDE_MENU_PADDING - frame.right / 2, at.x, 1f)
    }

    @Test fun aPhoneKeepsTheEdgePanelWithItsContentAtThePaddingFromTheEdge() {
        // A phone in landscape: its shorter side well under 600 dp
        val stage = StageMetrics(dpPerPx = .2f)
        assertEquals(SideMenuStyle.EDGE, SideMenuStyle.of(tv = false, stage = stage))
        val at = headerAt(stage)
        assertEquals(SIDE_MENU_PADDING, at.x, 1f)
        assertEquals(stage.contentArea(ScreenHeader.EDGE, ScreenFooter.EDGE).top, at.y, 1f)
    }
}
