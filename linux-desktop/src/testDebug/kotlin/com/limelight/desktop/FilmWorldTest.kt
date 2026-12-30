// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.input.ShellKeyMap
import com.limelight.shell.FirstUseHintPreview
import com.limelight.shell.FocusTracker
import com.limelight.shell.Layer
import com.limelight.shell.PreviewFixtures
import com.limelight.shell.PreviewMetadataProviders
import com.limelight.shell.Screen
import com.limelight.shell.data.GameMetadataStore
import com.limelight.shell.data.Library
import com.limelight.shell.data.PcRepository
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.InputDevice
import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.settings.StartupStore
import com.limelight.shell.settings.ThemeChoice
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.ControllerGlyphs
import com.limelight.shell.ui.InputKind
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Delay
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.swing.Swing
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.awt.EventQueue
import java.io.File
import java.util.PriorityQueue
import kotlin.coroutines.CoroutineContext

/**
 * The shell with a PC's library: the invented games of the showcase film ([PreviewFixtures.film]), whose pictures `DELOS_FILM_ART` holds
 * (`<PC>/<game>/cover, wide, hero`). `DELOS_FILM_OUT=<file.mp4>` also records the walk through the library, with FFmpeg.
 */
class FilmWorldTest : ShellSceneTest() {
    private val pad = InputDevice(4713, "Steam Deck", InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_JOYSTICK, 0x28de, 0x1205)
    private val art = System.getenv("DELOS_FILM_ART")?.let(::File)

    @Before fun openTheFilmsWorld() {
        PreviewFixtures.film = true
        FirstUseHintPreview.off = true
        // The hints name a pad's buttons only while one is there
        InputDevice.add(pad)
        ControllerGlyphs.start(app)
        art?.copyRecursively(File(app.filesDir, "artwork"), overwrite = true)
    }

    @After fun leaveTheFilmsWorld() {
        PreviewFixtures.film = false
        FirstUseHintPreview.off = false
        InputDevice.remove(pad.id)
        ControllerGlyphs.note(InputKind.TOUCH)
    }

    override fun world(repo: PcRepository, profiles: ProfileStore, startup: StartupStore) {
        startup.update { it.copy(defaultPc = PreviewFixtures.ACTIVE_PC) }
        PreviewFixtures.seed(repo, profiles.settings())
        assertNotNull("the library is there", repo.library.value as? Library.Ready)
    }

    override fun metadata(profiles: ProfileStore) = GameMetadataStore(File(app.filesDir, "game-metadata"), profiles::settings, PreviewMetadataProviders,
        { PreviewFixtures.NOW }, Dispatchers.IO, Dispatchers.Swing)

    /** A pad's button, as LinuxShell.dispatchKey and the window's focus get it. */
    private fun press(window: Window, code: Int) = onUi {
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            val event = KeyEvent(0, 0, action, code, 0, deviceId = pad.id, source = InputDevice.SOURCE_GAMEPAD)
            ControllerGlyphs.key(event)
            if (!keys.dispatch(event)) window.key(ShellKeyMap.composeKey(code)!!, action == KeyEvent.ACTION_DOWN)
        }
    }

    @Test fun theLibraryItsGameAndTheSideMenuInBothThemes() {
        for (theme in listOf(ThemeChoice.LIGHT, ThemeChoice.DARK)) {
            val name = theme.name.lowercase()
            val window = shellAt(Screen.Home, DECK, theme, PlatformSide.PC)
            try {
                window.run(80)
                keep("library-$name", window)
                press(window, ShellKeys.KEYCODE_DPAD_DOWN)
                window.run(80)
                keep("game-info-$name", window)
                assertNotNull("the pad opened Game info", onUi { shell.overviewGame })
                onUi { shell.navigate(Screen.Start) }
                window.run(60)
                keep("start-pc-$name", window)
                onUi { shell.openLayer(Layer.Side, FocusTracker()) }
                window.run(50)
                keep("side-menu-$name", window)
                assertEquals(Layer.Side, onUi { shell.layer })
                onUi { shell.closeLayer(); shell.navigate(Screen.Settings) }
                window.run(60)
                keep("settings-pc-$name", window)
            } finally {
                window.close()
            }
        }
    }

    /** 8 s at 60 frames a second, whatever a frame takes here: the shell's own delays go by the film's time too. */
    @Test fun theWalkThroughTheLibraryForTheFilm() {
        val out = System.getenv("DELOS_FILM_OUT")
        assumeTrue(out != null && art != null && PICTURES != null)
        val clock = FilmClock()
        val window = shellAt(Screen.Home, DECK, ThemeChoice.DARK, PlatformSide.PC, clock)
        try {
            val settle = { frames: Int -> repeat(frames) { clock.advance(48); window.draw(48_000_000); Thread.sleep(12) } }
            settle(90)
            // The hints show the pad's buttons from the first frame on
            press(window, ShellKeys.KEYCODE_DPAD_RIGHT)
            settle(10)
            press(window, ShellKeys.KEYCODE_DPAD_LEFT)
            settle(60)
            val before = window.picture()
            val film = ProcessBuilder("ffmpeg", "-v", "error", "-y", "-f", "rawvideo", "-pix_fmt", "bgra", "-s", "${DECK.width}x${DECK.height}", "-r", "60", "-i", "-",
                "-c:v", "libx264", "-preset", "slow", "-crf", "12", "-pix_fmt", "yuv420p", "-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709",
                "-vf", "scale=out_color_matrix=bt709:out_range=tv", "-movflags", "+faststart", out).redirectErrorStream(true).redirectOutput(File("$out.log")).start()
            film.outputStream.use { pipe ->
                var walked = 0
                var millis = 0L
                for (frame in 0 until 8 * 60) {
                    // The first picture stands for one move's time
                    if (walked < 4 && frame / 60.0 >= STEP * (walked + 1)) { press(window, ShellKeys.KEYCODE_DPAD_RIGHT); walked++ }
                    val now = (frame + 1) * 1000L / 60
                    clock.advance(now - millis)
                    millis = now
                    window.draw(1_000_000_000L / 60)
                    // What reads the pictures off the UI thread gets its moment
                    Thread.sleep(8)
                    val pixels = window.picture().peekPixels()!!
                    pipe.write(pixels.buffer.bytes)
                }
            }
            assertEquals(0, film.waitFor())
            val (first, last) = before.peekPixels()!! to window.picture().peekPixels()!!
            val points = (0 until 32 * 20).map { DECK.width * (it % 32) / 32 to DECK.height * (it / 32) / 20 }
            assertTrue("another game at the end", points.count { (x, y) -> first.getColor(x, y) != last.getColor(x, y) } > points.size / 2)
        } finally {
            window.close()
        }
    }

    /** The UI thread, whose delays wait for the film's time. */
    @OptIn(InternalCoroutinesApi::class)
    private class FilmClock : CoroutineDispatcher(), Delay {
        private class Waiting(val at: Long, val order: Long, val run: Runnable)
        private val waiting = PriorityQueue<Waiting>(compareBy({ it.at }, { it.order }))
        private var now = 0L
        private var order = 0L

        override fun isDispatchNeeded(context: CoroutineContext) = !EventQueue.isDispatchThread()
        override fun dispatch(context: CoroutineContext, block: Runnable) = EventQueue.invokeLater(block)

        override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: CancellableContinuation<Unit>) {
            val gone = wait(timeMillis) { continuation.resumeWith(Result.success(Unit)) }
            continuation.invokeOnCancellation { gone.dispose() }
        }
        override fun invokeOnTimeout(timeMillis: Long, block: Runnable, context: CoroutineContext): DisposableHandle = wait(timeMillis, block)

        private fun wait(millis: Long, run: Runnable): DisposableHandle = synchronized(waiting) {
            Waiting(now + millis, order++, run).also(waiting::add)
        }.let { entry -> DisposableHandle { synchronized(waiting) { waiting.remove(entry) } } }

        fun advance(millis: Long) = onUi {
            val end = now + millis
            while (true) {
                val next = synchronized(waiting) { waiting.peek()?.takeIf { it.at <= end }?.also { waiting.poll(); now = it.at } } ?: break
                next.run.run()
            }
            synchronized(waiting) { now = end }
        }
    }

    private companion object {
        /** Seconds from one cover to the next: the film's beat. */
        const val STEP = .976
    }
}
