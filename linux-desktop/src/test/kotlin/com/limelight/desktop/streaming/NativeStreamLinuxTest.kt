// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import com.limelight.DelosStreamActivity
import com.limelight.binding.video.LatencyStages
import com.limelight.desktop.nativeapi.FfmpegVideoRenderer
import com.limelight.desktop.nativeapi.NativeConnectionListener
import com.limelight.desktop.nativeapi.NativeMoonlightConnection
import com.limelight.desktop.nativeapi.NativeMoonlightCore
import com.limelight.desktop.nativeapi.NativeVideoFrames
import com.limelight.desktop.nativeapi.VideoPath
import com.limelight.desktop.protocol.LinuxGameStreamTransport
import com.limelight.desktop.protocol.LinuxPendingSession
import com.limelight.desktop.protocol.LinuxStreamRequest
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.StreamResult
import com.limelight.shell.StreamResultKind
import com.limelight.shell.StreamStops
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Intent
import com.limelight.shell.platform.ShellText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Surface
import org.junit.Assume.assumeTrue
import java.awt.EventQueue
import java.nio.file.Files
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.LockSupport
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The in-process engine's stream on Linux: its single end, and its video path from decoder to the window's drawing. */
class NativeStreamLinuxTest {
    private fun linux() {
        assumeTrue(System.getProperty("os.name") == "Linux")
        assertTrue(NativeMoonlightCore.load())
    }

    @Test fun aStreamEndsOnceWithTheFirstOutcome() {
        linux()
        val root = Files.createTempDirectory("delos-native-stream").toFile()
        try {
            val app = Context(root, root, ShellText("en"))
            val started = CopyOnWriteArrayList<Intent>()
            app.activityStarter = { started += it }
            val intent = Intent().setClassName(app, DelosStreamActivity::class.java.name)
                .putExtra(DelosStreamActivity.EXTRA_PC_UUID, "0E4A6D1C-2A3B-4C5D-8E9F-A0B1C2D3E4F5")
                .putExtra(DelosStreamActivity.EXTRA_PC_NAME, "Lees-Pc")
                .putExtra(DelosStreamActivity.EXTRA_APP_ID, 881448767)
                .putExtra(DelosStreamActivity.EXTRA_APP_NAME, "Desktop")
            val ended = AtomicInteger()
            val stream = NativeStream(app, intent, portsBlocked = { false }) { ended.incrementAndGet() }
            // The PC closes the game, then the same connection's late failures arrive
            stream.onConnectionTerminated(MoonBridge.ML_ERROR_GRACEFUL_TERMINATION)
            stream.onConnectionTerminated(-1)
            stream.onStageFailed(3, -1)
            repeat(3) { EventQueue.invokeAndWait {} }
            assertTrue(stream.isFinishing)
            assertEquals(1, ended.get(), "the host is told once that the stream is over")
            assertEquals(1, started.size, "the shell gets one result")
            assertEquals(StreamResultKind.HOST_CLOSED, StreamResult.take(started.single())?.kind)
        } finally {
            root.deleteRecursively()
        }
    }

    /** Keys and mouse buttons the PC holds are let go once the stream menu takes the input, not when it closes again. */
    @Test fun theMenuTakingTheInputLetsGoOfHeldKeysAndButtons() {
        linux()
        val root = Files.createTempDirectory("delos-native-menu-input").toFile()
        try {
            val app = Context(root, root, ShellText("en"))
            val stream = NativeStream(app, Intent().setClassName(app, DelosStreamActivity::class.java.name)) {}
            val releases = AtomicInteger()
            val input = StreamInput(stream) { releases.incrementAndGet() }
            EventQueue.invokeAndWait { input.menuChanged(false) }
            assertEquals(0, releases.get(), "the menu's initial closed state releases nothing")
            EventQueue.invokeAndWait { input.menuChanged(true) }
            assertEquals(1, releases.get())
            EventQueue.invokeAndWait { input.menuChanged(false) }
            assertEquals(1, releases.get())
        } finally {
            root.deleteRecursively()
        }
    }

    /** A window in the background lets go of what the PC holds and its pads stop driving the PC until it has the focus again. */
    @Test fun anUnfocusedWindowsPadsRestUntilItHasTheFocusAgain() {
        linux()
        val root = Files.createTempDirectory("delos-native-focus").toFile()
        try {
            val app = Context(root, root, ShellText("en"))
            val stream = NativeStream(app, Intent().setClassName(app, DelosStreamActivity::class.java.name)) {}
            val releases = AtomicInteger()
            val input = StreamInput(stream) { releases.incrementAndGet() }
            assertFalse(input.padsHeld)
            EventQueue.invokeAndWait { input.focusChanged(false) }
            assertTrue(input.padsHeld)
            assertEquals(1, releases.get())
            EventQueue.invokeAndWait { input.focusChanged(true) }
            assertFalse(input.padsHeld)
            assertEquals(1, releases.get())
        } finally {
            root.deleteRecursively()
        }
    }

    /** A console's stream keeps its zoom in the console's settings, where the next one reads it; the PC's stay the PC's. */
    @Test fun aConsolesZoomIsKeptWithTheConsole() {
        linux()
        val root = Files.createTempDirectory("delos-native-zoom").toFile()
        try {
            val app = Context(root, root, ShellText("en"))
            app.activityStarter = {}
            fun stream() = NativeStream(app, Intent().setClassName(app, DelosStreamActivity::class.java.name)
                .putExtra(com.limelight.ps.PsConnection.EXTRA_CONSOLE, "console"), portsBlocked = { false }) {}
            com.limelight.ps.PsPrefs.forConsole(app, "console").edit().putBoolean("checkbox_remember_zoom_pan", true).commit()
            val first = stream()
            first.panZoom.restore(2f, -100f, -50f)
            first.onConnectionTerminated(MoonBridge.ML_ERROR_GRACEFUL_TERMINATION)
            repeat(3) { EventQueue.invokeAndWait {} }
            assertEquals(2f, stream().panZoom.scale)
            val pc = com.limelight.shell.platform.PreferenceManager.getDefaultSharedPreferences(app)
            assertFalse(pc.contains("number_zoom_scale"))
        } finally {
            root.deleteRecursively()
        }
    }

    /** Whatever takes the input away, the touch controls let go: a latched button would stay down in the game. */
    @Test fun aLostWindowAndTheMenuLetGoOfTheTouchControls() {
        linux()
        val root = Files.createTempDirectory("delos-native-controls").toFile()
        try {
            val app = Context(root, root, ShellText("en"))
            val stream = NativeStream(app, Intent().setClassName(app, DelosStreamActivity::class.java.name)) {}
            var stick = 0
            EventQueue.invokeAndWait {
                val controls = com.limelight.binding.input.geranos.GeranosControls({ _, _, leftY, _, _, _, _ -> stick = leftY }, app,
                    com.limelight.binding.input.geranos.GeranosSettings(), com.limelight.shell.side.PlatformSide.PC, 75, null)
                controls.layOut(1280, 800, 8.4f)
                controls.show()
                val here = NativeStream::class.java.getDeclaredField("touchControlsHere\$delegate").apply { isAccessible = true }.get(stream).let { (it as Lazy<*>).value }!!
                @Suppress("UNCHECKED_CAST")
                (here.javaClass.getDeclaredField("controls\$delegate").apply { isAccessible = true }.get(here) as
                    androidx.compose.runtime.MutableState<com.limelight.binding.input.geranos.GeranosControls?>).value = controls
                val input = StreamInput(stream) {}
                for ((away, back) in listOf<Pair<() -> Unit, () -> Unit>>({ input.focusChanged(false) } to { input.focusChanged(true) }, { input.menuChanged(true) } to { input.menuChanged(false) })) {
                    controls.down(1, 170f, 630f)
                    controls.move(1, 170f, 560f)
                    assertTrue(stick > 0, "the stick is up")
                    away()
                    assertEquals(0, stick, "and at rest")
                    controls.up(1)
                    back()
                }
                controls.hide()
            }
        } finally {
            root.deleteRecursively()
        }
    }

    /** A picture that was decoded but never drawn is none: a still desktop sends no other, and the tunnel would fly without end. */
    @Test fun aPictureThatCannotBeDrawnFailsToStart() {
        linux()
        val root = Files.createTempDirectory("delos-native-not-drawn").toFile()
        try {
            val app = Context(root, root, ShellText("en"))
            val started = CopyOnWriteArrayList<Intent>()
            app.activityStarter = { started += it }
            val stream = NativeStream(app, Intent().setClassName(app, DelosStreamActivity::class.java.name), noFrameMs = 200) {}
            stream.renderer.setupVideo(NativeMoonlightConnection.VIDEO_FORMAT_H264, 64, 36, 60)
            stream.renderer.startVideo()
            stream.onConnectionStarted()
            assertTrue(stream.renderer.onGpuFramePresented(0, 1L, 64, 36, 1, 0L))
            assertEquals(1L, stream.renderer.renderCounters().delivered)
            val deadline = System.nanoTime() + 5_000_000_000L
            while (started.isEmpty() && System.nanoTime() < deadline) {
                Thread.sleep(20)
                EventQueue.invokeAndWait {}
            }
            assertEquals(StreamResultKind.FAILED_TO_START, StreamResult.take(started.single())?.kind)
        } finally {
            root.deleteRecursively()
        }
    }

    /** Steam's menu or another workspace in front for longer than the limit: the stream is well and stays; once in front again it has its time. */
    @Test fun aWindowThatCannotDrawEndsNoStream() {
        linux()
        val root = Files.createTempDirectory("delos-native-behind").toFile()
        try {
            val app = Context(root, root, ShellText("en"))
            val started = CopyOnWriteArrayList<Intent>()
            app.activityStarter = { started += it }
            var seen = false
            val stream = NativeStream(app, Intent().setClassName(app, DelosStreamActivity::class.java.name), noFrameMs = 200, windowSeen = { seen }) {}
            stream.renderer.setupVideo(NativeMoonlightConnection.VIDEO_FORMAT_H264, 64, 36, 60)
            stream.renderer.startVideo()
            assertTrue(stream.renderer.onGpuFramePresented(0, 1L, 64, 36, 1, 0L))
            stream.onConnectionStarted()
            Thread.sleep(1_000)
            EventQueue.invokeAndWait {}
            assertTrue(started.isEmpty() && !stream.isFinishing, "behind another window it goes on")
            EventQueue.invokeAndWait { seen = true }
            val deadline = System.nanoTime() + 5_000_000_000L
            while (started.isEmpty() && System.nanoTime() < deadline) {
                Thread.sleep(20)
                EventQueue.invokeAndWait {}
            }
            assertEquals(StreamResultKind.FAILED_TO_START, StreamResult.take(started.single())?.kind)
        } finally {
            root.deleteRecursively()
        }
    }

    /** The setting turns the swipe off for a player with a gamepad; one with only touch has no other way to the menu on Linux. */
    @Test fun theSwipeTurnedOffStillOpensTheMenuWithoutAGamepad() {
        linux()
        val root = Files.createTempDirectory("delos-native-swipe").toFile()
        val pad = com.limelight.shell.platform.InputDevice(4711, "Pad", com.limelight.shell.platform.InputDevice.SOURCE_GAMEPAD)
        try {
            val app = Context(root, root, ShellText("en"))
            val settings = com.limelight.shell.data.ProfileStore.currentSettings(app)
            for ((on, connected, opens) in listOf(Triple(true, true, true), Triple(true, false, true), Triple(false, true, false), Triple(false, false, true))) {
                settings.edit().putBoolean(com.limelight.shell.settings.StreamMenuSettings.KEY_SWIPE, on).commit()
                // As in the app, each start reads the settings anew
                val stream = NativeStream(app, Intent().setClassName(app, DelosStreamActivity::class.java.name)) {}
                if (connected) com.limelight.shell.platform.InputDevice.add(pad) else com.limelight.shell.platform.InputDevice.remove(pad.id)
                EventQueue.invokeAndWait {
                    val input = StreamInput(stream) {}
                    fun touch(kind: StreamTouchSwipe.Kind, y: Float, fingers: Int = 1) = input.touch(kind, fingers, 400f, y, 800, 1f)
                    touch(StreamTouchSwipe.Kind.PRESS, 700f)
                    // A gamepad that comes or goes in the middle of it changes nothing
                    if (connected) com.limelight.shell.platform.InputDevice.remove(pad.id) else com.limelight.shell.platform.InputDevice.add(pad)
                    assertEquals(opens, touch(StreamTouchSwipe.Kind.MOVE, 500f), "setting $on, gamepad $connected")
                    assertEquals(opens, touch(StreamTouchSwipe.Kind.RELEASE, 500f, 0), "and its end, setting $on, gamepad $connected")
                }
            }
        } finally {
            com.limelight.shell.platform.InputDevice.remove(pad.id)
            root.deleteRecursively()
        }
    }

    /**
     * The stream menu in the HDR stream window's interface (DELOS-STREAM/DELOS-linux#7): the stream's overlays composed off screen as
     * [HdrOverlayScene] composes them show nothing until the menu opens, then the menu, drawn over most of the picture.
     */
    @Test fun theStreamMenuIsDrawnInTheOffScreenInterfaceOfTheHdrWindow() {
        linux()
        val root = Files.createTempDirectory("delos-native-hdr-menu").toFile()
        try {
            val app = Context(root, root, ShellText("en"))
            val stream = NativeStream(app, Intent().setClassName(app, DelosStreamActivity::class.java.name)) {}
            val menu = com.limelight.shell.StreamMenu(stream)
            lateinit var scene: ImageComposeScene
            EventQueue.invokeAndWait {
                scene = ImageComposeScene(640, 400, androidx.compose.ui.unit.Density(1f), Dispatchers.Swing) {
                    androidx.compose.runtime.CompositionLocalProvider(com.limelight.shell.platform.LocalContext provides app) { stream.Overlays() }
                }
            }
            // The share of the picture the interface covers (not transparent), on a grid
            fun covered(atNanos: Long): Float {
                var lit = 0
                EventQueue.invokeAndWait {
                    scene.render(atNanos).use { image ->
                        org.jetbrains.skia.Bitmap().use { bitmap ->
                            bitmap.allocN32Pixels(640, 400)
                            image.readPixels(bitmap)
                            for (y in 0 until 400 step 10) for (x in 0 until 640 step 10) {
                                if (org.jetbrains.skia.Color.getA(bitmap.getColor(x, y)) > 0) lit++
                            }
                        }
                    }
                }
                return lit / (64f * 40f)
            }
            assertEquals(0f, covered(0), "no interface before the menu opens")
            EventQueue.invokeAndWait { menu.show() }
            var share = 0f
            for (frame in 1..90) {
                Thread.sleep(16)
                share = covered(frame * 16_000_000L)
            }
            assertTrue(menu.isOpen)
            assertTrue(share > 0.5f, "the open menu covers the picture: $share")
            EventQueue.invokeAndWait {
                menu.release()
                scene.close()
            }
        } finally {
            root.deleteRecursively()
        }
    }

    /** DELOS going to the background parks a console stream (its session kept, the stream ended once); a PC stream goes on (#121). */
    @Test fun goingToTheBackgroundEndsAConsoleStreamButNotAPcStream() {
        linux()
        val root = Files.createTempDirectory("delos-native-park").toFile()
        try {
            val app = Context(root, root, ShellText("en"))
            val pcEnded = AtomicInteger()
            val pc = NativeStream(app, Intent().setClassName(app, DelosStreamActivity::class.java.name)) { pcEnded.incrementAndGet() }
            val consoleEnded = AtomicInteger()
            val console = NativeStream(app, Intent().setClassName(app, DelosStreamActivity::class.java.name)
                .putExtra(com.limelight.ps.PsConnection.EXTRA_CONSOLE, "console")) { consoleEnded.incrementAndGet() }
            EventQueue.invokeAndWait { pc.park(); console.park(); console.park() }
            repeat(3) { EventQueue.invokeAndWait {} }
            assertFalse(pc.isFinishing)
            assertEquals(0, pcEnded.get())
            assertTrue(console.isFinishing)
            assertEquals(1, consoleEnded.get())
            EventQueue.invokeAndWait { pc.finish() }
            StreamStops.awaitIdle { true }
        } finally {
            root.deleteRecursively()
        }
    }

    /** Disconnect chosen, and the window minimised before the exit portal has played: the console session ends, it is not kept (#121). */
    @Test fun aConsoleStreamThePlayerLeavesIsNotKeptInTheBackground() {
        linux()
        val root = Files.createTempDirectory("delos-native-leave").toFile()
        try {
            val app = Context(root, root, ShellText("en"))
            fun keptInTheBackground(leaving: Boolean): Boolean {
                var kept = false
                val session = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader,
                    arrayOf(com.limelight.console.ConsoleConnection::class.java)) { _, method, args ->
                    if (method.name == "setParkOnStop") kept = args[0] as Boolean
                    when (method.returnType) {
                        java.lang.Boolean.TYPE -> false
                        Integer.TYPE -> 0
                        else -> null
                    }
                } as com.limelight.console.ConsoleConnection
                val stream = NativeStream(app, Intent().setClassName(app, DelosStreamActivity::class.java.name)
                    .putExtra(com.limelight.ps.PsConnection.EXTRA_CONSOLE, "console")) {}
                NativeStream::class.java.getDeclaredField("console").apply { isAccessible = true }.set(stream, session)
                EventQueue.invokeAndWait {
                    if (leaving) stream.playerLeaves(quit = false)
                    stream.park()
                }
                StreamStops.awaitIdle { true }
                return kept
            }
            assertTrue(keptInTheBackground(leaving = false))
            assertFalse(keptInTheBackground(leaving = true))
        } finally {
            root.deleteRecursively()
        }
    }

    /** Quit game chosen: it counts at once, so DELOS closing before the exit portal has played quits the game on the PC too. */
    @Test fun quitGameCountsBeforeThePortalHasPlayed() {
        linux()
        val root = Files.createTempDirectory("delos-native-quit").toFile()
        try {
            val stream = NativeStream(Context(root, root, ShellText("en")), Intent()) {}
            EventQueue.invokeAndWait { stream.playerLeaves(quit = true) }
            assertTrue(com.limelight.shell.StreamExit.quitting)
            EventQueue.invokeAndWait { stream.finish() }
            StreamStops.awaitIdle { true }
            assertFalse(com.limelight.shell.StreamExit.quitting)
        } finally {
            root.deleteRecursively()
        }
    }

    /** Closing DELOS during a stream ends it as Android's onStop does, once, and the exit waits for the stop (DELOS-STREAM/DELOS-linux#8, M1). */
    @Test fun closingDelosEndsTheRunningStream() {
        linux()
        val root = Files.createTempDirectory("delos-native-exit").toFile()
        try {
            val app = Context(root, root, ShellText("en"))
            val ended = AtomicInteger()
            val stream = NativeStream(app, Intent().setClassName(app, DelosStreamActivity::class.java.name)) { ended.incrementAndGet() }
            com.limelight.shell.StreamSession.instance = stream
            // The process is terminated (a shutdown hook's thread), then the window closes too
            var stopped = false
            thread { stopped = com.limelight.desktop.LinuxStreams.endForExit(2_000) }.join()
            EventQueue.invokeAndWait { com.limelight.desktop.LinuxStreams.endForExit(2_000) }
            repeat(3) { EventQueue.invokeAndWait {} }
            assertTrue(stopped)
            assertTrue(stream.isFinishing)
            assertEquals(1, ended.get())
            assertTrue(!StreamStops.busy)
        } finally {
            com.limelight.shell.StreamSession.instance = null
            root.deleteRecursively()
        }
    }

    /**
     * The connection runs but the decoder never delivers a frame: once the first-frame deadline passes, the start fails with
     * Android's result for a video decoder that could not start; a stream left before the deadline shows nothing.
     */
    @Test fun aConnectionWithoutAnyDecodedFrameFailsToStart() {
        linux()
        val root = Files.createTempDirectory("delos-native-no-frame").toFile()
        try {
            val app = Context(root, root, ShellText("en"))
            val started = CopyOnWriteArrayList<Intent>()
            app.activityStarter = { started += it }
            val intent = Intent().setClassName(app, DelosStreamActivity::class.java.name)
                .putExtra(DelosStreamActivity.EXTRA_APP_NAME, "Desktop")
            val ended = AtomicInteger()
            val stream = NativeStream(app, intent, noFrameMs = 200) { ended.incrementAndGet() }
            stream.onConnectionStarted()
            val deadline = System.nanoTime() + 5_000_000_000L
            while (started.isEmpty() && System.nanoTime() < deadline) {
                Thread.sleep(20)
                EventQueue.invokeAndWait {}
            }
            val result = StreamResult.take(started.single())
            assertEquals(StreamResultKind.FAILED_TO_START, result?.kind)
            assertEquals(app.resources.getString(com.limelight.R.string.stream_result_decoder), result?.sentence)
            assertEquals(1, ended.get())

            // Left before the deadline: no result
            started.clear()
            val left = NativeStream(app, intent, noFrameMs = 200) {}
            left.onConnectionStarted()
            EventQueue.invokeAndWait { left.disconnect() }
            Thread.sleep(500)
            repeat(3) { EventQueue.invokeAndWait {} }
            assertTrue(started.isEmpty(), "a stream left before the deadline shows no result")
        } finally {
            root.deleteRecursively()
        }
    }

    /**
     * A stream started while an earlier stream still stops (Quit game's retries) waits on its loader before it contacts the PC, and
     * goes on once that stop is over.
     */
    @Test fun aNewStreamWaitsUntilTheOldStreamHasStopped() {
        linux()
        val root = Files.createTempDirectory("delos-native-admission").toFile()
        val oldStop = StreamStops.begin()
        try {
            val app = Context(root, root, ShellText("en"))
            val started = CopyOnWriteArrayList<Intent>()
            app.activityStarter = { started += it }
            // A PC the shell does not know: once admitted, the stream would fail at once with a result
            val intent = Intent().setClassName(app, DelosStreamActivity::class.java.name)
                .putExtra(DelosStreamActivity.EXTRA_PC_UUID, "0E4A6D1C-2A3B-4C5D-8E9F-A0B1C2D3E4F5")
                .putExtra(DelosStreamActivity.EXTRA_APP_NAME, "Desktop")
            val ended = AtomicInteger()
            val stream = NativeStream(app, intent) { ended.incrementAndGet() }
            EventQueue.invokeAndWait { stream.start() }
            Thread.sleep(500)
            repeat(3) { EventQueue.invokeAndWait {} }
            assertTrue(started.isEmpty(), "the stream does not contact the PC while the old one stops")
            assertEquals(0, ended.get())
            // The old stream has stopped: the new one goes on (and fails at once, as this PC is unknown)
            oldStop.end()
            val deadline = System.nanoTime() + 5_000_000_000L
            while (started.isEmpty() && System.nanoTime() < deadline) {
                Thread.sleep(20)
                EventQueue.invokeAndWait {}
            }
            assertEquals(StreamResultKind.FAILED_TO_START, StreamResult.take(started.single())?.kind)
        } finally {
            oldStop.end()
            root.deleteRecursively()
        }
    }

    /**
     * B on the loader while the start is still on its way to the PC (the Steam Deck, DELOS-STREAM/DELOS-linux#20): the start stops
     * where it is. The Deck's diagnostic log showed it going on after the cancel (the network's metered state, the frame pacing, an
     * HDR window opened and closed); now nothing of it follows the cancel, the PC is never asked, the shell gets no result and the
     * stream ends once.
     */
    @Test fun aStartCancelledOnItsWayGoesNoFurther() {
        linux()
        val root = Files.createTempDirectory("delos-native-cancel").toFile()
        // The diagnostic log, where the Deck showed the start going on: kept for the rest of the test run (DiagLog is process-wide)
        com.limelight.diag.DiagLog.init(Context(Files.createTempDirectory("delos-native-cancel-log").toFile(), root, ShellText("en")))
        // The PC: counts who comes to it
        val pc = java.net.ServerSocket(0, 8, java.net.InetAddress.getLoopbackAddress())
        val contacts = AtomicInteger()
        thread(isDaemon = true) { runCatching { while (true) pc.accept().use { contacts.incrementAndGet() } } }
        try {
            val app = Context(root, root, ShellText("en"))
            val started = CopyOnWriteArrayList<Intent>()
            app.activityStarter = { started += it }
            val certificate = com.limelight.desktop.protocol.LinuxClientIdentity(root.toPath().resolve("pc")).clientCertificate
            val intent = Intent().setClassName(app, DelosStreamActivity::class.java.name)
                .putExtra(DelosStreamActivity.EXTRA_HOST, "127.0.0.1")
                .putExtra(DelosStreamActivity.EXTRA_PORT, pc.localPort)
                .putExtra(DelosStreamActivity.EXTRA_HTTPS_PORT, pc.localPort)
                .putExtra(DelosStreamActivity.EXTRA_PC_UUID, "0E4A6D1C-2A3B-4C5D-8E9F-A0B1C2D3E4F5")
                .putExtra(DelosStreamActivity.EXTRA_SERVER_CERT, certificate.encoded)
                .putExtra(DelosStreamActivity.EXTRA_APP_ID, 7)
                .putExtra(DelosStreamActivity.EXTRA_APP_NAME, "Desktop")
            val asked = java.util.concurrent.CountDownLatch(1)
            val answer = java.util.concurrent.CountDownLatch(1)
            val ended = AtomicInteger()
            // The network's metered state comes only once the player has cancelled
            val stream = NativeStream(app, intent, meteredNetwork = {
                asked.countDown()
                answer.await(5, java.util.concurrent.TimeUnit.SECONDS)
                LinuxMeteredNetwork.State.YES
            }) { ended.incrementAndGet() }
            EventQueue.invokeAndWait { stream.start() }
            assertTrue(asked.await(5, java.util.concurrent.TimeUnit.SECONDS), "the start reaches the network's check")
            EventQueue.invokeAndWait { stream.cancelLoader() }
            answer.countDown()
            Thread.sleep(500)
            repeat(3) { EventQueue.invokeAndWait {} }
            com.limelight.diag.DiagLog.flush()
            val log = com.limelight.diag.DiagLog.readAll()
            val cancel = log.lastIndexOf("Stream start cancelled by the player")
            assertTrue(cancel >= 0, "the cancel is in the log")
            val after = log.substring(cancel)
            assertFalse(after.contains("Network meteredState") || after.contains("Starting Desktop"), "the start went on after the cancel:\n$after")
            assertEquals(0, contacts.get(), "the PC is never asked")
            assertEquals(1, ended.get())
            assertEquals(null, StreamResult.take(started.single()), "the shell comes back without a result")
        } finally {
            pc.close()
            root.deleteRecursively()
        }
    }

    /**
     * A launch without the shell's launch screen (a PlayStation's, a shortcut's) starts the launch scene's clock itself, so the DELOS
     * window's stand-in and the HDR window's loader share it instead of showing black, and its end leaves no clock for the next
     * launch to take for the shell's; a launch from the shell keeps the shell's clock.
     */
    @Test fun aLaunchWithoutTheShellsStartsItsOwnLaunchClock() {
        linux()
        val root = Files.createTempDirectory("delos-native-launch-clock").toFile()
        val pc = java.net.ServerSocket(0, 8, java.net.InetAddress.getLoopbackAddress())
        try {
            val app = Context(root, root, ShellText("en"))
            app.activityStarter = {}
            val certificate = com.limelight.desktop.protocol.LinuxClientIdentity(root.toPath().resolve("pc")).clientCertificate
            val intent = Intent().setClassName(app, DelosStreamActivity::class.java.name)
                .putExtra(DelosStreamActivity.EXTRA_HOST, "127.0.0.1")
                .putExtra(DelosStreamActivity.EXTRA_PORT, pc.localPort)
                .putExtra(DelosStreamActivity.EXTRA_HTTPS_PORT, pc.localPort)
                .putExtra(DelosStreamActivity.EXTRA_PC_UUID, "0E4A6D1C-2A3B-4C5D-8E9F-A0B1C2D3E4F5")
                .putExtra(DelosStreamActivity.EXTRA_SERVER_CERT, certificate.encoded)
                .putExtra(DelosStreamActivity.EXTRA_APP_ID, 7)
                .putExtra(DelosStreamActivity.EXTRA_APP_NAME, "Desktop")
            for (fromShell in listOf(false, true)) {
                com.limelight.shell.ui.LaunchHandoff.reset()
                val shellClock = if (fromShell) System.nanoTime().also { com.limelight.shell.ui.LaunchHandoff.startedAt = it } else 0L
                val asked = java.util.concurrent.CountDownLatch(1)
                val answer = java.util.concurrent.CountDownLatch(1)
                // The start waits at the network's metered check until the stream is ended
                val stream = NativeStream(app, intent, meteredNetwork = {
                    asked.countDown()
                    answer.await(5, java.util.concurrent.TimeUnit.SECONDS)
                    LinuxMeteredNetwork.State.NO
                }) {}
                EventQueue.invokeAndWait { stream.start() }
                assertTrue(asked.await(5, java.util.concurrent.TimeUnit.SECONDS), "the start reaches the network's check")
                assertEquals(fromShell, stream.shellLaunch)
                val clock = com.limelight.shell.ui.LaunchHandoff.startedAt
                if (fromShell) assertEquals(shellClock, clock, "the shell's clock goes on") else assertTrue(clock != 0L, "the launch's own clock runs")
                EventQueue.invokeAndWait { stream.finish() }
                answer.countDown()
                StreamStops.awaitIdle { true }
                repeat(3) { EventQueue.invokeAndWait {} }
                if (fromShell) assertEquals(shellClock, com.limelight.shell.ui.LaunchHandoff.startedAt, "the shell's clock is the shell's to reset")
                else assertEquals(0L, com.limelight.shell.ui.LaunchHandoff.startedAt, "the next launch inherits no clock")
            }
        } finally {
            com.limelight.shell.ui.LaunchHandoff.reset()
            pc.close()
            root.deleteRecursively()
        }
    }

    /**
     * The decode-to-draw measurement of the in-window presentation: a 1280x800 clip at 90 fps (the Steam Deck OLED's screen) goes
     * through the stream's own video path (the native callbacks, FFmpeg, the renderer) at its frame rate, while a scene draws
     * [StreamFrames] as the DELOS window does while a stream shows ([com.limelight.desktop.nativeapi.WindowFramePacer]): when a
     * decoded frame arrives, else a refresh (90 Hz) after its last frame, with a GPU (an offscreen GL context of the kind Skiko's
     * windows use) when the machine has a display. It runs three times, once per route of the capability chain ([VideoPath]):
     * VA-API frames kept on the GPU where the machine can, hardware frames through the CPU's 4:2:0 planes, and software decoding.
     * Every decoded frame must become drawable, nearly every one must be drawn, and a frame must wait for its drawing no longer
     * than about one refresh (no queue builds up).
     */
    @Test fun decodedFramesAreDrawnAsTheyArrive() {
        linux()
        val directory = Files.createTempDirectory("delos-pipeline-smoke")
        val gl = NativeVideoFrames.makeOffscreenGlCurrent()
        val context = if (gl) DirectContext.makeGL() else null
        try {
            val sample = directory.resolve("clip.h264")
            val process = ProcessBuilder(
                "ffmpeg", "-hide_banner", "-loglevel", "error", "-f", "lavfi", "-i", "testsrc2=size=${WIDTH}x$HEIGHT:rate=$FPS",
                "-frames:v", "${FRAMES}", "-an", "-pix_fmt", "yuv420p", "-c:v", "libx264", "-preset", "ultrafast", "-tune", "zerolatency",
                "-g", "$FPS", "-bf", "0", "-f", "h264", sample.toString(),
            ).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            assertEquals(0, process.waitFor(), "clip generation failed: $output")
            val clip = Files.readAllBytes(sample)
            // The capability chain's three routes: GPU frames, hardware decoding through CPU planes, software decoding
            for ((gpuFrames, hardware) in listOf(true to true, false to true, false to false)) {
                NativeVideoFrames.setAllowed(gpuFrames)
                // Warm this route before measuring steady-state throughput; keep startup evidence separate.
                println("WARMUP " + drawPipeline(clip, context, hardware).line)
                val run = drawPipeline(clip, context, hardware)
                println(run.line)
                assertEquals(FRAMES, run.submitted)
                assertTrue(run.delivered >= FRAMES - 4, "every decoded frame becomes drawable: ${run.line}")
                assertTrue(run.drawn >= run.delivered * 9 / 10, "nearly every frame is drawn: ${run.line}")
                assertTrue(run.waitP95Ms < 2 * 1000f / FPS, "a frame waits about one refresh at most: ${run.line}")
                if (!gpuFrames) assertEquals(0L, run.gpuFrames, "DELOS_VIDEO_GPU_FRAMES=0 keeps every frame on the CPU path")
            }
        } finally {
            NativeVideoFrames.setAllowed(true)
            context?.close()
            if (gl) NativeVideoFrames.releaseOffscreenGl()
            directory.toFile().deleteRecursively()
        }
    }

    /**
     * The default, Lowest latency, hands the decoder only free slots since it may hold a picture for the next refresh: the same clip, decoded
     * and drawn by the CPU, still reaches the window whole and without a queue.
     */
    @Test fun lowestLatencyDrawsTheDecodersFramesFromFreeSlots() {
        linux()
        val sample = Files.createTempFile("delos-latency-smoke", ".h264")
        try {
            val process = ProcessBuilder(
                "ffmpeg", "-y", "-hide_banner", "-loglevel", "error", "-f", "lavfi", "-i", "testsrc2=size=640x400:rate=60",
                "-frames:v", "180", "-an", "-pix_fmt", "yuv420p", "-c:v", "libx264", "-preset", "ultrafast", "-tune", "zerolatency",
                "-g", "60", "-bf", "0", "-f", "h264", sample.toString(),
            ).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            assertEquals(0, process.waitFor(), "clip generation failed: $output")
            val run = drawPipeline(Files.readAllBytes(sample), null, hardware = false, width = 640, height = 400, fps = 60,
                mode = com.limelight.desktop.nativeapi.WindowPacingMode.LATENCY)
            println(run.line)
            assertTrue(run.cpuSlotRequests >= 176, "the decoder asks for its slots: ${run.cpuSlotRequests}")
            assertTrue(run.delivered >= 176, "every decoded frame becomes drawable: ${run.line}")
            assertTrue(run.drawn >= run.delivered * 9 / 10, "nearly every frame is drawn: ${run.line}")
            assertTrue(run.waitP95Ms < 2 * 1000f / 60, "a frame waits about one refresh at most: ${run.line}")
        } finally {
            Files.deleteIfExists(sample)
        }
    }

    /**
     * The same measurement for a PyroWave stream (pyrowave_video.h): a synthetic frame from the vendored encoder at 90 fps through the
     * native callbacks, the Vulkan decode and the window's draw, once as GPU slots the window's GL reads and once through the CPU planes.
     * Skipped without a Vulkan device that decodes PyroWave.
     */
    @Test fun pyroWaveFramesAreDrawnAsTheyArrive() {
        linux()
        org.junit.Assume.assumeTrue(NativeMoonlightCore.canDecode(MoonBridge.VIDEO_FORMAT_PYROWAVE))
        val gl = NativeVideoFrames.makeOffscreenGlCurrent()
        val context = if (gl) DirectContext.makeGL() else null
        try {
            for (gpuFrames in listOf(true, false)) {
                NativeVideoFrames.setAllowed(gpuFrames)
                // For PyroWave the clip's length is the number of frames (NativeMoonlightCore.pipelineSmoke)
                println("WARMUP " + drawPipeline(ByteArray(FRAMES), context, hardware = true, codec = MoonBridge.VIDEO_FORMAT_PYROWAVE).line)
                val run = drawPipeline(ByteArray(FRAMES), context, hardware = true, codec = MoonBridge.VIDEO_FORMAT_PYROWAVE)
                println(run.line)
                assertEquals(FRAMES, run.submitted)
                assertTrue(run.delivered >= FRAMES - 4, "every decoded frame becomes drawable: ${run.line}")
                assertTrue(run.drawn >= run.delivered * 9 / 10, "nearly every frame is drawn: ${run.line}")
                assertTrue(run.waitP95Ms < 2 * 1000f / FPS, "a frame waits about one refresh at most: ${run.line}")
                if (gpuFrames && gl) assertTrue(run.gpuFrames >= FRAMES - 4, "the window's GL reads PyroWave's images: ${run.line}")
                if (!gpuFrames) assertEquals(0L, run.gpuFrames, "DELOS_VIDEO_GPU_FRAMES=0 keeps every frame on the CPU path")
            }
        } finally {
            NativeVideoFrames.setAllowed(true)
            context?.close()
            if (gl) NativeVideoFrames.releaseOffscreenGl()
        }
    }

    @Test fun hevc1080p60GpuDeliveryDoesNotSilentlyFallBack() {
        assumeTrue("Opt-in device validation requires GPU delivery", System.getenv("DELOS_TEST_REQUIRE_GPU_FRAMES") == "1")
        linux()
        val directory = Files.createTempDirectory("delos-hevc-gpu")
        val gl = NativeVideoFrames.makeOffscreenGlCurrent()
        val context = if (gl) DirectContext.makeGL() else null
        try {
            assertTrue(context != null, "Required GPU validation needs a working offscreen GL context")
            val sample = directory.resolve("clip.hevc")
            val process = ProcessBuilder("ffmpeg", "-hide_banner", "-loglevel", "error", "-f", "lavfi", "-i",
                "testsrc2=size=1920x1080:rate=60", "-frames:v", "240", "-an", "-pix_fmt", "yuv420p", "-c:v", "libx265",
                "-preset", "ultrafast", "-threads", "2", "-x265-params", "pools=1:frame-threads=1:bframes=0:log-level=error",
                "-b:v", "10M", "-f", "hevc", sample.toString()).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            assertEquals(0, process.waitFor(), output)
            val clip = Files.readAllBytes(sample)
            NativeVideoFrames.setAllowed(true)
            println("WARMUP HEVC " + drawPipeline(clip, context, true, NativeMoonlightConnection.VIDEO_FORMAT_H265, 1920, 1080, 60).line)
            NativeVideoFrames.setAllowed(true)
            val run = drawPipeline(clip, context, true, NativeMoonlightConnection.VIDEO_FORMAT_H265, 1920, 1080, 60)
            println("REQUIRED GPU HEVC " + run.line)
            assertEquals(240, run.submitted)
            assertTrue(run.delivered >= 236, "Every decoded frame becomes drawable: ${run.line}")
            assertTrue(run.gpuFrames >= run.delivered - 4, "Required GPU validation cannot pass through CPU fallback: ${run.line}")
            assertTrue(run.drawn >= run.delivered * 9 / 10, "At least 90 percent of deliveries are drawn: ${run.line}")
            assertTrue(run.waitP95Ms < 2 * 1000f / 60, "Two-refresh p95 bound remains unchanged: ${run.line}")
        } finally {
            NativeVideoFrames.setAllowed(true)
            context?.close()
            if (gl) NativeVideoFrames.releaseOffscreenGl()
            directory.toFile().deleteRecursively()
        }
    }

    @Test fun saturatedGpuSlotsDoNotCopyTheSameHevcFrameThroughCpuPlanes() {
        linux()
        val directory = Files.createTempDirectory("delos-hevc-pressure")
        val gl = NativeVideoFrames.makeOffscreenGlCurrent()
        val context = if (gl) DirectContext.makeGL() else null
        try {
            assumeTrue("GPU queue regression requires offscreen GL", context != null)
            val sample = directory.resolve("clip.hevc")
            val process = ProcessBuilder("ffmpeg", "-hide_banner", "-loglevel", "error", "-f", "lavfi", "-i",
                "testsrc2=size=1920x1080:rate=60", "-frames:v", "24", "-an", "-pix_fmt", "yuv420p", "-c:v", "libx265",
                "-preset", "ultrafast", "-threads", "2", "-x265-params", "pools=1:frame-threads=1:bframes=0:log-level=error",
                "-b:v", "10M", "-f", "hevc", sample.toString()).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            assertEquals(0, process.waitFor(), output)
            NativeVideoFrames.setAllowed(true)
            val clip = Files.readAllBytes(sample)
            for (pacedAfterStart in listOf(null, false, true)) {
                NativeVideoFrames.setAllowed(true)
                val run = drawPipeline(clip, context, hardware = true,
                    codec = NativeMoonlightConnection.VIDEO_FORMAT_H265, width = 1920, height = 1080, fps = 60,
                    refuseGpuSlots = true, pacedAfterStart = pacedAfterStart)
                if (pacedAfterStart == null) assumeTrue("The device must offer hardware frames to the GPU path", run.gpuRefusals > 0)
                assertEquals(24, run.submitted)
                if (pacedAfterStart == false) {
                    assertEquals(0, run.gpuRefusals, "Switching to unpaced must let the converter choose its own slots")
                    assertTrue(run.delivered >= 20, "The unpaced stream continues through its supported route")
                } else {
                    assertEquals(24, run.gpuRefusals, "Paced mode is read dynamically, including a switch after setup")
                    assertEquals(0, run.cpuSlotRequests, "A full GPU queue must not trigger CPU copies")
                    assertEquals(0L, run.delivered)
                }
            }
            NativeVideoFrames.setAllowed(false)
            val unsupported = drawPipeline(clip, context, hardware = true,
                codec = NativeMoonlightConnection.VIDEO_FORMAT_H265, width = 1920, height = 1080, fps = 60, refuseGpuSlots = true)
            assertEquals(0, unsupported.gpuRefusals, "A disabled GPU route must bypass slot pressure and use CPU fallback")
            assertEquals(24, unsupported.cpuSlotRequests)
            assertTrue(unsupported.delivered >= 20)
        } finally {
            NativeVideoFrames.setAllowed(true)
            context?.close()
            if (gl) NativeVideoFrames.releaseOffscreenGl()
            directory.toFile().deleteRecursively()
        }
    }

    private class PipelineRun(val submitted: Int, val delivered: Long, val drawn: Long, val gpuFrames: Long, val waitP95Ms: Float, val line: String,
                              val gpuRefusals: Int, val cpuSlotRequests: Int)

    /** The clip through the video path into a scene drawn as the window paces the stream, on [context]'s GPU when there is one (else Skia's CPU raster). */
    private fun drawPipeline(clip: ByteArray, context: DirectContext?, hardware: Boolean,
                             codec: Int = NativeMoonlightConnection.VIDEO_FORMAT_H264, width: Int = WIDTH, height: Int = HEIGHT, fps: Int = FPS,
                             refuseGpuSlots: Boolean = false, pacedAfterStart: Boolean? = null,
                             mode: com.limelight.desktop.nativeapi.WindowPacingMode? = null): PipelineRun {
        val renderer = FfmpegVideoRenderer("pipeline-smoke")
        if (mode != null) renderer.pacing.configure(mode, fps, fps, 4)
        val completions = java.util.concurrent.atomic.AtomicInteger()
        val measuredCompletions = java.util.concurrent.atomic.AtomicInteger()
        val decoderChanges = java.util.concurrent.atomic.AtomicInteger()
        val gpuRefusals = AtomicInteger()
        val cpuSlotRequests = AtomicInteger()
        val started = AtomicBoolean(false)
        val input = object : com.limelight.desktop.nativeapi.NativeStreamRenderer by renderer {
            override fun startVideo() { started.set(true); renderer.startVideo() }
            override fun usesPacedSlots(): Boolean = if (!refuseGpuSlots) renderer.usesPacedSlots()
                else pacedAfterStart?.let { if (started.get()) it else !it } ?: true
            override fun chooseVideoSlot(preferred: Int, gpu: Boolean): Int {
                if (refuseGpuSlots && gpu) { gpuRefusals.incrementAndGet(); return -1 }
                if (!gpu) cpuSlotRequests.incrementAndGet()
                return renderer.chooseVideoSlot(preferred, gpu)
            }
            override fun onDecoderStatus(description: String) {
                decoderChanges.incrementAndGet()
                renderer.onDecoderStatus(description)
            }
            override fun onVideoFrameReceived(presentationTimeUs: Long, ageNanos: Long, frameNumber: Int, bytes: Int) {
                completions.incrementAndGet()
                if (ageNanos >= 0L) measuredCompletions.incrementAndGet()
                renderer.onVideoFrameReceived(presentationTimeUs, ageNanos, frameNumber, bytes)
            }
        }
        renderer.gpuContext = { context }
        val scene = ImageComposeScene(width, height, coroutineContext = Dispatchers.Unconfined) {
            StreamFrames(renderer, PreferenceConfiguration.ScaleMode.FIT, { com.limelight.binding.video.AmbientSettings() }, Modifier.fillMaxSize())
        }
        // The scene draws into a GPU render target instead of its raster surface, as the window's Skiko layer does
        val surface = context?.let { Surface.makeRenderTarget(it, false, ImageInfo.makeN32Premul(width, height)) }
        if (surface != null) {
            val field = ImageComposeScene::class.java.getDeclaredField("surface").apply { isAccessible = true }
            (field.get(scene) as Surface).close()
            field.set(scene, surface)
        }
        val done = AtomicBoolean(false)
        var submitted = 0
        val cpu = ProcessCpu(ProcessHandle.current().pid())
        cpu.sample()
        val feeder = thread(name = "pipeline smoke") {
            try {
                submitted = NativeMoonlightCore.pipelineSmoke(SilentListener, input, codec, clip, width, height, fps, hardware)
            } finally {
                done.set(true)
            }
        }
        val refresh = 1_000_000_000L / fps
        var drawTotal = 0L
        var firstDraw = 0L
        var maxDraw = 0L
        var draws = 0
        while (!done.get()) {
            val before = System.nanoTime()
            scene.render(before).close()
            // A window's frame ends when the GPU has drawn it: count that time too
            if (surface != null) context?.flushAndSubmit(surface, true)
            val drawTime = System.nanoTime() - before
            if (draws == 0) firstDraw = drawTime
            maxDraw = maxOf(maxDraw, drawTime)
            drawTotal += drawTime
            draws++
            renderer.awaitFrame(before + refresh)
        }
        feeder.join()
        assertEquals(submitted, completions.get(), "Every submitted PC decode unit reaches the completion-timing JNI callback")
        // LiGetMicroseconds can return zero at the start of its epoch; that first enqueue remains explicitly unavailable.
        assertTrue(measuredCompletions.get() >= submitted - 1, "Later synthetic decode units have measured enqueue ages")
        val cpuPercent = cpu.sample() ?: -1.0
        val video = videoStats()
        assertEquals(video.decodeNanos, video.decodeQueueNanos + video.decodeWorkNanos)
        assertTrue(video.outputFrames > 0)
        assertTrue(decoderChanges.get() in 1..4, "A frame count change alone must not trigger a decoder-status JNI callback")
        val latency = renderer.latency.summarize().stage(LatencyStages.AVAILABLE_TO_DRAW)
        val counters = renderer.renderCounters()
        scene.close()
        // The GPU slots' images belong to [context]: closed now, before the context, not later by Skia's cleaner after it has gone
        renderer.releaseGpuImages()
        val line = String.format(Locale.US,
            "PIPELINE %s %s %dx%d@%d: submitted=%d delivered=%d (on the GPU %d) drawn=%d decode avg %.2f ms (Moonlight's definition) + hand-off %.2f ms | available->drawn avg %.2f / p95 %.2f / max %.2f ms (n=%d) | frame (scene+GPU) avg %.2f ms | process CPU %.0f %% | first draw %.2f ms | max draw %.2f ms",
            if (surface != null) "gpu-scene" else "raster-scene", if (hardware) "hardware-decode" else "software-decode", width, height, fps,
            submitted, counters.delivered, counters.gpuDelivered, counters.composeDrawCallbacks,
            if (video.decodedUnits > 0) video.decodeNanos / video.decodedUnits / 1e6 else -1.0,
            if (video.decodedUnits > 0) video.handOffNanos / video.decodedUnits / 1e6 else -1.0,
            latency?.avgMs ?: -1f, latency?.p95Ms ?: -1f, latency?.maxMs ?: -1f, latency?.count ?: 0, drawTotal / draws.coerceAtLeast(1) / 1e6,
            cpuPercent, firstDraw / 1e6, maxDraw / 1e6)
        return PipelineRun(submitted, counters.delivered, counters.composeDrawCallbacks, counters.gpuDelivered, latency?.p95Ms ?: Float.MAX_VALUE, line, gpuRefusals.get(), cpuSlotRequests.get())
    }

    /** The decoder's own numbers (they live in the native bridge, read through any connection object). */
    private fun videoStats(): NativeMoonlightConnection.VideoStats = NativeMoonlightConnection(
        LinuxPendingSession(LinuxGameStreamTransport.GameStreamApp(1, 0, "Smoke", "", false), "launch", null, "7.1.431", null, 1,
            LinuxStreamRequest(), ByteArray(16), 0, ByteArray(16)),
        listener = SilentListener, renderer = FfmpegVideoRenderer("stats"),
    ).videoStats()

    private object SilentListener : NativeConnectionListener {
        override fun onStageStarting(stage: Int) = Unit
        override fun onStageComplete(stage: Int) = Unit
        override fun onStageFailed(stage: Int, errorCode: Int) = Unit
        override fun onConnectionStarted() = Unit
        override fun onConnectionTerminated(errorCode: Int) = Unit
        override fun onStatusUpdate(status: Int) = Unit
        override fun onRumble(controllerNumber: Int, lowFrequency: Int, highFrequency: Int) = Unit
        override fun onRumbleTriggers(controllerNumber: Int, left: Int, right: Int) = Unit
    }

    private companion object {
        const val WIDTH = 1280
        const val HEIGHT = 800
        const val FPS = 90
        const val FRAMES = 360
    }
}
