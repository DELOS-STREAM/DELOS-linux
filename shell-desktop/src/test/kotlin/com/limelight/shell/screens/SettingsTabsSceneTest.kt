package com.limelight.shell.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.limelight.shell.Screen
import com.limelight.shell.ShellScene
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.platform.ShellText
import com.limelight.shell.settings.Appearance
import com.limelight.shell.settings.SettingsLayout
import com.limelight.shell.settings.SettingsTab
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.ControllerGlyphs
import com.limelight.shell.ui.Glyph
import com.limelight.shell.ui.Hint
import com.limelight.shell.ui.HintBar
import com.limelight.shell.ui.InputKind
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.delosColors
import com.limelight.shell.ui.stagedRows
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** A change of a settings tab composes what is new and nothing else, and the focus follows it (docs/gui/PERFORMANCE.md, rule 27). */
class SettingsTabsSceneTest {
    private val home = java.nio.file.Files.createTempDirectory("tabs").toFile()
    private var scene: ImageComposeScene? = null
    private var time = 0L

    @AfterTest
    fun close() {
        scene?.close()
        ControllerGlyphs.preview(InputKind.TOUCH)
        home.deleteRecursively()
    }

    private fun show(width: Int = 100, height: Int = 100, content: @Composable () -> Unit) {
        scene = ImageComposeScene(width, height, Density(1f)) {
            CompositionLocalProvider(LocalContext provides Context(home, home, ShellText("en")), LocalDelosColors provides delosColors(Appearance(), null)) { content() }
        }
    }

    /** [count] frames; the last one's pixels. */
    private fun frames(count: Int): ByteArray {
        var image = scene!!.render(time)
        repeat(count) {
            image.close()
            time += 16_000_000
            image = scene!!.render(time)
        }
        return image.use { it.peekPixels()!!.buffer.bytes }
    }

    @Test
    fun `a row is composed once while the rows after it come in`() {
        val names = (0 until 20).map { "row$it" }
        val composed = HashMap<String, Int>()
        show {
            Column {
                val rows = PagedRows(names, { it }, emptyList(), null, false, { _, _ -> "" }, { "" })
                SettingsRows(rows, { it }, { null }, false, stagedRows("tab", names.size) { 0 }, { null }) { name, modifier ->
                    SideEffect { composed.merge(name, 1, Int::plus) }
                    Box(modifier.size(1.dp))
                }
            }
        }
        frames(4)
        assertFalse(names.last() in composed, "the rows come in one after the other")
        frames(40)
        assertEquals(names.associateWith { 1 }, composed)
    }

    @Test
    fun `another tab composes the screen when its content turns, not at the press`() {
        var selected by mutableStateOf(0)
        val shown = ArrayList<Int>()
        show {
            val turn = rememberSettingsTurn({ it }, 3) { SettingsView(selected, null) }
            val tab = turn.shown.tab
            SideEffect { shown += tab }
        }
        frames(2)
        assertEquals(listOf(0), shown)
        selected = 1
        frames(2)
        assertEquals(listOf(0), shown, "the old content is composed again on its way out")
        frames(60)
        assertEquals(listOf(0, 1), shown)
    }

    /** A row that can be adjusted puts its hint before the others. */
    @Test
    fun `a hint that moves along stands there at once`() {
        ControllerGlyphs.preview(InputKind.CONTROLLER)
        val search = Hint(Glyph.Y, "Search", pill = true)
        var hints by mutableStateOf(listOf(search, Hint(Glyph.B, "Back")))
        show(800, 100) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) { HintBar(hints, null) } }
        frames(60)
        hints = listOf(Hint(Glyph.X, "Adjust")) + hints
        val first = frames(2)
        assertContentEquals(frames(60), first)
    }

    private fun ShellScene.shoulder(code: Int) {
        keys.dispatch(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, code, 0))
        keys.dispatch(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, code, 0))
    }

    /** The tab of the row with the focus. */
    private fun ShellScene.focusedTab(): SettingsTab? = focusedRow()?.let { SettingsLayout.section(it)?.tab }

    @Test
    fun `the focus goes to the first row of the tab the shoulders lead to`() = ShellScene(Screen.Settings).use { scene ->
        val first = scene.focusedRow()
        assertEquals(SettingsTab.STREAM, scene.focusedTab())
        scene.shoulder(ShellKeys.KEYCODE_BUTTON_R1)
        scene.frames(60)
        assertEquals(SettingsTab.DISPLAY, scene.focusedTab())
        // Two presses before the next frame are two tabs
        scene.shoulder(ShellKeys.KEYCODE_BUTTON_L1)
        scene.shoulder(ShellKeys.KEYCODE_BUTTON_L1)
        scene.shoulder(ShellKeys.KEYCODE_BUTTON_R1)
        scene.frames(60)
        assertEquals(SettingsTab.STREAM, scene.shell.settings(PlatformSide.PC).tab)
        assertEquals(first, scene.focusedRow())
        // There and back while the old content still leaves
        scene.shoulder(ShellKeys.KEYCODE_BUTTON_R1)
        scene.frames(2)
        scene.shoulder(ShellKeys.KEYCODE_BUTTON_L1)
        scene.frames(60)
        assertEquals(first, scene.focusedRow())
    }
}
