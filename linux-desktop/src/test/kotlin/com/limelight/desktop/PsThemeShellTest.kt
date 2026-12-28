// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.limelight.BuildConfig
import com.limelight.desktop.streaming.InterfaceScene
import com.limelight.profiles.ProfilesManager
import com.limelight.ps.PsRegisteredConsole
import com.limelight.ps.PsTarget
import com.limelight.shell.GlobalKeys
import com.limelight.shell.Screen
import com.limelight.shell.ShellLink
import com.limelight.shell.ShellRoot
import com.limelight.shell.ShellState
import com.limelight.shell.ShellTheme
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.swing.Swing
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Surface
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.EventQueue
import java.io.File

/**
 * The PlayStation side of the real shell in both themes, as DELOS's window draws it. `DELOS_SCENE_DIR=<folder>` keeps the pictures
 * for a review, in the window's full size; without it they are half as large, which software draws four times as fast.
 */
class PsThemeShellTest {
    private val home = java.nio.file.Files.createTempDirectory("ps-theme").toFile()
    private val app = Context(home, home, ShellText("en"))
    private val launch = PsDesktopStreams.launch
    private val owner = object : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }
    private lateinit var look: AppearanceStore
    private val profileStores = ArrayList<ProfileStore>()

    /** The stream profiles of the whole process: a profile this test makes active would give every later test its values. */
    private val streamProfiles = ProfilesManager.getInstance()
    private val profilesBefore = streamProfiles.profiles.map { it.uuid }
    private val activeBefore = streamProfiles.active?.uuid
    private lateinit var shell: ShellState
    private val console = PsRegisteredConsole(PsTarget.PS5_1, ByteArray(16), ByteArray(16), byteArrayOf(2, 0, 0, 0, 0, 1), "PS5", null)

    /** The window: its scene on the UI thread, 48 ms of the animations' time to a frame. */
    private class Window(private val size: IntSize, content: @Composable () -> Unit) {
        private val surface = Surface.makeRasterN32Premul(size.width, size.height)
        private val scene = onUi { InterfaceScene(size, Density(1f), Dispatchers.Swing, content) }
        private var time = 1_000_000_000L

        /** [frames] frames; each also gives what waits off the UI thread and the shell's own delays a moment of real time. */
        fun run(frames: Int) = repeat(frames) {
            onUi {
                Snapshot.sendApplyNotifications()
                time += 48_000_000
                surface.canvas.clear(0)
                scene.render(surface.canvas, time)
            }
            Thread.sleep(12)
        }

        fun picture(): Image = onUi { surface.makeImageSnapshot() }

        /** The mean brightness of a grid over the whole picture, 0 to 255. */
        fun light(): Int {
            val pixels = picture().peekPixels()!!
            return (0 until 32 * 18).sumOf { i -> pixels.getColor(size.width * (i % 32) / 32 + 4, size.height * (i / 32) / 18 + 4) shr 8 and 0xFF } / (32 * 18)
        }

        fun close() = onUi { scene.close() }
    }

    @After fun close() {
        profileStores.forEach { it.streamProfiles.close() }
        streamProfiles.profiles.map { it.uuid }.filter { it !in profilesBefore }.forEach(streamProfiles::delete)
        streamProfiles.setActive(activeBefore)
        PsConsoleStore.get(app).let { store -> store.consoles.value.filter { it.console.nickname == console.nickname }.forEach { store.remove(it.id) } }
        ShellSide.set(PlatformSide.PC)
        SystemTheme.update(null)
        PsDesktopStreams.launch = launch
        home.deleteRecursively()
    }

    /** The shell on [screen] of the PlayStation side with one console, with its stores but without a window's devices or the network's PCs. */
    private fun shellAt(screen: Screen, size: IntSize = WIDE, theme: ThemeChoice): Window {
        PsDesktopStreams.launch = { _, _, _ -> }
        return onUi {
            owner.registry.currentState = Lifecycle.State.RESUMED
            val profiles = ProfileStore(app).apply { create("Player", 0) }.also(profileStores::add)
            look = AppearanceStore(profiles::settings).apply { update { it.withTheme(theme).copy(sounds = false, haptics = false) } }
            // Else the shell opens the tutorial (its first page is the welcome film with its sound) or the device benchmark
            TutorialStore(app).markSeen()
            GpuFitStore(app).markDeviceBenchmarkSeen()
            PsConsoleStore.get(app).add("PS5", "127.0.0.1", console)
            ShellSide.set(PlatformSide.PLAYSTATION)
            shell = ShellState(screen)
            val repo = PcRepository(app, profiles::settings)
            val feedback = silent()
            val keys = GlobalKeys()
            val boxArt = BoxArtCache(app) { null }
            val artwork = ArtworkStore(app)
            val metadata = GameMetadataStore(app, profiles::settings)
            val igdb = IgdbImageCache(app)
            val launcher = GameLauncher(app, repo)
            val startup = StartupStore(profiles::settings)
            val setup = PcSetup(app, repo, profiles)
            val links = MutableStateFlow<ShellLink?>(null)
            val results = MutableStateFlow<StreamResult?>(null)
            Window(size) {
                Locals { ShellRoot(look, feedback, keys, repo, boxArt, artwork, metadata, igdb, launcher, profiles, startup, setup, links, results, shell) }
            }
        }
    }

    @Composable private fun Locals(content: @Composable () -> Unit) = CompositionLocalProvider(
        LocalContext provides app, LocalActivity provides app, LocalShellText provides app.resources, LocalBackDispatcher provides BackDispatcher(),
        LocalConfiguration provides app.resources.configuration, LocalLifecycleOwner provides owner, content = content,
    )

    private fun keep(name: String, window: Window) {
        val folder = PICTURES ?: return
        File(folder).mkdirs()
        File(folder, "$name.png").writeBytes(window.picture().encodeToData(EncodedImageFormat.PNG)!!.bytes)
    }

    @Test fun theStartSideAndItsSettingsFollowTheThemeOnEveryShape() {
        for (theme in listOf(ThemeChoice.LIGHT, ThemeChoice.DARK)) for ((shape, size) in listOf("16x9" to WIDE, "deck" to DECK)) {
            val name = "${theme.name.lowercase()}-$shape"
            val window = shellAt(Screen.Start, size, theme)
            try {
                window.run(60)
                assertEquals(Screen.Start, shell.screen)
                keep("start-$name", window)
                assertTheme("start $name", theme, window.light())
                onUi { shell.navigate(Screen.PsSettings(ps5 = true)) }
                window.run(40)
                keep("settings-$name", window)
                assertTheme("settings $name", theme, window.light())
            } finally {
                window.close()
            }
        }
    }

    private fun assertTheme(what: String, theme: ThemeChoice, light: Int) =
        assertTrue("$what: brightness $light", if (theme == ThemeChoice.LIGHT) light > 200 else light < 60)

    @Test fun autoFollowsTheDesktopAndFadesFromOneThemeToTheOther() {
        SystemTheme.update(true)
        val window = shellAt(Screen.Start, theme = ThemeChoice.AUTO)
        try {
            window.run(60)
            assertEquals(Screen.Start, shell.screen)
            val dark = window.light()
            assertTheme("Auto on a dark desktop", ThemeChoice.DARK, dark)
            SystemTheme.update(false)
            val steps = List(10) { i -> window.run(2); keep("auto-fade-$i", window); window.light() }
            println("[theme] brightness from dark to light, every 96 ms: $dark $steps")
            assertTrue("no jump: $steps", steps.first() < dark + 90)
            assertTrue("no flash: $steps", steps.zipWithNext().all { (a, b) -> b >= a - 2 })
            window.run(10)
            assertTheme("Auto on a light desktop", ThemeChoice.LIGHT, window.light())
        } finally {
            window.close()
        }
    }

    @Test fun theSignInsLoadingScreenWearsThePlayersTheme() {
        for (theme in listOf(ThemeChoice.LIGHT, ThemeChoice.DARK)) {
            shellAt(Screen.Start, theme = theme).close()
            val feedback = silent()
            val window = Window(WIDE) { Locals { ShellTheme(look, feedback) { LinuxPsSignIn.LoadingContent(it, onCancel = {}) } } }
            try {
                window.run(40)
                keep("sign-in-${theme.name.lowercase()}", window)
                assertTheme("sign-in", theme, window.light())
            } finally {
                window.close()
            }
            // The page's own window until Sony's page draws
            assertTheme("page", theme, (LinuxPsSignIn.ground(theme == ThemeChoice.DARK).brightness * 255).toInt())
        }
    }

    /** What a player of a normal build can reach: the sides that have shipped. A build made with -PdelosDebug starts with the same ones. */
    @Test fun theStartScreenHasThePcAndPlayStationSidesOnly() {
        PsDesktopStreams.launch = { _, _, _ -> }
        assertEquals(System.getProperty("delos.debugBuild") == "true", BuildConfig.DEBUG)
        assertEquals(listOf(PlatformSide.PC, PlatformSide.PLAYSTATION), PlatformSide.shown)
        PsDesktopStreams.launch = null
        assertEquals(listOf(PlatformSide.PC), PlatformSide.shown)
    }

    private companion object {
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
