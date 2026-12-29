// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Density
import com.limelight.DelosStreamActivity
import com.limelight.desktop.nativeapi.NativeMoonlightCore
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.ps.PsConnection
import com.limelight.shell.BarItem
import com.limelight.shell.DockGeometry
import com.limelight.shell.StreamMenu
import com.limelight.shell.StreamResult
import com.limelight.shell.StreamResultKind
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Intent
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.PreferenceManager
import com.limelight.shell.platform.ShellText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing
import org.junit.Assume.assumeTrue
import java.awt.EventQueue
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The PC's Remote Input as a stream of the desktop: no picture, nothing that waits for one, and its own menu and message. */
class InputOnlyStreamTest {
    // PreferenceConfiguration reads MoonBridge, whose class is lost for every later test when it is used before its library is there
    init { com.limelight.desktop.nativeapi.NativeMoonlightCore.load() }

    private fun withApp(test: (Context, CopyOnWriteArrayList<Intent>) -> Unit) {
        assumeTrue(System.getProperty("os.name") == "Linux")
        assertTrue(NativeMoonlightCore.load())
        val root: File = Files.createTempDirectory("delos-input-only").toFile()
        try {
            val app = Context(root, root, ShellText("en"))
            val started = CopyOnWriteArrayList<Intent>()
            app.activityStarter = { started += it }
            test(app, started)
        } finally {
            root.deleteRecursively()
        }
    }

    private fun intent(app: Context, uuid: String) = Intent().setClassName(app, DelosStreamActivity::class.java.name)
        .putExtra(DelosStreamActivity.EXTRA_APP_NAME, "Remote Input")
        .putExtra(DelosStreamActivity.EXTRA_APP_UUID, uuid)

    private fun settle() = repeat(3) { EventQueue.invokeAndWait {} }

    @Test fun theUuidMakesAPcStreamInputOnly() = withApp { app, _ ->
        for (uuid in listOf(APOLLO, VIBEPOLLO)) for (written in listOf(uuid.uppercase(), uuid.lowercase())) {
            assertTrue(NativeStream(app, intent(app, written)) {}.isInputOnly, written)
        }
        assertFalse(NativeStream(app, intent(app, GAME)) {}.isInputOnly)
        assertFalse(NativeStream(app, intent(app, APOLLO).putExtra(PsConnection.EXTRA_CONSOLE, "console")) {}.isInputOnly)
    }

    @Test fun whatNeedsAPictureIsOffForThisStreamOnly() = withApp { app, _ ->
        PreferenceManager.getDefaultSharedPreferences(app).edit()
            .putBoolean("checkbox_enable_hdr", true).putBoolean("checkbox_enable_perf_overlay", true)
            .putBoolean("checkbox_use_virtual_display", true).apply()
        fun on(config: PreferenceConfiguration) = listOf(config.enableHdr, config.enablePerfOverlay, NativeStream.streamRequest(config, 0).virtualDisplay)
        val remote = NativeStream(app, intent(app, VIBEPOLLO)) {}
        assertEquals(listOf(false, false, false), on(remote.prefConfig))
        assertFalse(remote.surfaceController.isUpscalerAvailable || remote.surfaceController.isFrameGenAvailable)
        assertEquals(listOf(true, true, true), on(NativeStream(app, intent(app, GAME)) {}.prefConfig))
    }

    @Test fun noPictureNeverEndsItButALostConnectionDoes() = withApp { app, started ->
        val ended = AtomicInteger()
        val stream = NativeStream(app, intent(app, APOLLO), noFrameMs = 100, portsBlocked = { false }) { ended.incrementAndGet() }
        stream.onConnectionStarted()
        Thread.sleep(600)
        settle()
        assertTrue(started.isEmpty(), "the missing picture ended the stream")
        assertEquals(0, ended.get())
        stream.onConnectionTerminated(-1)
        settle()
        assertEquals(StreamResultKind.CONNECTION_LOST, StreamResult.take(started.single())?.kind)
        assertEquals(1, ended.get())
    }

    @Test fun theMenuHasNoPictureTilesAndNoQuit() = withApp { app, _ ->
        fun tiles(uuid: String): List<BarItem> {
            val menu = StreamMenu(NativeStream(app, intent(app, uuid)) {})
            val host = menu.companionMenu()
            assertEquals(uuid == APOLLO, host.inputOnly)
            if (host.inputOnly) assertFalse(host.zoomAvailable || host.ambientAvailable || host.allowChangeMouseMode)
            return DockGeometry.items(host.playStation, host.upscalerAvailable, host.frameGenAvailable, host.touchControlsAvailable, host.inputOnly)
                .also { EventQueue.invokeAndWait { menu.release() } }
        }
        assertEquals(listOf(BarItem.RESUME, BarItem.KEYBOARD, BarItem.MORE, BarItem.DISCONNECT), tiles(APOLLO))
        assertTrue(BarItem.QUIT in tiles(GAME) && BarItem.OVERLAY in tiles(GAME))
    }

    /** The message comes once the loader is gone, is drawn over black, and lets the pointer through to the stream. */
    @Test fun theMessageStandsInPlaceOfThePictureAndTakesNoPointer() = withApp { app, _ ->
        val stream = NativeStream(app, intent(app, APOLLO)) {}
        assertFalse(stream.showsInputOnly)
        stream.onConnectionStarted()
        EventQueue.invokeAndWait { stream.onStreamLoaderGone() }
        assertTrue(stream.showsInputOnly)
        val presses = AtomicInteger()
        lateinit var scene: ImageComposeScene
        EventQueue.invokeAndWait {
            scene = ImageComposeScene(1280, 800, Density(1f), Dispatchers.Swing) {
                CompositionLocalProvider(LocalContext provides app) {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxSize().pointerInput(Unit) {
                            awaitPointerEventScope { while (true) if (awaitPointerEvent().type == PointerEventType.Press) presses.incrementAndGet() }
                        })
                        InputOnlyLayer(stream)
                    }
                }
            }
        }
        var lit = 0
        for (frame in 0..90) {
            EventQueue.invokeAndWait {
                scene.render(frame * 16_000_000L).use { image ->
                    if (frame == 90) org.jetbrains.skia.Bitmap().use { bitmap ->
                        bitmap.allocN32Pixels(1280, 800)
                        image.readPixels(bitmap)
                        for (y in 0 until 800 step 2) for (x in 0 until 1280 step 2) if (bitmap.getColor(x, y) and 0xFFFFFF != 0) lit++
                    }
                }
            }
            Thread.sleep(4)
        }
        EventQueue.invokeAndWait {
            scene.sendPointerEvent(PointerEventType.Press, Offset(640f, 400f))
            scene.close()
        }
        assertTrue(lit > 500, "the message is drawn: $lit")
        assertEquals(1, presses.get())
        EventQueue.invokeAndWait { stream.finish() }
    }

    private companion object {
        const val APOLLO = "8CB5C136-DA67-4F99-B4A1-F9CD35005CF4"
        const val VIBEPOLLO = "9a1c5a25-58fe-40e0-b9aa-7d3f00000006"
        const val GAME = "11111111-2222-3333-4444-555555555555"
    }
}
