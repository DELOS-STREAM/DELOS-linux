// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.limelight.desktop.input.LinuxInput
import com.limelight.desktop.storage.LegacyMigration
import com.limelight.desktop.storage.LinuxDesktopSettingsStore
import java.io.File
import java.nio.file.Path
import java.util.Locale

/** Where DELOS for Linux keeps its data: $XDG_DATA_HOME/delos (files, shared_prefs, databases) and $XDG_CACHE_HOME/delos. */
internal object LinuxDataDirs {
    fun data(env: Map<String, String> = System.getenv()): File = xdg(env, "XDG_DATA_HOME", ".local/share")
    fun cache(env: Map<String, String> = System.getenv()): File = xdg(env, "XDG_CACHE_HOME", ".cache")

    private fun xdg(env: Map<String, String>, name: String, fallback: String): File {
        val root = env[name]?.takeIf { it.isNotBlank() && Path.of(it).isAbsolute }?.let(::File)
            ?: File(System.getProperty("user.home"), fallback)
        return File(root, "delos").apply { mkdirs() }
    }
}

/** The window's options: --size WIDTHxHEIGHT, --fullscreen, --smoke-window (exit once the first frame is on screen). */
internal data class WindowOptions(val size: Pair<Int, Int>? = null, val fullscreen: Boolean = false, val smokeWindow: Boolean = false) {
    companion object {
        fun parse(args: Array<String>): WindowOptions {
            var options = WindowOptions()
            var i = 0
            while (i < args.size) {
                when (val option = args[i]) {
                    "--size" -> {
                        val parts = args.getOrNull(++i)?.split('x') ?: error("Missing value after --size")
                        require(parts.size == 2) { "Size must be WIDTHxHEIGHT" }
                        val w = parts[0].toInt()
                        val h = parts[1].toInt()
                        require(w in WindowChrome.MIN_WIDTH..3840 && h in WindowChrome.MIN_HEIGHT..2160) {
                            "Size must be between ${WindowChrome.MIN_WIDTH}x${WindowChrome.MIN_HEIGHT} and 3840x2160"
                        }
                        options = options.copy(size = w to h)
                    }
                    "--fullscreen" -> options = options.copy(fullscreen = true)
                    "--smoke-window" -> options = options.copy(smokeWindow = true)
                    else -> error("Unknown option: $option")
                }
                i++
            }
            return options
        }
    }
}

/**
 * DELOS for Linux's window: the shared shell ([LinuxShell]) in DELOS's own frame ([WindowChrome]), full screen when chosen (F11, the
 * frame's button, remembered) and always in Steam's Big Picture and Game Mode, with the window's input ([LinuxInput]).
 */
fun runLinuxShell(args: Array<String>) {
    val options = WindowOptions.parse(args)
    check(!java.awt.GraphicsEnvironment.isHeadless()) { "No graphical session is available. Run DELOS from a desktop session." }
    // Read before anything sets the app language as the JVM's default
    val systemLocale = Locale.getDefault()
    val dataDir = LinuxDataDirs.data()
    LegacyMigration.run(dataDir)
    val settingsStore = LinuxDesktopSettingsStore()
    val desktopSettings = DesktopSettingsModel(runCatching { settingsStore.load() }.getOrDefault(com.limelight.desktop.storage.LinuxDesktopSettings()), settingsStore::save)
    if (options.fullscreen && !desktopSettings.settings.fullscreen) desktopSettings.toggleFullscreen()
    // Steam trailers in a game's overview play through the system FFmpeg; without it they keep their thumbnails
    com.limelight.desktop.nativeapi.TrailerNative.register()
    application {
        val shell = remember { LinuxShell(dataDir, LinuxDataDirs.cache(), systemLocale) }
        // Big Picture / Game Mode: always full screen, the window cannot leave it (WindowChrome.forcedFullscreen).
        val forcedFullscreen = remember { WindowChrome.forcedFullscreen() }
        val fullscreenRow = remember {
            FullscreenSetting(shell.profiles, desktopSettings).apply {
                bind()
                shell.profiles.onSettingsChanged { bind() }
            }
        }
        if (forcedFullscreen && !desktopSettings.settings.fullscreen) desktopSettings.toggleFullscreen()
        val (width, height) = remember { options.size ?: WindowChrome.initialSize() }
        val state = rememberWindowState(width = width.dp, height = height.dp)
        fun exit() {
            fullscreenRow.close()
            shell.close()
            exitApplication()
        }
        Window(
            onCloseRequest = ::exit, title = "DELOS", state = state, icon = painterResource("delos-icon.png"),
            // DELOS draws its own frame (rounded corners, controls): WindowChrome.
            undecorated = true, transparent = true, resizable = true,
            onPreviewKeyEvent = {
                if (it.key == Key.F11 && !forcedFullscreen) {
                    if (it.type == KeyEventType.KeyUp) desktopSettings.toggleFullscreen()
                    true
                } else false
            },
        ) {
            LaunchedEffect(window) { window.minimumSize = java.awt.Dimension(WindowChrome.MIN_WIDTH, WindowChrome.MIN_HEIGHT) }
            // KWin owns fullscreen geometry through LinuxWindowMode: Compose's simulated fullscreen can leave the panel visible
            val windowMode = remember(window) { LinuxWindowMode(window, desktopSettings.settings.fullscreen) }
            DisposableEffect(windowMode) {
                shell.streams.window = { shown -> windowMode.onExternalStreamVisibility(!shown) }
                shell.streams.fullscreen = { desktopSettings.settings.fullscreen }
                shell.toFront = { window.toFront() }
                onDispose { windowMode.close() }
            }
            LaunchedEffect(desktopSettings.settings.fullscreen) {
                windowMode.setFullscreen(desktopSettings.settings.fullscreen)
                fullscreenRow.mirror()
            }
            DisposableEffect(window) {
                val input = LinuxInput(window, shell).apply { start() }
                onDispose { input.close() }
            }
            with(WindowChrome) {
                Frame(
                    fullscreen = desktopSettings.settings.fullscreen,
                    canLeaveFullscreen = !forcedFullscreen,
                    onToggleFullscreen = { desktopSettings.toggleFullscreen() },
                    onClose = ::exit,
                ) { shell.Content() }
            }
            if (options.smokeWindow) LaunchedEffect(Unit) {
                val shown = kotlinx.coroutines.withTimeoutOrNull(12_000) {
                    while (!window.isShowing) kotlinx.coroutines.delay(16)
                    // A few frames, so the shell has composed and drawn
                    kotlinx.coroutines.delay(1_000)
                    true
                } == true
                if (shown) println("PASS: the DELOS window showed the shared shell") else System.err.println("FAIL: the window did not show within 12 seconds")
                exit()
            }
        }
    }
}
