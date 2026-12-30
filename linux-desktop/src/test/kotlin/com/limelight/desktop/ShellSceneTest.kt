// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.limelight.desktop.streaming.InterfaceScene
import com.limelight.profiles.ProfilesManager
import com.limelight.ps.PsRegisteredConsole
import com.limelight.ps.PsTarget
import com.limelight.shell.GlobalKeys
import com.limelight.shell.Screen
import com.limelight.shell.ShellLink
import com.limelight.shell.ShellRoot
import com.limelight.shell.ShellState
import com.limelight.shell.StreamResult
import com.limelight.shell.data.ArtworkStore
import com.limelight.shell.data.BoxArtCache
import com.limelight.shell.data.GameLauncher
import com.limelight.shell.data.GameMetadataStore
import com.limelight.shell.data.IgdbImageCache
import com.limelight.shell.data.PcRepository
import com.limelight.shell.data.PcSetup
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.BackDispatcher
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.LocalActivity
import com.limelight.shell.platform.LocalBackDispatcher
import com.limelight.shell.platform.LocalConfiguration
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.LocalShellText
import com.limelight.shell.platform.ShellText
import com.limelight.shell.platform.SystemTheme
import com.limelight.shell.ps.PsConsoleStore
import com.limelight.shell.ps.PsDesktopStreams
import com.limelight.shell.settings.TutorialStore
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.settings.GpuFitStore
import com.limelight.shell.settings.StartupStore
import com.limelight.shell.settings.ThemeChoice
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.side.ShellSide
import com.limelight.shell.ui.Feedback
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.swing.Swing
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Surface
import org.junit.After
import org.junit.Assert.assertTrue
import java.awt.EventQueue
import java.io.File

/**
 * The real shell as DELOS's window draws it, for tests that look at whole screens. `DELOS_SCENE_DIR=<folder>` keeps the pictures for a
 * review, in the window's full size; without it they are half as large, which software draws four times as fast.
 */
abstract class ShellSceneTest {
    private val home = java.nio.file.Files.createTempDirectory("shell-scene").toFile()
    protected val app = Context(home, home, ShellText("en"))
    private val launch = PsDesktopStreams.launch
    private val owner = object : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }
    protected lateinit var look: AppearanceStore
    private val profileStores = ArrayList<ProfileStore>()

    /** The stream profiles of the whole process: a profile this test makes active would give every later test its values. */
    private val streamProfiles = ProfilesManager.getInstance()
    private val profilesBefore = streamProfiles.profiles.map { it.uuid }
    private val activeBefore = streamProfiles.active?.uuid
    protected lateinit var shell: ShellState

    /** What a stream that ended leaves for the shell. */
    protected val results = MutableStateFlow<StreamResult?>(null)
    private val console = PsRegisteredConsole(PsTarget.PS5_1, ByteArray(16), ByteArray(16), byteArrayOf(2, 0, 0, 0, 0, 1), "PS5", null)

    /** The window: its scene on the UI thread, 48 ms of the animations' time to a frame. */
    protected class Window(private val size: IntSize, density: Float = 1f, dispatcher: CoroutineDispatcher = Dispatchers.Swing, content: @Composable () -> Unit) {
        private val surface = Surface.makeRasterN32Premul(size.width, size.height)
        private val scene = onUi { InterfaceScene(size, Density(density), dispatcher, content) }
        private var time = 1_000_000_000L

        /** [frames] frames; each also gives what waits off the UI thread and the shell's own delays a moment of real time. */
        fun run(frames: Int) = repeat(frames) {
            draw(48_000_000)
            Thread.sleep(12)
        }

        /** One frame, [nanos] of the animations' time after the last one. */
        fun draw(nanos: Long) = onUi {
            Snapshot.sendApplyNotifications()
            time += nanos
            surface.canvas.clear(0)
            scene.render(surface.canvas, time)
        }

        /** One pointer's step, of a finger or the mouse. */
        @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
        fun pointer(event: PointerEventType, at: Offset, pressed: Boolean, type: PointerType) = onUi {
            if (type == PointerType.Mouse) scene.sendPointerEvent(event, at)
            else scene.sendPointerEvent(event, listOf(ComposeScenePointer(PointerId(1), at, pressed, type)), System.nanoTime() / 1_000_000)
        }

        /** What the window gives the element with the focus; false: none took it. */
        @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
        fun key(key: androidx.compose.ui.input.key.Key, down: Boolean): Boolean = onUi {
            val inner = InterfaceScene::class.java.getDeclaredField("scene").apply { isAccessible = true }.get(scene) as androidx.compose.ui.scene.ComposeScene
            inner.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(key, if (down) androidx.compose.ui.input.key.KeyEventType.KeyDown else androidx.compose.ui.input.key.KeyEventType.KeyUp))
        }

        fun picture(): Image = onUi { surface.makeImageSnapshot() }

        /** The mean brightness of a grid over the whole picture, 0 to 255. */
        fun light(): Int {
            val pixels = picture().peekPixels()!!
            return (0 until 32 * 18).sumOf { i -> pixels.getColor(size.width * (i % 32) / 32 + 4, size.height * (i / 32) / 18 + 4) shr 8 and 0xFF } / (32 * 18)
        }

        fun close() = onUi { scene.close() }
    }

    @After open fun close() {
        profileStores.forEach { it.streamProfiles.close() }
        streamProfiles.profiles.map { it.uuid }.filter { it !in profilesBefore }.forEach(streamProfiles::delete)
        streamProfiles.setActive(activeBefore)
        PsConsoleStore.get(app).let { store -> store.consoles.value.filter { it.console.nickname == console.nickname }.forEach { store.remove(it.id) } }
        ShellSide.set(PlatformSide.PC)
        SystemTheme.update(null)
        PsDesktopStreams.launch = launch
        home.deleteRecursively()
    }

    /** The shell's buttons. */
    protected val keys = GlobalKeys()

    /** What the shell knows before its first frame: no PC, unless a test adds some. */
    protected open fun world(repo: PcRepository, profiles: ProfileStore, startup: StartupStore) {}
    internal open fun metadata(profiles: ProfileStore) = GameMetadataStore(app, profiles::settings)

    /** The shell on [screen] of [side], with one PlayStation, with its stores but without a window's devices or the network's PCs. */
    protected fun shellAt(screen: Screen, size: IntSize = WIDE, theme: ThemeChoice, side: PlatformSide = PlatformSide.PLAYSTATION, dispatcher: CoroutineDispatcher = Dispatchers.Swing): Window {
        PsDesktopStreams.launch = { _, _, _ -> }
        return onUi {
            owner.registry.currentState = Lifecycle.State.RESUMED
            val profiles = ProfileStore(app).apply { create("Player", 0) }.also(profileStores::add)
            look = AppearanceStore(profiles::settings).apply { update { it.withTheme(theme).copy(sounds = false, haptics = false) } }
            // Else the shell opens the tutorial (its first page is the welcome film with its sound) or the device benchmark
            TutorialStore(app).markSeen()
            GpuFitStore(app).markDeviceBenchmarkSeen()
            PsConsoleStore.get(app).add("PS5", "127.0.0.1", console)
            ShellSide.set(side)
            shell = ShellState(screen)
            val repo = PcRepository(app, profiles::settings)
            val feedback = silent()
            val boxArt = BoxArtCache(app) { null }
            val artwork = ArtworkStore(app)
            val metadata = metadata(profiles)
            val igdb = IgdbImageCache(app)
            val launcher = GameLauncher(app, repo)
            val startup = StartupStore(profiles::settings)
            world(repo, profiles, startup)
            val setup = PcSetup(app, repo, profiles)
            val links = MutableStateFlow<ShellLink?>(null)
            results.value = null
            Window(size, dispatcher = dispatcher) {
                Locals { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.arrowFocus()) { ShellRoot(look, feedback, keys, repo, boxArt, artwork, metadata, igdb, launcher, profiles, startup, setup, links, results, shell) } }
            }
        }
    }

    @Composable protected fun Locals(content: @Composable () -> Unit) = CompositionLocalProvider(
        LocalContext provides app, LocalActivity provides app, LocalShellText provides app.resources, LocalBackDispatcher provides BackDispatcher(),
        LocalConfiguration provides app.resources.configuration, LocalLifecycleOwner provides owner, content = content,
    )

    protected fun keep(name: String, window: Window) {
        val folder = PICTURES ?: return
        File(folder).mkdirs()
        File(folder, "$name.png").writeBytes(window.picture().encodeToData(EncodedImageFormat.PNG)!!.bytes)
    }

    protected fun assertTheme(what: String, theme: ThemeChoice, light: Int) =
        assertTrue("$what: brightness $light", if (theme == ThemeChoice.LIGHT) light > 200 else light < 60)

    companion object {
        val PICTURES: String? = System.getenv("DELOS_SCENE_DIR")
        private val part = if (PICTURES == null) 2 else 1
        val WIDE = IntSize(1920 / part, 1080 / part)
        val DECK = IntSize(1280 / part, 800 / part)

        /** A test makes no sound on the computer it runs on, from its first frame on (the profile's setting reaches it only with that frame). */
        fun silent() = Feedback().apply { soundsEnabled = false; hapticsEnabled = false }

        fun <T> onUi(work: () -> T): T {
            if (EventQueue.isDispatchThread()) return work()
            var result: Result<T>? = null
            EventQueue.invokeAndWait { result = runCatching(work) }
            return result!!.getOrThrow()
        }
    }
}
