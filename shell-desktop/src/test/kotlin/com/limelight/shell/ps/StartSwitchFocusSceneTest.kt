package com.limelight.shell.ps

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.ShellText
import com.limelight.shell.settings.Appearance
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.side.SideSwitch
import com.limelight.shell.ui.Feedback
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalFeedback
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.LocalStatusBarEdges
import com.limelight.shell.ui.StatusBarEdges
import com.limelight.shell.ui.WindowControls
import com.limelight.shell.ui.delosColors
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The start screen's top, as on a Steam Deck in a window: a desktop window's buttons on the bar's line, the `PC | PlayStation` switch
 * between them and the content, a start circle under it. The D-pad never stops on the switch or on the window buttons (they draw no
 * ring), so Up, Left and Right from the circle keep the focus on it; a click still switches and still presses a window button.
 */
class StartSwitchFocusSceneTest {
    private val picks = ArrayList<PlatformSide>()
    private var windowClicks = 0
    private var circleFocused = false
    private var switchFocused = false
    private var windowFocused = false
    private val circle = FocusRequester()
    private lateinit var focus: FocusManager
    private val edges = StatusBarEdges()
    private val home = kotlin.io.path.createTempDirectory("startswitch").toFile()
    private val scene = ImageComposeScene(1920, 1080, Density(1f)) {
        CompositionLocalProvider(
            LocalContext provides Context(home, home, ShellText("en")), LocalDelosColors provides delosColors(Appearance(), null),
            LocalFeedback provides Feedback(), LocalStatusBarEdges provides edges,
            // Reduced motion: a tap runs at once, not after the squeeze lands in real time
            LocalReducedMotion provides true,
        ) {
            focus = LocalFocusManager.current
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.align(Alignment.TopEnd).onFocusChanged { windowFocused = it.hasFocus }) {
                    WindowControls(atStart = false) { Row { Box(Modifier.size(60.dp).clickable { windowClicks++ }) } }.Buttons()
                }
                Box(Modifier.onFocusChanged { switchFocused = it.hasFocus }) {
                    SideSwitch(PlatformSide.shown(playStation = true, xbox = false), PlatformSide.PC, onPick = { picks += it }, y = 22f)
                }
                Box(Modifier.offset(860.dp, 400.dp).size(200.dp).focusRequester(circle).onFocusChanged { circleFocused = it.isFocused }.focusable())
            }
        }
    }
    private var time = 0L

    @BeforeTest
    fun start() {
        frame()
        circle.requestFocus()
        frame()
        assertTrue(circleFocused)
    }

    @AfterTest
    fun close() {
        scene.close()
        home.deleteRecursively()
    }

    private fun frame() {
        time += 16
        scene.render(time * 1_000_000)
    }

    private fun click(at: Offset) {
        scene.sendPointerEvent(PointerEventType.Press, at, timeMillis = time)
        frame()
        scene.sendPointerEvent(PointerEventType.Release, at, timeMillis = time)
        repeat(30) { frame() }
    }

    @Test
    fun `the D-pad never stops on the switch or the window buttons and keeps the focus on the circle`() {
        for (direction in listOf(FocusDirection.Up, FocusDirection.Left, FocusDirection.Right, FocusDirection.Up)) {
            focus.moveFocus(direction)
            frame()
            assertTrue(circleFocused, "focus lost after $direction")
            assertFalse(switchFocused, "the switch took the focus after $direction")
            assertFalse(windowFocused, "a window button took the focus after $direction")
        }
    }

    @Test
    fun `a click still switches and still presses a window button`() {
        val tabs = edges.onBar.values.sortedBy { it.left }
        assertEquals(2, tabs.size)
        click(tabs[1].center)
        click(tabs[0].center)
        assertEquals(listOf(PlatformSide.PLAYSTATION, PlatformSide.PC), picks)
        click(Offset(1890f, 30f))
        assertEquals(1, windowClicks)
        assertFalse(switchFocused)
    }
}
