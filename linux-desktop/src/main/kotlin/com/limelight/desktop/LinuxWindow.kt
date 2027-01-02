// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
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

/**
 * The window's options: --size WIDTHxHEIGHT, --fullscreen, --smoke-window (exit once the first frame is on screen), the engine
 * A/B's measured run: --ab-stream SECONDS [--app Desktop] [--ab-menu] [--ab-pacing MODE], and an art:// [link] (the desktop entry's %u when a browser
 * opens one).
 */
internal data class WindowOptions(
    val size: Pair<Int, Int>? = null,
    val fullscreen: Boolean = false,
    val smokeWindow: Boolean = false,
    val abStream: AbStreamOptions? = null,
    val link: String? = null,
) {
    /**
     * One measured stream for the engine A/B: the app named [app] ("Desktop" unless the owner names a game; he allowed Returnal, 2026-12-04) on the paired
     * default PC, with the profile's settings, for [seconds]; then Quit game, the A/B summary in the diagnostic log, and DELOS exits.
     * With [menu] the stream menu opens and closes again and again in the run's second half, to measure the interface's pace over the
     * stream. [pacing] (PreferenceConfiguration.FRAME_PACING_*, -1 the profile's) streams with another Frame pacing mode without
     * touching the stored settings (Android's debug StreamAb.framePacing).
     */
    data class AbStreamOptions(val seconds: Int, val app: String = AB_APP, val menu: Boolean = false, val pacing: Int = -1)

    companion object {
        /** The app an A/B run streams unless another is named. */
        const val AB_APP = "Desktop"

        /** An argument that starts with this is a link to open (Android's art:// intent filter). */
        const val LINK_SCHEME = "art:"

        fun parse(args: Array<String>): WindowOptions {
            var options = WindowOptions()
            var abSeconds: Int? = null
            var abApp = AB_APP
            var abMenu = false
            var abPacing = -1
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
                    "--ab-stream" -> {
                        val seconds = args.getOrNull(++i)?.toIntOrNull() ?: error("--ab-stream needs the stream's length in seconds")
                        require(seconds in 5..3600) { "--ab-stream runs between 5 and 3600 seconds" }
                        abSeconds = seconds
                    }
                    "--app" -> abApp = args.getOrNull(++i) ?: error("Missing value after --app")
                    "--ab-menu" -> abMenu = true
                    "--ab-pacing" -> {
                        abPacing = args.getOrNull(++i)?.toIntOrNull() ?: error("--ab-pacing needs a Frame pacing mode (0 to 5)")
                        require(abPacing in 0..5) { "--ab-pacing takes a Frame pacing mode from 0 to 5" }
                    }
                    else -> {
                        if (!option.startsWith(LINK_SCHEME, ignoreCase = true)) error("Unknown option: $option")
                        options = options.copy(link = option)
                    }
                }
                i++
            }
            val seconds = abSeconds
            if (seconds == null) {
                require(args.none { it == "--app" || it == "--ab-menu" || it == "--ab-pacing" }) { "--app, --ab-menu and --ab-pacing belong to --ab-stream" }
                return options
            }
            // An A/B run streams the desktop and nothing else: it must never start (or quit) a game
            require(abApp.isNotBlank()) { "--app needs an app name" }
            return options.copy(abStream = AbStreamOptions(seconds, abApp, abMenu, abPacing))
        }
    }
}

/**
 * DELOS for Linux's window: the shared shell ([LinuxShell]) in DELOS's own frame ([WindowChrome]), full screen when chosen (F11, the
 * frame's button, remembered) and always in Steam's Big Picture and Game Mode, with the window's input ([LinuxInput]).
 */
fun runLinuxShell(args: Array<String>) {
    val options = WindowOptions.parse(args)
    // One DELOS per user: a second start hands its link (or "come to the front") to the running one and ends. Test runs stay apart.
    val socket = SingleInstance.socketPath()
    val single = options.abStream == null && !options.smokeWindow
    if (single && SingleInstance.forward(socket, options.link)) return
    // Heard from here on, seconds before the window: two starts one after the other were two DELOS. Lines from later starts, kept until
    // the shell exists (on the window's thread)
    var linkTarget: LinuxShell? = null
    val waitingLinks = ArrayList<String>()
    val instance = if (!single) null else SingleInstance.listen(socket) { line ->
        java.awt.EventQueue.invokeLater { linkTarget?.openLink(line) ?: waitingLinks.add(line) }
    }
    // Another start was quicker: it is the running one
    if (single && instance == null && SingleInstance.forward(socket, options.link)) return
    // Beside the rest of the start, so the first frame has the Auto theme's mode mostly without waiting for it (settleTheme)
    val systemTheme = LinuxSystemTheme.start()
    GamescopeLimiter.leave()
    check(!java.awt.GraphicsEnvironment.isHeadless()) { "No graphical session is available. Run DELOS from a desktop session." }
    // Read before anything sets the app language as the JVM's default; under Steam, Steam's own language comes first
    val systemLanguages = SteamLanguage.systemLanguages(Locale.getDefault())
    val dataDir = LinuxDataDirs.data()
    LegacyMigration.run(dataDir)
    val settingsStore = LinuxDesktopSettingsStore()
    val desktopSettings = DesktopSettingsModel(runCatching { settingsStore.load() }.getOrDefault(com.limelight.desktop.storage.LinuxDesktopSettings()), settingsStore::save)
    if (options.fullscreen && !desktopSettings.settings.fullscreen) desktopSettings.toggleFullscreen()
    // Steam trailers in a game's overview play through the system FFmpeg; without it they keep their thumbnails
    com.limelight.desktop.nativeapi.TrailerNative.register()
    // The volume keys change the system's output and show DELOS's dial (VolumeHud); without libpulse they stay the desktop's
    com.limelight.desktop.nativeapi.SystemVolume.start()
    // The stream core's JNI (MoonBridge): the shell reads it before any stream (PreferenceConfiguration, the stream settings), so it
    // is loaded before the shell, as Android loads moonlight-core with the app
    if (com.limelight.desktop.nativeapi.NativeMoonlightCore.load()) {
        // The settings offer Force HEVC / Force AV1 only where this computer decodes them (Android: the decoder list)
        com.limelight.shell.settings.DesktopDecoders.hevc =
            com.limelight.desktop.nativeapi.NativeMoonlightCore.canDecode(com.limelight.nvstream.jni.MoonBridge.VIDEO_FORMAT_H265)
        com.limelight.shell.settings.DesktopDecoders.av1 =
            com.limelight.desktop.nativeapi.NativeMoonlightCore.canDecode(com.limelight.nvstream.jni.MoonBridge.VIDEO_FORMAT_AV1_MAIN8)
        // PyroWave shows where a Vulkan 1.3 device decodes it (Android: PyroWaveRenderer.isAvailable); the probe opens a Vulkan instance
        Thread({
            com.limelight.shell.settings.DesktopDecoders.pyroWave =
                com.limelight.desktop.nativeapi.NativeMoonlightCore.canDecode(com.limelight.nvstream.jni.MoonBridge.VIDEO_FORMAT_PYROWAVE)
        }, "DELOS PyroWave probe").apply { isDaemon = true }.start()
        // The HDR setting shows where the HDR stream window shows HDR10 and the GPU decodes Main10 (Android: the display and the
        // decoder). The probe opens a hidden window and a Vulkan device, so it runs beside the start
        Thread({
            // On SDL's one thread, once the controllers' loop runs it (SdlThread)
            if (!com.limelight.desktop.input.SdlThread.awaitOwner(SDL_THREAD_WAIT_MS)) return@Thread
            val hdr = com.limelight.desktop.nativeapi.NativeHdrPresentation.probe()
            com.limelight.shell.settings.DesktopDecoders.hdr10 = hdr.hdr10
            com.limelight.shell.settings.DesktopDecoders.main10 = hdr.main10Hevc || hdr.main10Av1
            // A desktop (not gamescope) may show HDR streams only in its extended range: the Steam Deck's KDE offers EDR, Game Mode HDR
            com.limelight.shell.settings.DesktopDecoders.hdrEdrNote =
                hdr.hdr10 && !com.limelight.desktop.nativeapi.NativeHdrPresentation.gamescope
        }, "DELOS HDR probe").apply { isDaemon = true }.start()
    }
    // A core that did not load is in NativeLoadFailures: the shell logs and shows it (LinuxShell), a stream start reports it
    // Big Picture / Game Mode: always full screen, the window cannot leave it (WindowChrome.forcedFullscreen); the Display tab then
    // has no "Open in full screen" row
    val forcedFullscreen = WindowChrome.forcedFullscreen()
    com.limelight.shell.settings.DesktopWindow.fullscreenChoice = !forcedFullscreen
    // The stream window fills a fitted picture's bars with Ambient mode on both routes (AmbientPass): Settings → Appearance and the
    // menu's More → Visuals offer it, as Android 7.0 and later do
    com.limelight.shell.settings.DesktopDecoders.ambientFill = true
    // The upscaler (DELOS Pearl, Sharpen only) runs in the DELOS window's GL on SDR streams and in a GL of its own on an HDR stream's
    // window (Android: DelosOutput.isSupported); a window asked to draw without OpenGL has none, and a GL that cannot run it reports
    // the upscaler unavailable during the stream
    com.limelight.shell.settings.DesktopDecoders.delosOutput =
        com.limelight.desktop.nativeapi.VideoPaths.gpuFramesRefusal(System.getenv("SKIKO_RENDER_API") ?: System.getProperty("skiko.renderApi")) == null
    // DELOS Tide runs after it, with its own motion (Android's TideMotion; no desktop GL estimates motion), on the same streams
    com.limelight.shell.settings.DesktopDecoders.frameGeneration = com.limelight.shell.settings.DesktopDecoders.delosOutput
    // An update installed from the app (docs/UPDATES.md, "DELOS for Linux") starts the new DELOS and ends this one: the single instance
    // closes first so the new start does not hand itself over to this one. In Big Picture and Game Mode it only ends: Steam starts it again
    com.limelight.update.Updates.restart = { command ->
        instance?.close()
        if (!forcedFullscreen) runCatching { ProcessBuilder(command).start() }
        kotlin.system.exitProcess(0)
    }
    // Terminated without the window's close (Steam's Exit game in Game Mode, SIGTERM, a logout): a running stream still ends cleanly
    Runtime.getRuntime().addShutdownHook(Thread({
        // First, as in exit(): a start meanwhile is a DELOS of its own
        instance?.close()
        LinuxStreams.endForExit()
    }, "DELOS exit"))
    // Settings greys out DELOS Pearl and DELOS Tide that this GPU cannot fit (GpuFit): its benchmark of their real passes
    com.limelight.binding.video.LinuxGpuBenchmark.install()
    // A player who has DELOS in Steam gets a new release's artwork there
    if (single) SteamArt.refreshLater()
    application {
        val shell = remember {
            LinuxShell(dataDir, LinuxDataDirs.cache(), systemLanguages).also { created ->
                systemTheme?.log()
                created.settleTheme(systemTheme)
                linkTarget = created
                options.link?.let(created::openLink)
                waitingLinks.forEach(created::openLink)
                waitingLinks.clear()
            }
        }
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
            // A start from here on is a DELOS of its own: handed to this one, which may still end its stream for seconds, it opened nothing
            instance?.close()
            // A running stream ends first, as Android's onStop ends it: the PC lets go of every held key and button
            LinuxStreams.endForExit()
            fullscreenRow.close()
            shell.close()
            com.limelight.desktop.nativeapi.SystemVolume.stop()
            systemTheme?.close()
            exitApplication()
        }
        shell.exitApp = ::exit
        // An exception in the window is logged, never shown as a dialog (owner: no crash dialogs)
        @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.ui.window.LocalWindowExceptionHandlerFactory provides androidx.compose.ui.window.WindowExceptionHandlerFactory {
                androidx.compose.ui.window.WindowExceptionHandler { e ->
                    com.limelight.diag.DiagLog.e("Window", "Uncaught exception in the window", e) // l10n-ignore
                }
            },
        ) {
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
            // DELOS_FRAME_LOG=1 or ~/.cache/delos/frame-log (measuring only): the shell's frame intervals every 2 s in the diagnostic log; it keeps every frame drawn
            if (System.getenv("DELOS_FRAME_LOG") == "1" || java.io.File(System.getProperty("user.home"), ".cache/delos/frame-log").exists()) LaunchedEffect(Unit) { ShellFrameLog.run() }
            // KWin owns fullscreen geometry through LinuxWindowMode: Compose's simulated fullscreen can leave the panel visible
            val windowMode = remember(window) { LinuxWindowMode(window, desktopSettings.settings.fullscreen) }
            DisposableEffect(windowMode) {
                shell.toFront = {
                    // A minimised window comes back first: toFront alone leaves it minimised
                    if (window.extendedState and java.awt.Frame.ICONIFIED != 0) window.extendedState = window.extendedState and java.awt.Frame.ICONIFIED.inv()
                    window.toFront()
                    window.requestFocus()
                }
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
            // Sony's PSN sign-in in a window of DELOS (PsDesktopSignIn), as Android's in-app sign-in
            DisposableEffect(window) {
                LinuxPsSignIn.install(window, dark = { shell.dark }) { desktopSettings.settings.fullscreen }
                onDispose { LinuxPsSignIn.uninstall() }
            }
            // The keyboard is the stream's while the mouse is captured or the window is full screen (setMetaKeyCaptureState)
            val keyboardGrab = remember(window) { X11KeyboardGrab.of(window)?.let(::KeyboardGrab) }
            if (keyboardGrab != null) {
                DisposableEffect(keyboardGrab) {
                    val focus = object : java.awt.event.WindowAdapter() {
                        override fun windowGainedFocus(event: java.awt.event.WindowEvent) = keyboardGrab.focus(true)
                        override fun windowLostFocus(event: java.awt.event.WindowEvent) = keyboardGrab.focus(false)
                    }
                    window.addWindowFocusListener(focus)
                    keyboardGrab.focus(window.isFocused)
                    onDispose {
                        window.removeWindowFocusListener(focus)
                        keyboardGrab.release()
                    }
                }
                LaunchedEffect(keyboardGrab) {
                    snapshotFlow { shell.streams.active?.let { it.input.captured || desktopSettings.settings.fullscreen } == true }
                        .collect(keyboardGrab::want)
                }
            }
            with(WindowChrome) {
                Frame(
                    fullscreen = desktopSettings.settings.fullscreen,
                    canLeaveFullscreen = !forcedFullscreen,
                    onToggleFullscreen = { desktopSettings.toggleFullscreen() },
                    onClose = ::exit,
                ) { shell.Content() }
            }
            options.abStream?.let { run ->
                LaunchedEffect(Unit) {
                    val streamed = shell.abStream(run)
                    if (streamed) println("PASS: the A/B stream ran; its [A/B] lines are in the diagnostic log") else System.err.println("FAIL: the A/B stream did not run")
                    exit()
                }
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
}

/** How long the start-up HDR probe waits for SDL's thread (the controllers' loop) to run. */
private const val SDL_THREAD_WAIT_MS = 15_000L
