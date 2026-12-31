package com.limelight.shell.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.unit.Density
import com.limelight.shell.FocusTracker
import com.limelight.shell.LocalFocusTracker
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.ShellText
import com.limelight.shell.settings.Appearance
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Holding a settings row opens its menu ([SettingRow]'s `more`), and lets nothing under the finger act as well. */
@OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
class RowHoldTest {
    private val home = kotlin.io.path.createTempDirectory("rowhold").toFile()
    private val opened = ArrayList<RowPopup>()
    private val changes = ArrayList<Any>()
    private lateinit var scene: ImageComposeScene
    private var time = 0L

    private fun row(value: RowValue) {
        scene = ImageComposeScene(WIDTH, 200, Density(1f)) {
            CompositionLocalProvider(
                LocalContext provides Context(home, home, ShellText("en")), LocalDelosColors provides delosColors(Appearance(), null), LocalFocusTracker provides FocusTracker(),
                LocalFeedback provides Feedback().apply { soundsEnabled = false; hapticsEnabled = false }, LocalStage provides StageMetrics(dpPerPx = 1f), LocalReducedMotion provides true,
                LocalRowPicker provides { opened += it },
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    SettingRow(Symbols.TUNE, "Row", value, more = { RowMore("Use it also for", null, listOf(RowPlace("PlayStation", "Now off", false) {})) })
                }
            }
        }
        frame()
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

    private fun touch(type: PointerEventType, x: Float) {
        scene.sendPointerEvent(type, listOf(ComposeScenePointer(PointerId(1), Offset(x, 100f), type != PointerEventType.Release, PointerType.Touch)), timeMillis = time)
        frame()
    }

    /** A finger rests at [x] for longer than a long press takes. */
    private fun hold(x: Float) {
        touch(PointerEventType.Press, x)
        Thread.sleep(900)
        frame()
    }

    @Test
    fun `holding the switch opens the menu and switches nothing`() {
        row(RowValue.Toggle(true) { changes += it })
        hold(SWITCH)
        assertEquals(1, opened.size)
        touch(PointerEventType.Release, SWITCH)
        assertEquals(emptyList<Any>(), changes)
    }

    @Test
    fun `a tap on the switch still switches`() {
        row(RowValue.Toggle(true) { changes += it })
        touch(PointerEventType.Press, SWITCH)
        touch(PointerEventType.Release, SWITCH)
        assertEquals(listOf<Any>(false), changes)
        assertEquals(0, opened.size)
    }

    @Test
    fun `holding a choice's arrow opens the menu and steps nothing`() {
        row(RowValue.Choice("One", { changes += it }, options = listOf("One", "Two"), selected = 0, onPick = { changes += it }))
        hold(ARROW)
        assertEquals(1, opened.size)
        touch(PointerEventType.Release, ARROW)
        assertEquals(emptyList<Any>(), changes)
    }

    @Test
    fun `a finger that rests on a slider's track before it drags keeps the slider`() {
        row(RowValue.Slider(50, 0, 100, 1, " %") { changes += it })
        hold(TRACK)
        for (step in 1..5) touch(PointerEventType.Move, TRACK + 20f * step)
        touch(PointerEventType.Release, TRACK + 100f)
        assertEquals(0, opened.size)
        assertEquals(1, changes.size)
    }

    @Test
    fun `holding the row itself opens the menu once`() {
        for (value in listOf(RowValue.Toggle(true) { changes += it }, RowValue.Slider(50, 0, 100, 1, " %") { changes += it })) {
            opened.clear()
            row(value)
            hold(NAME)
            touch(PointerEventType.Release, NAME)
            assertEquals(1, opened.size)
            assertTrue(changes.isEmpty())
        }
    }

    private companion object {
        const val WIDTH = 1200
        const val NAME = 160f
        const val SWITCH = 1130f
        const val ARROW = 1155f
        const val TRACK = 900f
    }
}
