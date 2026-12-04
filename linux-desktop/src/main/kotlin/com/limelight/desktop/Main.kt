// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import androidx.compose.ui.res.painterResource
import com.limelight.shell.screens.BootContent
import com.limelight.shell.settings.Appearance
import com.limelight.shell.settings.BackgroundKind
import com.limelight.shell.settings.Palette
import com.limelight.shell.ui.*
import com.limelight.desktop.protocol.SelectedApplication
import com.limelight.desktop.input.ControllerAction
import com.limelight.desktop.input.SdlController
import com.limelight.desktop.input.WindowsKeyCode
import com.limelight.desktop.storage.LinuxProfileStore
import com.limelight.desktop.storage.LinuxDesktopSettings
import com.limelight.desktop.storage.LinuxDesktopSettingsStore
import com.limelight.desktop.storage.LinuxKnownHostStore
import com.limelight.desktop.storage.LinuxVideoCodec
import com.limelight.desktop.storage.LinuxDecoderPreference
import com.limelight.desktop.storage.LinuxHostAppCache
import com.limelight.desktop.storage.LinuxHostArtworkStore
import com.limelight.desktop.storage.LinuxHostArtworkCoordinator
import com.limelight.desktop.nativeapi.NativeMoonlightCore
import com.limelight.desktop.nativeapi.NativeMoonlightConnection
import com.limelight.desktop.streaming.MoonlightQtWorker
import com.limelight.desktop.nativeapi.LinuxGraphicsDiagnostics
import com.limelight.desktop.nativeapi.NativeGraphicsProbe
import com.limelight.desktop.nativeapi.GraphicsRequest
import com.limelight.desktop.nativeapi.VideoDecoderBackend
import com.limelight.desktop.nativeapi.StreamTerminationGate
import com.limelight.desktop.nativeapi.FfmpegVideoRenderer
import com.limelight.desktop.nativeapi.NativeConnectionListener
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import org.jetbrains.skia.Image
import java.nio.file.Path
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardOpenOption.READ
import kotlin.io.path.writeBytes
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.draw.drawWithContent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.withContext
import com.limelight.desktop.discovery.LinuxHostDiscovery
import com.limelight.desktop.discovery.GameStreamHostProbe
import com.limelight.desktop.discovery.combineGameStreamHosts
import com.limelight.desktop.protocol.LinuxClientIdentity
import com.limelight.desktop.protocol.LinuxGameStreamTransport
import com.limelight.desktop.protocol.LinuxHostCertificateStore
import com.limelight.desktop.protocol.pairingFailureMessage
import com.limelight.desktop.protocol.pairingStateMessage
import com.limelight.nvstream.http.PairingManager
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.TimeoutCancellationException
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicBoolean

private fun workerFailureMessage(logFile: Path): String? = runCatching {
    if (!Files.isRegularFile(logFile)) return@runCatching null
    val size = Files.size(logFile)
    val offset = (size - MAX_WORKER_LOG_TAIL_BYTES).coerceAtLeast(0)
    val buffer = ByteBuffer.allocate((size - offset).toInt())
    FileChannel.open(logFile, READ).use { channel ->
        channel.position(offset)
        while (buffer.hasRemaining() && channel.read(buffer) > 0) Unit
    }
    buffer.flip()
    val text = StandardCharsets.UTF_8.decode(buffer).toString()
    Regex("DELOS_STREAM_ERROR:([^\\r\\n\\\"]+)").findAll(text).lastOrNull()?.groupValues?.get(1)
        ?.replace(Regex("[\\p{Cntrl}]+"), " ")?.trim()?.take(MAX_WORKER_ERROR_LENGTH)
}.getOrNull()

private const val MAX_WORKER_LOG_TAIL_BYTES = 1024 * 1024L
private const val MAX_WORKER_ERROR_LENGTH = 500

internal fun initialDesktopScreen(initiallyDevices: Boolean, pairedHostAvailable: Boolean): DesktopScreen =
    if (initiallyDevices || pairedHostAvailable) DesktopScreen.DEVICES else DesktopScreen.BOOT

data class DesktopOptions(
    val width: Int = 1280, val height: Int = 720,
    val appearance: Appearance = Appearance(),
    val render: Path? = null,
    val fullscreen: Boolean = false,
    val smokeWindow: Boolean = false,
    val homePreview: Boolean = false,
    val devicesPreview: Boolean = false,
    val appearanceOverrides: Set<String> = emptySet(),
    val streamSettings: LinuxDesktopSettings = LinuxDesktopSettings(),
) {
    companion object {
        fun parse(args: Array<String>): DesktopOptions {
            var result = DesktopOptions()
            val appearanceOverrides = mutableSetOf<String>()
            var i = 0
            fun value(): String = args.getOrNull(++i) ?: error("Missing value after ${args[i - 1]}")
            while (i < args.size) {
                when (val option = args[i]) {
                    "--render" -> result = result.copy(render = Path.of(value()))
                    "--size" -> {
                        val parts = value().split('x')
                        require(parts.size == 2) { "Size must be WIDTHxHEIGHT" }
                        val w = parts[0].toInt(); val h = parts[1].toInt()
                        require(w in 640..3840 && h in 360..2160) { "Size must be between 640x360 and 3840x2160" }
                        result = result.copy(width = w, height = h)
                    }
                    "--palette" -> { appearanceOverrides += "palette"; result = result.copy(appearance = result.appearance.copy(palette = Palette.valueOf(value().uppercase()))) }
                    "--background" -> { appearanceOverrides += "background"; result = result.copy(appearance = result.appearance.copy(background = BackgroundKind.valueOf(value().uppercase()))) }
                    "--light" -> { appearanceOverrides += "dark"; result = result.copy(appearance = result.appearance.copy(dark = false)) }
                    "--reduced-motion" -> { appearanceOverrides += "reducedMotion"; result = result.copy(appearance = result.appearance.copy(reducedMotion = true)) }
                    "--fullscreen" -> result = result.copy(fullscreen = true)
                    "--smoke-window" -> result = result.copy(smokeWindow = true)
                    "--home-preview" -> result = result.copy(homePreview = true)
                    "--devices-preview" -> result = result.copy(devicesPreview = true)
                    else -> error("Unknown option: $option")
                }
                i++
            }
            require(result.appearance.background in setOf(BackgroundKind.CONTOUR, BackgroundKind.NEBULA, BackgroundKind.PLASMA, BackgroundKind.LAVA, BackgroundKind.CAUSTICS, BackgroundKind.BOKEH, BackgroundKind.ORBIT, BackgroundKind.STILL)) { "This background is not yet ported" }
            return result.copy(appearanceOverrides = appearanceOverrides)
        }
    }
}

fun main(args: Array<String>) {
    val processStartNanos = System.nanoTime()
    fun startupTiming(stage: String) {
        val elapsedMs = (System.nanoTime() - processStartNanos) / 1_000_000
        val firstFrameStatus = if (stage == "first Compose frame callback") {
            "; interactive target <5000ms ${if (elapsedMs < 5_000) "met" else "missed"}"
        } else ""
        System.err.println("[DELOS startup] $stage at ${elapsedMs}ms$firstFrameStatus")
    }
    startupTiming("JVM entered MainKt")
    if ("--process-builder-smoke" in args) {
        val process = ProcessBuilder("/bin/sh", "-c", "printf 'child-process-ok\\n'")
            .redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        val status = process.waitFor()
        check(status == 0 && output.trim() == "child-process-ok") {
            "ProcessBuilder smoke failed: exit=$status output=${output.trim()}"
        }
        println("PASS: bundled-runtime ProcessBuilder launched jspawnhelper child successfully")
        return
    }
    if ("--bundle-smoke" in args) {
        check(NativeMoonlightCore.loadBundled()) { "Bundled DELOS Moonlight libraries failed to load from the XDG cache" }
        check(SdlController.initializeBundled()) { "Bundled SDL controller adapter failed to load or initialize" }
        try {
            val probe = NativeMoonlightCore.probe()
            repeat(3) { SdlController.pollOnce() }
            println("PASS: packaged JNI bridge loaded its adjacent Moonlight core; ${probe.stages.size} core stages available; SDL initialized with ${SdlController.connectedControllers()} controller(s)")
        } finally { SdlController.close() }
        return
    }
    if ("--controller-smoke" in args) {
        check(SdlController.initialize()) { "The SDL2 controller library failed to load or initialize" }
        try {
            repeat(4) { SdlController.pollOnce() }
            println("PASS: SDL2 initialized and polled; ${SdlController.connectedControllers()} mapped game controller(s) connected")
        } finally { SdlController.close() }
        return
    }
    if ("--core-smoke" in args) {
        val probe = NativeMoonlightCore.probe()
        println("PASS: moonlight-common-c JNI bridge called ${probe.stages.size} stage names, launch query parameters, and clock ${probe.firstClockMillis} -> ${probe.secondClockMillis} ms")
        return
    }
    if ("--connection-smoke" in args) {
        println("PASS: moonlight-common-c ${NativeMoonlightCore.connectionSmoke()}")
        return
    }
    if (args.firstOrNull() == "--video-smoke") {
        require(args.size in 3..4 && (args.size == 3 || args[3] == "--software")) {
            "Usage: --video-smoke h264|hevc ANNEX_B_FILE [--software]"
        }
        val format = when (args[1].lowercase()) {
            "h264" -> NativeMoonlightConnection.VIDEO_FORMAT_H264
            "hevc", "h265" -> NativeMoonlightConnection.VIDEO_FORMAT_H265
            else -> error("Video smoke codec must be h264 or hevc")
        }
        val samplePath = Path.of(args[2])
        require(java.nio.file.Files.size(samplePath) in 1..(32L * 1024 * 1024)) { "Video smoke input must be 1 byte to 32 MiB" }
        val forceSoftware = args.size == 4
        val result = NativeMoonlightCore.videoSmoke(format, java.nio.file.Files.readAllBytes(samplePath), forceSoftware)
        println("PASS: FFmpeg decoded local ${args[1].uppercase()} sample $result")
        return
    }
    if ("--graphics-diagnostics" in args || "--graphics-benchmark" in args) {
        val sizeIndex = args.indexOf("--size")
        val dimensions = if (sizeIndex >= 0) args.getOrNull(sizeIndex + 1)?.split('x') else null
        require(dimensions == null || dimensions.size == 2) { "Graphics diagnostic size must be WIDTHxHEIGHT" }
        val width = dimensions?.get(0)?.toIntOrNull() ?: 1920
        val height = dimensions?.get(1)?.toIntOrNull() ?: 1080
        val fpsIndex = args.indexOf("--fps")
        val fps = if (fpsIndex >= 0) args.getOrNull(fpsIndex + 1)?.toIntOrNull() ?: error("FPS must be an integer") else 60
        require(width in 64..8192 && height in 64..8192 && fps in 1..240) { "Graphics benchmark dimensions/FPS are out of range" }
        println(LinuxGraphicsDiagnostics.report(width = width, height = height, fps = fps))
        return
    }
    if ("--audio-smoke" in args) {
        require(args.size == 1) { "Usage: --audio-smoke" }
        println("PASS: generated Opus decoder smoke ${NativeMoonlightCore.audioSmoke()}")
        return
    }
    if ("--discovery-smoke" in args) {
        val discovery = LinuxHostDiscovery()
        try {
            discovery.start()
            Thread.sleep(5_000)
            println("PASS: GameStream mDNS listener started; ${discovery.hosts.value.size} compatible host(s) validated")
        } finally { discovery.close() }
        return
    }
    if (args.firstOrNull() == "--transport-diagnostics") {
        require(args.size == 2) { "Usage: --transport-diagnostics REQUEST_COUNT (uses the saved Lees-Pc pairing)" }
        val requestCount = args[1].toInt().also { require(it in 20..100) { "Request count must be 20..100" } }
        System.setProperty("delos.transport.traceConnections", "true")
        val host = LinuxKnownHostStore().load().firstOrNull { it.displayName.equals("Lees-Pc", ignoreCase = true) }
            ?: error("No saved Lees-Pc host was found; diagnostics will not create or replace pairing data")
        val certificate = LinuxHostCertificateStore().load(host)
            ?: error("The saved Lees-Pc certificate pin is unavailable; diagnostics will not pair or replace it")
        val identity = LinuxClientIdentity()
        val transport = LinuxGameStreamTransport(host.addresses.first(), host.port, identity,
            pinnedServerCertificate = certificate, initialHttpsPort = host.httpsPort)
        try {
            var successes = 0
            repeat(requestCount) { index ->
                val started = System.nanoTime()
                try {
                    val xml = transport.serverInfo()
                    val paired = transport.extractXmlString(xml, "PairStatus", false) == "1"
                    check(paired) { "Pinned HTTPS did not confirm this saved client identity as paired" }
                    successes++
                    println("[DELOS transport diagnostic] serverinfo ${index + 1}/$requestCount OK ${(System.nanoTime() - started) / 1_000_000} ms PairStatus=1")
                } catch (failure: Exception) {
                    println("[DELOS transport diagnostic] serverinfo ${index + 1}/$requestCount FAILED ${(System.nanoTime() - started) / 1_000_000} ms: ${failure.message ?: failure.javaClass.simpleName}")
                }
            }
            check(successes > 0) { "No authenticated serverinfo request succeeded; applist/artwork were not attempted" }
            if (successes != requestCount) {
                val started = System.nanoTime()
                transport.serverInfo()
                println("[DELOS transport diagnostic] authenticated serverinfo recovery ${(System.nanoTime() - started) / 1_000_000} ms")
            }
            val listStarted = System.nanoTime()
            val apps = transport.appList()
            println("[DELOS transport diagnostic] authenticated applist OK ${(System.nanoTime() - listStarted) / 1_000_000} ms; ${apps.size} application(s)")
            val app = apps.firstOrNull { it.name.contains("Cemu", ignoreCase = true) } ?: apps.firstOrNull()
            if (app == null) {
                println("[DELOS transport diagnostic] artwork skipped: host returned no applications")
            } else {
                val artStarted = System.nanoTime()
                val bytes = transport.appBoxArt(app)
                println("[DELOS transport diagnostic] authenticated artwork OK ${(System.nanoTime() - artStarted) / 1_000_000} ms; appId=${app.id}; ${bytes.size} bytes")
            }
            println("[DELOS transport diagnostic] sequential serverinfo success=$successes/$requestCount; existing paired identity and pinned host certificate were used")
        } finally { transport.close() }
        return
    }
    if ("--help" in args) {
        println("DELOS Linux UI preview: --render FILE.png --size WIDTHxHEIGHT --palette NAME --background NAME --light --reduced-motion --fullscreen --smoke-window --home-preview --devices-preview --controller-smoke --core-smoke --bundle-smoke --connection-smoke --video-smoke h264|hevc FILE [--software] --audio-smoke --discovery-smoke --graphics-diagnostics [--size WIDTHxHEIGHT --fps N] --graphics-benchmark --transport-diagnostics COUNT")
        return
    }
    var options = DesktopOptions.parse(args)
    startupTiming("desktop options parsed")
    val streamEngine = System.getenv("DELOS_STREAM_ENGINE") ?: "moonlight-qt-worker"
    if (streamEngine == "native") {
        System.err.println("[DELOS graphics] ${LinuxGraphicsDiagnostics.report().replace("\n", "; ")}")
    } else {
        System.err.println("[DELOS graphics] legacy graphics probes skipped for bundled streaming worker (DELOS_STREAM_ENGINE=$streamEngine)")
    }
    var initialKnownHosts: List<com.limelight.desktop.discovery.LinuxDiscoveredHost> = emptyList()
    var pairedHostAvailable = false
    if (options.render == null) {
        var configLoadStarted = System.nanoTime()
        val store = LinuxProfileStore()
        if (store.profiles().current == null) store.create("Player")
        store.profiles().current?.let { profile ->
            val saved = store.appearance(profile.id)
            val merged = saved.copy(
                palette = if ("palette" in options.appearanceOverrides) options.appearance.palette else saved.palette,
                background = if ("background" in options.appearanceOverrides) options.appearance.background else saved.background,
                dark = if ("dark" in options.appearanceOverrides) options.appearance.dark else saved.dark,
                reducedMotion = if ("reducedMotion" in options.appearanceOverrides) options.appearance.reducedMotion else saved.reducedMotion,
            )
            options = options.copy(appearance = merged)
        }
        startupTiming("profile appearance loaded in ${(System.nanoTime() - configLoadStarted) / 1_000_000}ms")
        configLoadStarted = System.nanoTime()
        val streamSettings = LinuxDesktopSettingsStore().load()
        options = options.copy(streamSettings = streamSettings, fullscreen = options.fullscreen || streamSettings.fullscreen)
        startupTiming("desktop settings loaded in ${(System.nanoTime() - configLoadStarted) / 1_000_000}ms")
        configLoadStarted = System.nanoTime()
        val knownHosts = LinuxKnownHostStore().load()
        initialKnownHosts = knownHosts
        startupTiming("${knownHosts.size} saved host records loaded in ${(System.nanoTime() - configLoadStarted) / 1_000_000}ms")
        configLoadStarted = System.nanoTime()
        val certificateStore = LinuxHostCertificateStore()
        pairedHostAvailable = knownHosts.any { host -> runCatching { certificateStore.load(host) != null }.getOrDefault(false) }
        startupTiming("saved pairing identities checked in ${(System.nanoTime() - configLoadStarted) / 1_000_000}ms")
    }
    options.render?.let { path ->
        System.setProperty("java.awt.headless", "true")
        path.toAbsolutePath().parent.toFile().mkdirs()
            path.writeBytes(renderPreview(options))
            val rendered = when { options.devicesPreview -> "devices"; options.homePreview -> "home"; else -> "boot" }
            println("Rendered original DELOS $rendered preview to $path (${options.width}x${options.height})")
        return
    }
    check(!java.awt.GraphicsEnvironment.isHeadless()) {
        "No graphical session is available. Run from a terminal in KDE Plasma, or use --render FILE.png."
    }
    startupTiming("launching Compose application")
    application {
        val firstFrame = remember { CompletableDeferred<Unit>() }
        val windowMapped = remember { CompletableDeferred<Boolean>() }
        val firstFrameLogged = remember { AtomicBoolean(false) }
        var closeRequest by remember { mutableIntStateOf(0) }
        val desktopSettingsStore = remember { LinuxDesktopSettingsStore() }
        val desktopSettings = remember {
            DesktopSettingsModel(options.streamSettings.copy(fullscreen = options.fullscreen), desktopSettingsStore::save)
        }
        // KWin owns fullscreen geometry through LinuxWindowMode. Compose/AWT's
        // simulated fullscreen can leave the Plasma panel and decorations visible.
        val state = rememberWindowState(width = options.width.dp, height = options.height.dp)
        val firstCompositionLogged = remember { AtomicBoolean(false) }
        val firstDrawStartLogged = remember { AtomicBoolean(false) }
        Window(onCloseRequest = { closeRequest++ }, title = "DELOS 1.3.3 — Linux", state = state,
            icon = painterResource("delos-icon.png"),
            onPreviewKeyEvent = {
                if (it.key == Key.F11) {
                    if (it.type == KeyEventType.KeyUp) desktopSettings.toggleFullscreen()
                    true
                } else false
            },
        ) {
            val windowMode = remember(window) { LinuxWindowMode(window, desktopSettings.settings.fullscreen) }
            DisposableEffect(windowMode) { onDispose { windowMode.close() } }
            LaunchedEffect(desktopSettings.settings.fullscreen) {
                windowMode.setFullscreen(desktopSettings.settings.fullscreen)
            }
            DesktopPreview(options, animate = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused,
                initialKnownHosts = initialKnownHosts, pairedHostAvailable = pairedHostAvailable, discoveryEnabled = true,
                onComposition = { if (firstCompositionLogged.compareAndSet(false, true)) startupTiming("first Compose composition committed") },
                onDrawStart = { if (firstDrawStartLogged.compareAndSet(false, true)) startupTiming("first Compose/Skia draw started") },
                onFrame = {
                    firstFrame.complete(Unit)
                    if (firstFrameLogged.compareAndSet(false, true)) startupTiming("first Compose frame callback")
                },
                desktopSettings = desktopSettings,
                onExternalStreamWindowVisibility = windowMode::onExternalStreamVisibility,
                onExit = { exitApplication() },
                exitRequest = closeRequest)
            LaunchedEffect(Unit) {
                val visible = kotlinx.coroutines.withTimeoutOrNull(12_000) {
                    firstFrame.await()
                    while (!window.isShowing) kotlinx.coroutines.delay(16)
                    true
                } == true
                windowMapped.complete(visible)
                if (visible) {
                    startupTiming("AWT window became visible")
                } else {
                    System.err.println("[DELOS startup] AWT window was not mapped within 12000ms")
                }
            }
            if (options.smokeWindow) LaunchedEffect(Unit) {
                if (windowMapped.await()) {
                    println("PASS: desktop window drew and mapped its first frame")
                } else {
                    System.err.println("FAIL: first frame/window mapping did not complete within 12 seconds")
                }
                exitApplication()
            }
        }
    }
}

@Composable
fun DesktopPreview(options: DesktopOptions, animate: Boolean = true, onFrame: () -> Unit = {}, onComposition: () -> Unit = {}, onDrawStart: () -> Unit = {}, initiallyHome: Boolean = options.homePreview, initiallyDevices: Boolean = options.devicesPreview, pairedHostAvailable: Boolean = false, initialKnownHosts: List<com.limelight.desktop.discovery.LinuxDiscoveredHost> = emptyList(), discoveryEnabled: Boolean = false, discoveredHosts: List<com.limelight.desktop.discovery.LinuxDiscoveredHost>? = null, pairingEnabled: Boolean = discoveredHosts == null, desktopSettings: DesktopSettingsModel = remember { DesktopSettingsModel(options.streamSettings, LinuxDesktopSettingsStore()::save) }, onExternalStreamWindowVisibility: (Boolean) -> Unit = {}, onExit: () -> Unit = {}, exitRequest: Int = 0) {
    var appearance by remember { mutableStateOf(options.appearance) }
    val profileStore = remember { LinuxProfileStore() }
    var profileState by remember {
        val started = System.nanoTime()
        mutableStateOf(profileStore.profiles().also {
            System.err.println("[DELOS startup] Compose profile model loaded in ${(System.nanoTime() - started) / 1_000_000}ms")
        })
    }
    fun updateAppearance(updated: Appearance) {
        appearance = updated
        profileStore.saveAppearance(updated)
    }
    val streamSettings = desktopSettings.settings
    val colors = animateDelosColors(delosColors(appearance, null))
    val haze = remember { HazeState() }
    var showNotice by remember { mutableStateOf(false) }
    var showExitConfirmation by remember { mutableStateOf(false) }
    val knownHostStore = remember { LinuxKnownHostStore() }
    val hostCertificates = remember { LinuxHostCertificateStore() }
    var savedHosts by remember { mutableStateOf(initialKnownHosts) }
    var showHome by remember { mutableStateOf(initiallyHome) }
    var screen by remember { mutableStateOf(initialDesktopScreen(initiallyDevices, pairedHostAvailable)) }
    var selectedHost by remember { mutableStateOf<com.limelight.desktop.discovery.LinuxDiscoveredHost?>(null) }
    var pin by remember { mutableStateOf("") }
    var pairingAttempt by remember { mutableIntStateOf(0) }
    var pairMessage by remember { mutableStateOf<String?>(null) }
    var pairing by remember { mutableStateOf(false) }
    var appMessage by remember { mutableStateOf<String?>(null) }
    var loadedApps by remember { mutableStateOf<List<LinuxGameStreamTransport.GameStreamApp>>(emptyList()) }
    var loadingApps by remember { mutableStateOf(false) }
    var selectedAppId by remember { mutableStateOf<Int?>(null) }
    var runningAppId by remember { mutableStateOf<Int?>(null) }
    var runningAppUuid by remember { mutableStateOf("") }
    var pendingGameSwitch by remember { mutableStateOf<Pair<Int, LinuxGameStreamTransport.ExistingGameConflictException>?>(null) }
    var activeHostTransport by remember { mutableStateOf<LinuxGameStreamTransport?>(null) }
    var streamRenderer by remember { mutableStateOf<FfmpegVideoRenderer?>(null) }
    var streamStopping by remember { mutableStateOf(false) }
    val streamStatus = remember { kotlinx.coroutines.flow.MutableStateFlow("Preparing the GameStream session…") }
    val visibleStreamStatus by streamStatus.collectAsState()
    val nativeConnection = remember { AtomicReference<NativeMoonlightConnection?>(null) }
    val moonlightWorkerSession = remember { AtomicReference<MoonlightQtWorker.Session?>(null) }
    var streamJob by remember { mutableStateOf<Job?>(null) }
    val coroutineScope = rememberCoroutineScope()
    var libraryLoadJob by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(exitRequest) { if (exitRequest > 0) showExitConfirmation = true }
    val desktopWindowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(desktopWindowFocused, screen) {
        if (!desktopWindowFocused && screen == DesktopScreen.STREAM) nativeConnection.get()?.releaseForwardedInput()
    }
    val hostArtworkCoordinator = remember { LinuxHostArtworkCoordinator() }
    fun disconnectStream(reason: String = "explicit disconnect") {
        if (streamStopping) return
        moonlightWorkerSession.getAndSet(null)?.let { worker ->
            System.err.println("[DELOS stream ${java.time.Instant.now()}] stopping Moonlight Qt worker: reason=$reason log=${worker.logFile}")
            streamStopping = true
            screen = DesktopScreen.APPS
            SdlController.setStreamingForwarding(false)
            coroutineScope.launch(IO) {
                runCatching { worker.close() }
                selectedHost?.key?.let(hostArtworkCoordinator::resumeLibrary)
                withContext(Dispatchers.Main) { streamStopping = false }
            }
            return
        }
        System.err.println("[DELOS stream ${java.time.Instant.now()}] disconnect requested: reason=$reason screen=$screen")
        val artworkHostKey = selectedHost?.key
        val renderer = streamRenderer
        val connection = nativeConnection.getAndSet(null)
        val launchJob = streamJob
        streamStopping = true
        renderer?.stopVideo()
        screen = DesktopScreen.APPS
        System.err.println("[DELOS stream ${java.time.Instant.now()}] host library state requested immediately; frame buffers remain retained until native stop and Compose detachment")
        if (connection == null) launchJob?.cancel()
        SdlController.setStreamingForwarding(false)
        coroutineScope.launch(IO) {
            try { connection?.close(reason) }
            catch (failure: Exception) {
                System.err.println("[DELOS stream] native shutdown reported ${failure.javaClass.simpleName}: ${failure.message ?: "no message"}")
            } finally {
                launchJob?.cancel()
                renderer?.cleanupVideo()
            }
            artworkHostKey?.let {
                hostArtworkCoordinator.resumeLibrary(it)
                System.err.println("[DELOS artwork ${java.time.Instant.now()}] resumed background artwork after native shutdown completed")
            }
            withContext(Dispatchers.Main) {
                if (streamRenderer === renderer) streamRenderer = null
                streamStopping = false
                System.err.println("[DELOS stream ${java.time.Instant.now()}] client shutdown complete; host library is ready")
            }
        }
    }
    fun exitDelos() {
        showExitConfirmation = false
        coroutineScope.launch(IO) {
            runCatching { activeHostTransport?.close() }
            runCatching { nativeConnection.getAndSet(null)?.close("Exit DELOS confirmation") }
            streamJob?.cancel()
            SdlController.setStreamingForwarding(false)
            runCatching { streamRenderer?.cleanupVideo() }
            streamRenderer = null
            selectedHost?.key?.let(hostArtworkCoordinator::resumeLibrary)
            withContext(Dispatchers.Main) { onExit() }
        }
    }
    var discoveryError by remember { mutableStateOf<String?>(null) }
    val discovery = remember { LinuxHostDiscovery() }
    val hosts by discovery.hosts.collectAsState()
    val hostAppCache = remember { LinuxHostAppCache() }
    val hostArtworkStore = remember { LinuxHostArtworkStore() }
    var hostArtworkByAppId by remember(selectedHost?.key) { mutableStateOf<Map<Int, ImageBitmap>>(emptyMap()) }
    LaunchedEffect(screen, selectedHost?.key, loadedApps, streamStopping, selectedAppId) {
        val host = selectedHost
        if (screen != DesktopScreen.APPS || streamStopping || host == null || loadedApps.isEmpty()) {
            if (screen != DesktopScreen.APPS || host == null) hostArtworkByAppId = emptyMap()
            return@LaunchedEffect
        }
        val hostKey = host.key
        hostArtworkByAppId = hostArtworkByAppId.filterKeys { id -> loadedApps.any { it.id == id } }
        // Load actual host box art independently of focus so the entire library
        // fills in progressively. The shared coordinator caps traffic and lets
        // launch/session control preempt these background requests.
        kotlinx.coroutines.delay(120)
        val wanted = artworkWindow(loadedApps.map { it.id }, selectedAppId)
        supervisorScope {
            loadedApps.filter { it.id in wanted && it.id !in hostArtworkByAppId }.sortedBy { if (it.id == selectedAppId) 0 else 1 }.chunked(2).forEach { batch ->
                kotlinx.coroutines.coroutineScope {
                batch.forEach { app ->
                launch {
                    try {
                        val artwork = withContext(IO) {
                            val bytes = hostArtworkStore.load(host, app.id) ?: run {
                                val certificate = hostCertificates.load(host)
                                    ?: error("Pair with this host before loading its artwork")
                                val transport = LinuxGameStreamTransport(
                                    host.addresses.first(), host.port, LinuxClientIdentity(),
                                    pinnedServerCertificate = certificate, initialHttpsPort = host.httpsPort,
                                )
                                try {
                                    hostArtworkCoordinator.withArtwork(hostKey, transport::close) {
                                        transport.serverInfo()
                                        transport.appBoxArt(app).also { hostArtworkStore.save(host, app.id, it) }
                                    }
                                } finally { transport.close() }
                            } ?: return@withContext null
                            withContext(ArtworkDecode.dispatcher) {
                            decodeLibraryImage(bytes, "cover")
                            }
                        }
                        if (artwork != null && selectedHost?.key == hostKey && screen == DesktopScreen.APPS) {
                            hostArtworkByAppId = (hostArtworkByAppId + (app.id to artwork)).entries.toList().takeLast(48).associate { it.toPair() }
                        }
                    } catch (failure: Exception) {
                        if (failure is kotlinx.coroutines.CancellationException) throw failure
                        System.err.println("[DELOS artwork] no host box art for appId=${app.id}; using original DELOS fallback art (${failure.message ?: failure.javaClass.simpleName})")
                    }
                }
            }
        }
        }
        }
    }
    val libraryArtwork = remember { LibraryArtwork() }
    DisposableEffect(libraryArtwork, screen, selectedHost?.key, selectedAppId, streamStopping) {
        onDispose { libraryArtwork.cancel() }
    }
    var presentations by remember(selectedHost?.key) { mutableStateOf<Map<Int, LibraryPresentation>>(emptyMap()) }
    LaunchedEffect(screen, selectedHost?.key, selectedAppId, streamStopping) {
        if (screen != DesktopScreen.APPS || streamStopping) return@LaunchedEffect
        val app = loadedApps.firstOrNull { it.id == selectedAppId } ?: return@LaunchedEffect
        if (app.id in presentations) return@LaunchedEffect
        kotlinx.coroutines.delay(250)
        try {
            val hostKey = selectedHost?.key ?: return@LaunchedEffect
            val data = withContext(IO) { hostArtworkCoordinator.withArtwork(hostKey, libraryArtwork::cancel) { libraryArtwork.load(app.name) } }
            if (data != null) {
                val result = withContext(ArtworkDecode.dispatcher) { data.decode() }
                presentations = (presentations + (app.id to result)).entries.toList().takeLast(4).associate { it.toPair() }
            }
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            // Never log provider URLs, keys or response bodies; Sunshine remains available.
            presentations = presentations + (app.id to LibraryPresentation())
        }
    }
    fun loadHostApps(host: com.limelight.desktop.discovery.LinuxDiscoveredHost) {
        if (loadingApps || libraryLoadJob?.isActive == true) return
        val cachedApps = runCatching { hostAppCache.load(host) }.getOrNull().orEmpty()
        screen = DesktopScreen.APPS
        loadedApps = cachedApps
        // Keep the selected identity while refreshing; cached list positions are not identities.
        loadingApps = true
        appMessage = if (cachedApps.isEmpty()) "Verifying the saved client certificate and loading the host's apps…"
            else "Verifying the saved client certificate and refreshing ${cachedApps.size} cached app(s)…"
        val operation = coroutineScope.launch(start = CoroutineStart.LAZY) {
            val transport = LinuxGameStreamTransport(
                host.addresses.first(), host.port, LinuxClientIdentity(),
                pinnedServerCertificate = runCatching { hostCertificates.load(host) }.getOrNull(),
                initialHttpsPort = host.httpsPort,
            )
            activeHostTransport = transport
            try {
                val (apps, activeState) = withTimeout(HOST_APP_LIBRARY_TIMEOUT_MS) {
                    withContext(IO) {
                        val certificate = hostCertificates.load(host)
                            ?: error("Pair with this host before loading its app list")
                        transport.setServerCert(certificate)
                        val info = transport.serverInfo()
                        transport.appList() to (transport.currentGameId(info) to transport.currentGameUuid(info))
                    }
                }
                withContext(IO) { runCatching { hostAppCache.save(host, apps) } }
                if (screen == DesktopScreen.APPS && selectedHost?.key == host.key) {
                    loadedApps = apps
                    runningAppId = activeState.first.takeIf { it != 0 }
                    runningAppUuid = activeState.second
                    appMessage = if (apps.isEmpty()) "The authenticated host returned no launchable apps." else null
                }
            } catch (failure: TimeoutCancellationException) {
                if (screen == DesktopScreen.APPS && selectedHost?.key == host.key) {
                    loadedApps = cachedApps
                    runningAppId = null
                    runningAppUuid = ""
                    appMessage = if (cachedApps.isEmpty()) "Loading the host's apps timed out. Retry or go back to the PC."
                        else "Refreshing the host's apps timed out. Showing the last successfully loaded library."
                }
            } catch (failure: Exception) {
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                if (screen == DesktopScreen.APPS && selectedHost?.key == host.key) {
                    loadedApps = cachedApps
                    appMessage = if (cachedApps.isEmpty()) "Could not verify the paired host or load its apps: ${failure.message ?: failure.javaClass.simpleName}"
                        else "Could not refresh the host's apps: ${failure.message ?: failure.javaClass.simpleName}. Showing the last successfully loaded library."
                }
            } finally {
                transport.close()
                if (activeHostTransport === transport) activeHostTransport = null
                if (libraryLoadJob === coroutineContext[Job]) {
                    libraryLoadJob = null
                    loadingApps = false
                }
            }
        }
        libraryLoadJob = operation
        operation.start()
    }
    LaunchedEffect(screen, selectedHost?.key, pairingAttempt) {
        if (!pairingEnabled || screen != DesktopScreen.PAIR) return@LaunchedEffect
        val host = selectedHost ?: run { screen = DesktopScreen.DEVICES; return@LaunchedEffect }
        val pairingPin = pin
        if (!pairingPin.matches(Regex("[0-9]{4}"))) {
            pairing = false
            pairMessage = "Could not generate a four-digit PIN. Try pairing again."
            return@LaunchedEffect
        }
        val transport = LinuxGameStreamTransport(
            host.addresses.first(), host.port, LinuxClientIdentity(),
            pinnedServerCertificate = runCatching { hostCertificates.load(host) }.getOrNull(),
            initialHttpsPort = host.httpsPort,
        )
        activeHostTransport = transport
        pairing = true
        pairMessage = "Waiting for ${host.displayName}. Enter the displayed PIN on the host."
        try {
            val outcome = withContext(IO) { transport.pair(transport.serverInfo(), pairingPin) }
            if (outcome.state == PairingManager.PairState.PAIRED) {
                val certificate = checkNotNull(outcome.serverCertificate) { "The host did not provide a certificate to pin" }
                withContext(IO) {
                    hostCertificates.save(host, certificate)
                    knownHostStore.add(host.copy(paired = true, online = true))
                }
                savedHosts = knownHostStore.load()
                pairMessage = pairingStateMessage(host.displayName, outcome.state)
                try {
                    loadingApps = true
                    val apps = withTimeout(HOST_APP_LIBRARY_TIMEOUT_MS) {
                        withContext(IO) {
                            transport.serverInfo()
                            transport.appList()
                        }
                    }
                    withContext(IO) { runCatching { hostAppCache.save(host, apps) } }
                    loadedApps = apps
                    appMessage = if (apps.isEmpty()) "Paired successfully. This host returned no launchable apps." else null
                } catch (_: TimeoutCancellationException) {
                    loadedApps = runCatching { hostAppCache.load(host) }.getOrNull().orEmpty()
                    appMessage = if (loadedApps.isEmpty()) "Pairing succeeded, but loading the host's apps timed out. Retry from the Game Library."
                        else "Pairing succeeded, but refreshing timed out. Showing the last successfully loaded library."
                } catch (failure: Exception) {
                    if (failure is kotlinx.coroutines.CancellationException) throw failure
                    loadedApps = emptyList()
                    appMessage = "Paired successfully, but could not load the host's apps: ${failure.message ?: failure.javaClass.simpleName}"
                } finally {
                    loadingApps = false
                }
                selectedAppId = null
                screen = DesktopScreen.APPS
            } else {
                pairMessage = pairingStateMessage(host.displayName, outcome.state)
            }
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            pairMessage = pairingFailureMessage(host.displayName, failure)
        } finally {
            pairing = false
            if (screen != DesktopScreen.PAIR) pin = ""
            transport.close()
            if (activeHostTransport === transport) activeHostTransport = null
        }
    }
    val visibleHosts = discoveredHosts ?: combineGameStreamHosts(hosts, savedHosts) { host ->
        runCatching { hostCertificates.load(host) != null }.getOrDefault(false)
    }
    LaunchedEffect(screen, discoveryEnabled) {
        if (!discoveryEnabled) return@LaunchedEffect
        if (screen == DesktopScreen.DEVICES) {
            discoveryError = null
            try { withContext(IO) { discovery.start() } }
            catch (failure: Exception) { discoveryError = failure.message ?: failure.javaClass.simpleName }
        } else withContext(IO) { discovery.stop() }
    }
    DisposableEffect(discovery) { onDispose { discovery.close() } }
    DisposableEffect(nativeConnection) {
        onDispose {
            SdlController.setStreamingForwarding(false)
            val connection = nativeConnection.getAndSet(null)
            val externalWorker = moonlightWorkerSession.getAndSet(null)
            val launchJob = streamJob
            val renderer = streamRenderer
            Thread({
                runCatching { connection?.close("DesktopPreview composition disposed") }
                runCatching { externalWorker?.close() }
                launchJob?.cancel()
                runCatching { renderer?.cleanupVideo() }
            }, "DELOS composition shutdown").apply {
                isDaemon = true
                start()
            }
        }
    }
    DisposableEffect(screen) {
        val screenForEffect = screen
        onDispose {
            if (screenForEffect == DesktopScreen.APPS) {
                libraryLoadJob?.cancel()
                libraryLoadJob = null
                loadingApps = false
            }
            if (screenForEffect == DesktopScreen.PAIR || screenForEffect == DesktopScreen.APPS) activeHostTransport?.close()
        }
    }
    val focusRegistries = remember { mutableMapOf<String, DesktopFocusRegistry>() }
    val firstCompositionLogged = remember { AtomicBoolean(false) }
    SideEffect { if (firstCompositionLogged.compareAndSet(false, true)) onComposition() }
    LaunchedEffect(Unit) {
        if (SdlController.initialize()) SdlController.pollUntilCancelled()
    }
    LaunchedEffect(Unit) {
        SdlController.actions.collect { action ->
            if (LocalPillFocusOrder.modalVisible) {
                when (action) {
                    ControllerAction.RIGHT -> LocalPillFocusOrder.move(DesktopDirection.RIGHT)
                    ControllerAction.LEFT -> LocalPillFocusOrder.move(DesktopDirection.LEFT)
                    ControllerAction.DOWN -> LocalPillFocusOrder.move(DesktopDirection.DOWN)
                    ControllerAction.UP -> LocalPillFocusOrder.move(DesktopDirection.UP)
                    ControllerAction.ACCEPT -> LocalPillFocusOrder.activate()
                    ControllerAction.BACK -> LocalPillFocusOrder.dismiss()
                    else -> Unit
                }
                return@collect
            }
            if (screen == DesktopScreen.STREAM) {
                if (showExitConfirmation) when (action) {
                    ControllerAction.RIGHT -> LocalPillFocusOrder.move(DesktopDirection.RIGHT)
                    ControllerAction.DOWN -> LocalPillFocusOrder.move(DesktopDirection.DOWN)
                    ControllerAction.LEFT -> LocalPillFocusOrder.move(DesktopDirection.LEFT)
                    ControllerAction.UP -> LocalPillFocusOrder.move(DesktopDirection.UP)
                    ControllerAction.ACCEPT -> LocalPillFocusOrder.activate()
                    ControllerAction.BACK -> showExitConfirmation = false
                    else -> Unit
                }
                else if (SdlController.shouldHandleLocalActionWhileStreaming(action)) showExitConfirmation = true
                return@collect
            }
            if (action == ControllerAction.MENU || action == ControllerAction.SECONDARY) showExitConfirmation = true
            else if (showExitConfirmation) when (action) {
                ControllerAction.RIGHT -> LocalPillFocusOrder.move(DesktopDirection.RIGHT)
                    ControllerAction.DOWN -> LocalPillFocusOrder.move(DesktopDirection.DOWN)
                ControllerAction.LEFT -> LocalPillFocusOrder.move(DesktopDirection.LEFT)
                    ControllerAction.UP -> LocalPillFocusOrder.move(DesktopDirection.UP)
                ControllerAction.ACCEPT -> LocalPillFocusOrder.activate()
                ControllerAction.BACK -> showExitConfirmation = false
                else -> Unit
            }
            else if (showHome) HomePreviewController.actions.emit(action)
            else when (action) {
                ControllerAction.RIGHT -> LocalPillFocusOrder.move(DesktopDirection.RIGHT)
                    ControllerAction.DOWN -> LocalPillFocusOrder.move(DesktopDirection.DOWN)
                ControllerAction.LEFT -> LocalPillFocusOrder.move(DesktopDirection.LEFT)
                    ControllerAction.UP -> LocalPillFocusOrder.move(DesktopDirection.UP)
                ControllerAction.ACCEPT -> LocalPillFocusOrder.activate()
                ControllerAction.BACK -> if (showNotice) showNotice = false else when (screen) {
                    DesktopScreen.BOOT -> if (initiallyDevices) screen = DesktopScreen.BOOT else showHome = false
                    DesktopScreen.DEVICES -> if (pairedHostAvailable) showExitConfirmation = true else screen = DesktopScreen.BOOT
                    DesktopScreen.HOST -> screen = DesktopScreen.DEVICES
                    DesktopScreen.PAIR -> { pin = ""; screen = DesktopScreen.HOST }
                    DesktopScreen.APPS -> screen = DesktopScreen.HOST
                    DesktopScreen.SETTINGS -> screen = DesktopScreen.DEVICES
                    DesktopScreen.STREAM -> Unit
                }
                ControllerAction.EXIT_STREAM -> Unit
                ControllerAction.SECONDARY, ControllerAction.MENU -> showExitConfirmation = true
            }
        }
    }
    CompositionLocalProvider(LocalDelosColors provides colors, LocalBackdropHaze provides haze, LocalReducedMotion provides appearance.reducedMotion) {
        Stage(appearance.uiScale / 100f) {
            Box(Modifier.fillMaxSize().drawWithContent { onDrawStart(); drawContent(); onFrame() }.onPreviewKeyEvent {
                if (LocalPillFocusOrder.modalVisible && it.type == KeyEventType.KeyDown && it.key == Key.Escape) LocalPillFocusOrder.dismiss()
                else if (showExitConfirmation && it.type == KeyEventType.KeyDown) when (it.key) {
                    Key.Escape -> { showExitConfirmation = false; true }
                    Key.DirectionRight, Key.DirectionDown -> { LocalPillFocusOrder.move(1); true }
                    Key.DirectionLeft, Key.DirectionUp -> { LocalPillFocusOrder.move(-1); true }
                    Key.Enter, Key.Spacebar -> { LocalPillFocusOrder.activate(); true }
                    else -> false
                }
                else if (screen == DesktopScreen.STREAM && it.key == Key.Q && it.isCtrlPressed && it.isAltPressed) {
                    if (it.type == KeyEventType.KeyDown) disconnectStream("keyboard Ctrl+Alt+Q")
                    true
                } else if (screen == DesktopScreen.STREAM) {
                    val awtEvent = it.nativeKeyEvent as? java.awt.event.KeyEvent
                    val nativeKey = awtEvent?.let { event -> WindowsKeyCode.fromAwt(event.keyCode) }
                    if (nativeKey == null) false else {
                        val modifiers = (if (it.isShiftPressed) 0x01 else 0) or
                            (if (it.isCtrlPressed) 0x02 else 0) or (if (it.isAltPressed) 0x04 else 0) or
                            (if (it.isMetaPressed) 0x08 else 0)
                        nativeConnection.get()?.sendKey(nativeKey, it.type == KeyEventType.KeyDown, modifiers)
                        true
                    }
                } else if (it.type != KeyEventType.KeyDown) false
                else if (it.key != Key.Escape) false
                else if (showNotice) { showNotice = false; true }
                else if (showHome) false
                else { when (screen) {
                    DesktopScreen.BOOT -> return@onPreviewKeyEvent false
                    DesktopScreen.DEVICES -> if (pairedHostAvailable) showExitConfirmation = true else screen = DesktopScreen.BOOT
                    DesktopScreen.HOST -> screen = DesktopScreen.DEVICES
                    DesktopScreen.PAIR -> { pin = ""; screen = DesktopScreen.HOST }
                    DesktopScreen.APPS -> screen = DesktopScreen.HOST
                    DesktopScreen.SETTINGS -> screen = DesktopScreen.DEVICES
                    DesktopScreen.STREAM -> disconnectStream("keyboard Escape")
                }; true }
            }) {
                DesktopBackdrop(appearance, colors, Modifier.hazeSource(haze), animate)
                DesktopFocusScope(focusRegistries.getOrPut("$screen:${if (screen == DesktopScreen.DEVICES) "" else selectedHost?.key.orEmpty()}") { DesktopFocusRegistry() }) {
                if (screen == DesktopScreen.DEVICES) DevicesDesktopContent(
                    hosts = visibleHosts, error = discoveryError,
                    onRefresh = { runCatching { discovery.rescan() }.onFailure { discoveryError = it.message ?: it.javaClass.simpleName } },
                    onSelect = { selectedHost = it; pin = ""; pairMessage = null; loadedApps = emptyList(); selectedAppId = null; screen = DesktopScreen.HOST },
                    onAddHost = { addedHost ->
                        coroutineScope.launch {
                            discoveryError = "Checking ${addedHost.name} with GameStream serverinfo…"
                            try {
                                val details = withContext(IO) { GameStreamHostProbe().probe(addedHost.addresses.first(), addedHost.port) }
                                val verified = addedHost.copy(serverId = details.serverId, displayName = details.hostname, online = true, httpsPort = details.httpsPort)
                                knownHostStore.add(verified)
                                savedHosts = knownHostStore.load()
                                selectedHost = verified
                                pin = ""
                                pairMessage = null
                                loadedApps = emptyList()
                                selectedAppId = null
                                discoveryError = null
                                screen = DesktopScreen.HOST
                            } catch (failure: Exception) {
                                discoveryError = "${addedHost.name} is not a compatible GameStream host: ${failure.message ?: failure.javaClass.simpleName}"
                            }
                        }
                    },
                    onSettings = { screen = DesktopScreen.SETTINGS }, onBack = { screen = DesktopScreen.BOOT },
                    onExit = { showExitConfirmation = true }, profile = profileState.current,
                    onProfile = { screen = DesktopScreen.SETTINGS }, profiles = profileState.profiles,
                    onSelectProfile = { player ->
                        profileStore.select(player.id)
                        profileState = profileStore.profiles()
                        appearance = profileStore.appearance(player.id)
                    },
                ) else if (screen == DesktopScreen.HOST) HostDesktopContent(
                    host = checkNotNull(selectedHost), onPair = {
                        pin = PairingManager.generatePinString()
                        pairing = pairingEnabled
                        pairMessage = if (pairingEnabled) "Preparing certificate pairing with ${selectedHost?.displayName ?: "the host"}…"
                            else "Preview only. No host pairing request was sent."
                        pairingAttempt++
                        screen = DesktopScreen.PAIR
                    },
                    onApps = {
                        loadHostApps(checkNotNull(selectedHost))
                    }, onBack = { screen = DesktopScreen.DEVICES },
                ) else if (screen == DesktopScreen.PAIR) PairDesktopContent(
                    host = checkNotNull(selectedHost), pin = pin,
                    status = pairMessage, pairing = pairing,
                    onRetry = {
                        if (!pairing) {
                            pin = PairingManager.generatePinString()
                            pairing = pairingEnabled
                            pairMessage = if (pairingEnabled) "Waiting for ${selectedHost?.displayName ?: "the host"}. Enter the new PIN on the host."
                                else "Preview only. No host pairing request was sent."
                            pairingAttempt++
                        }
                    },
                    onCancel = { pin = ""; pairing = false; screen = DesktopScreen.HOST },
                ) else if (screen == DesktopScreen.APPS) AppsDesktopContent(
                    host = checkNotNull(selectedHost), apps = loadedApps, status = appMessage,
                    selectedAppId = selectedAppId, artworkByAppId = hostArtworkByAppId, loading = loadingApps, presentation = presentations[selectedAppId],
                    streamStopping = streamStopping,
                    runningAppId = runningAppId, runningAppUuid = runningAppUuid, pendingSwitch = pendingGameSwitch,
                    onSettings = { screen = DesktopScreen.SETTINGS },
                    onDevices = { screen = DesktopScreen.DEVICES },
                    profiles = profileState.profiles, currentProfileId = profileState.currentId,
                    onSelectProfile = { profile ->
                        profileStore.select(profile.id)
                        profileState = profileStore.profiles()
                        appearance = profileStore.appearance(profile.id)
                    },
                    onDismissSwitch = { pendingGameSwitch = null },
                    onSelectApp = { selectedAppId = it }, onRetry = { loadHostApps(checkNotNull(selectedHost)) },
                    onLaunch = { app, existingGameAction ->
                        val host = checkNotNull(selectedHost)
                        if (streamStopping || streamJob?.isActive == true || nativeConnection.get()?.isActive() == true) {
                            System.err.println("[DELOS stream ${java.time.Instant.now()}] rejecting duplicate app activation while the current launch/session is active")
                            return@AppsDesktopContent
                        }
                        if (System.getenv("DELOS_STREAM_ENGINE") != "native") {
                            val settings = streamSettings
                            selectedAppId = app.id
                            streamStatus.value = "Starting ${app.name}…"
                            appMessage = null
                            screen = DesktopScreen.STREAM
                            streamJob = coroutineScope.launch {
                                var processSession: MoonlightQtWorker.Session? = null
                                try {
                                    val worker = MoonlightQtWorker()
                                    System.err.println("[DELOS stream] bundled native session requested for appId=${app.id} name=${app.name}")
                                    if (!withContext(IO) { discovery.stopAndAwaitProbes() }) {
                                        error("Host discovery probes did not stop before worker startup")
                                    }
                                    hostArtworkCoordinator.pauseForSession(host.key)
                                    val certificate = checkNotNull(hostCertificates.load(host)) { "The paired host certificate is unavailable" }
                                    val verifiedApp = withContext(IO) {
                                        LinuxGameStreamTransport(
                                            host.addresses.first(), host.port, LinuxClientIdentity(),
                                            pinnedServerCertificate = certificate, initialHttpsPort = host.httpsPort,
                                        ).use { transport ->
                                            val serverInfo = transport.serverInfo()
                                            check(transport.extractXmlString(serverInfo, "PairStatus", true) == "1") {
                                                "The host did not verify the saved DELOS pairing identity over pinned HTTPS"
                                            }
                                            val authenticatedApps = transport.appList()
                                            val verified = SelectedApplication.verify(app, authenticatedApps, nameLookup = true)
                                            System.err.println("[DELOS selection] " + SelectedApplication.diagnostic(app, verified, authenticatedApps))
                                            val serverState = transport.extractXmlString(serverInfo, "state", false).orEmpty()
                                            val currentGameId = transport.currentGameId(serverInfo)
                                            val currentGameUuid = transport.currentGameUuid(serverInfo)
                                            val alreadySelected = currentGameId == app.id ||
                                                (currentGameUuid.isNotBlank() && app.uuid.isNotBlank() && currentGameUuid.equals(app.uuid, ignoreCase = true))
                                            System.err.println("[DELOS stream] worker session preflight: host state=$serverState currentgame=$currentGameId currentgameuuid=${currentGameUuid.ifBlank { "<missing>" }} selected appId=${app.id} selected appuuid=${app.uuid.ifBlank { "<missing>" }}")
                                            if (serverState.endsWith("_SERVER_BUSY") && !alreadySelected) {
                                                if (existingGameAction == LinuxGameStreamTransport.ExistingGameAction.ASK) {
                                                    throw LinuxGameStreamTransport.ExistingGameConflictException(currentGameId, currentGameUuid, serverState)
                                                }
                                                transport.quitGame()
                                            }
                                            verified
                                        }
                                    }
                                    processSession = withContext(IO) {
                                        worker.start(MoonlightQtWorker.Request(host, verifiedApp, certificate, LinuxClientIdentity(), settings))
                                    }
                                    check(moonlightWorkerSession.compareAndSet(null, processSession)) { "A Moonlight worker session is already active" }
                                    onExternalStreamWindowVisibility(true)
                                    System.err.println("[DELOS stream] bundled native session started; log=${processSession.logFile}")
                                    streamStatus.value = "Connecting to ${host.displayName}…"
                                    val exitCode = withContext(IO) { processSession.waitFor() }
                                    System.err.println("[DELOS stream] native session process exited with status $exitCode")
                                    val workerError = workerFailureMessage(processSession.logFile)
                                    if (workerError != null) appMessage = workerError
                                    else if (exitCode != 0) appMessage = "Moonlight streaming exited with status $exitCode. See ${processSession.logFile}."
                                    else runningAppId = null
                                } catch (conflict: LinuxGameStreamTransport.ExistingGameConflictException) {
                                    pendingGameSwitch = app.id to conflict
                                    appMessage = "Another application is running on ${host.displayName}. Choose how to continue."
                                    System.err.println("[DELOS stream] Moonlight worker preflight found a different active app: currentgame=${conflict.currentGameId} state=${conflict.serverState}; waiting for DELOS confirmation")
                                } catch (failure: Exception) {
                                    if (failure is kotlinx.coroutines.CancellationException) throw failure
                                    appMessage = "Could not start ${app.name}: ${failure.message ?: failure.javaClass.simpleName}"
                                    System.err.println("[DELOS stream] native session startup failed: ${failure.message ?: failure.javaClass.simpleName}")
                                } finally {
                                    withContext(kotlinx.coroutines.NonCancellable + IO) {
                                        moonlightWorkerSession.compareAndSet(processSession, null)
                                        runCatching { processSession?.close() }
                                        hostArtworkCoordinator.resumeLibrary(host.key)
                                    }
                                    withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main.immediate) {
                                        onExternalStreamWindowVisibility(false)
                                        if (screen == DesktopScreen.STREAM) screen = DesktopScreen.APPS
                                        showExitConfirmation = false
                                        streamStatus.value = "Streaming session ended"
                                        loadHostApps(host)
                                    }
                                }
                            }
                            return@AppsDesktopContent
                        }
                        selectedAppId = app.id
                        System.err.println("[DELOS stream] application activation from library: appId=${app.id} title=${app.name} host=${host.displayName}")
                        val settings = streamSettings.streamRequest()
                        System.err.println("[DELOS stream] requested ${settings.width}x${settings.height}@${settings.framesPerSecond}, ${settings.bitrateKbps} kbps, ${streamSettings.codec}; decoder=${streamSettings.decoder}")
                        val advertisedGraphics = NativeGraphicsProbe.inventory()
                        val graphicsRequest = GraphicsRequest(
                            if (streamSettings.codec == LinuxVideoCodec.HEVC) "hevc" else "h264",
                            null, settings.width, settings.height, settings.framesPerSecond,
                        )
                        val graphicsInventory = NativeGraphicsProbe.parse(
                            advertisedGraphics + "\n" + NativeGraphicsProbe.cachedBenchmark(graphicsRequest, advertisedGraphics).orEmpty(),
                        )
                        val graphicsSelection = NativeGraphicsProbe.select(
                            graphicsInventory, graphicsRequest,
                            allowHardware = streamSettings.decoder == LinuxDecoderPreference.AUTO,
                        )
                        val selectedPresentation = NativeGraphicsProbe.presentationFor(
                            graphicsSelection, System.getenv("DELOS_VIDEO_PRESENTATION"),
                        )
                        System.err.println("[DELOS graphics] live selection decoder=${graphicsSelection?.decoder?.backend ?: "software"} renderer=${graphicsSelection?.renderer?.implementation ?: "compose"} presentation=$selectedPresentation source=${if (System.getenv("DELOS_VIDEO_PRESENTATION") != null) "user-override" else "automatic"} path=${graphicsSelection?.conversionPath?.joinToString("->") ?: "software/Compose fallback"} eligibility=${graphicsSelection?.eligibility ?: "no compatible advertised path"}; this exact presentation is sent to Kotlin and JNI")
                        val streamSessionId = java.util.UUID.randomUUID().toString()
                        val terminationGate = StreamTerminationGate()
                        val renderer = FfmpegVideoRenderer(
                            streamSessionId, selectedPresentation = selectedPresentation,
                            selectedRendererImplementation = graphicsSelection?.renderer?.implementation.orEmpty(),
                        )
                        streamRenderer?.cleanupVideo()
                        streamRenderer = renderer
                        streamStatus.value = "Starting ${app.name} on ${host.displayName}…"
                        screen = DesktopScreen.STREAM
                        streamJob = coroutineScope.launch {
                            var hostLaunchAccepted = false
                            suspend fun cancelRemoteLaunch() = withContext(IO) {
                                val certificate = checkNotNull(hostCertificates.load(host)) { "The paired host certificate is unavailable" }
                                LinuxGameStreamTransport(
                                    host.addresses.first(), host.port, LinuxClientIdentity(),
                                    pinnedServerCertificate = certificate, initialHttpsPort = host.httpsPort,
                                ).use { transport ->
                                    transport.cancelSession()
                                }
                            }
                            try {
                                System.err.println("[DELOS stream ${java.time.Instant.now()}] pausing discovery and host artwork before session control for appId=${app.id}; active host artwork=${hostArtworkCoordinator.activeDownloads(host.key)}")
                                if (!withContext(IO) { discovery.stopAndAwaitProbes() }) {
                                    throw java.io.IOException("Host discovery validation did not stop before session setup")
                                }
                                hostArtworkCoordinator.pauseForSession(host.key)
                                System.err.println("[DELOS stream ${java.time.Instant.now()}] discovery idle and host artwork paused; beginning authenticated session setup")
                                val session = withContext(IO) {
                                    val transport = LinuxGameStreamTransport(host.addresses.first(), host.port, LinuxClientIdentity(),
                                        pinnedServerCertificate = hostCertificates.load(host), initialHttpsPort = host.httpsPort)
                                    try {
                                        transport.setServerCert(checkNotNull(hostCertificates.load(host)) { "Pair with this host before launching an app" })
                                        transport.serverInfo()
                                        val authenticatedApps = transport.appList()
                                        val verified = SelectedApplication.verify(app, authenticatedApps, nameLookup = false)
                                        System.err.println("[DELOS selection] " + SelectedApplication.diagnostic(app, verified, authenticatedApps))
                                        transport.prepareSession(verified, settings, NativeMoonlightCore.probe().launchQueryParameters, existingGameAction)
                                    } finally { transport.close() }
                                }
                                hostLaunchAccepted = session.verb == "launch"
                                System.err.println("[DELOS stream] authenticated /${session.verb} accepted for appId=${session.app.id} (${session.app.name}); passing server-returned session data to moonlight-common RTSP startup")
                                val listener = object : NativeConnectionListener {
                                    override fun onStageStarting(stage: Int) {
                                        val name = NativeMoonlightCore.stageName(stage)
                                        System.err.println("[DELOS stream ${java.time.Instant.now()} session=$streamSessionId] RTSP/connection stage started: $name")
                                        streamStatus.value = "Connecting: $name…"
                                    }
                                    override fun onStageComplete(stage: Int) {
                                        val name = NativeMoonlightCore.stageName(stage)
                                        System.err.println("[DELOS stream ${java.time.Instant.now()} session=$streamSessionId] RTSP/connection stage completed: $name")
                                        streamStatus.value = "Connected: $name"
                                    }
                                    override fun onStageFailed(stage: Int, errorCode: Int) {
                                        val name = NativeMoonlightCore.stageName(stage)
                                        System.err.println("[DELOS stream ${java.time.Instant.now()} session=$streamSessionId] RTSP/connection stage failed: $name (error $errorCode)")
                                        streamStatus.value = "Could not connect: $name (error $errorCode)"
                                    }
                                    override fun onConnectionStarted() {
                                        SdlController.setStreamingForwarding(true, streamSessionId)
                                        System.err.println("[DELOS stream ${java.time.Instant.now()} session=$streamSessionId] native Moonlight connection started; SDL input forwarding enabled with ${SdlController.connectedControllers()} connected controller(s)")
                                        streamStatus.value = "Connected — waiting for the first video frame"
                                    }
                                    override fun onConnectionTerminated(errorCode: Int) {
                                        SdlController.setStreamingForwarding(false)
                                        System.err.println("[DELOS stream ${java.time.Instant.now()} session=$streamSessionId] native connection terminated (error $errorCode); controller forwarding disabled; scheduling idempotent library return")
                                        if (terminationGate.claim()) {
                                            coroutineScope.launch(Dispatchers.Main.immediate) {
                                                if (nativeConnection.get()?.sessionId == streamSessionId && !streamStopping) {
                                                    disconnectStream("remote connection terminated with error $errorCode")
                                                }
                                            }
                                        } else {
                                            System.err.println("[DELOS stream ${java.time.Instant.now()} session=$streamSessionId] duplicate native termination callback ignored")
                                        }
                                    }
                                    override fun onStatusUpdate(status: Int) { if (status != 0) streamStatus.value = "Stream status $status" }
                                    override fun onRumble(controllerNumber: Int, lowFrequency: Int, highFrequency: Int) {
                                        SdlController.rumble(lowFrequency, highFrequency, Int.MAX_VALUE)
                                    }
                                    override fun onRumbleTriggers(controllerNumber: Int, left: Int, right: Int) {
                                        SdlController.rumbleTriggers(left, right, Int.MAX_VALUE)
                                    }
                                }
                                val connection = NativeMoonlightConnection(
                                    session, settings,
                                    supportedVideoFormats = if (streamSettings.codec == LinuxVideoCodec.HEVC) NativeMoonlightConnection.VIDEO_FORMAT_H265 else NativeMoonlightConnection.VIDEO_FORMAT_H264,
                                    preferHardwareDecoder = streamSettings.decoder == LinuxDecoderPreference.AUTO &&
                                        (graphicsSelection?.decoder?.backend?.let { it != VideoDecoderBackend.SOFTWARE } ?: true),
                                    graphicsSelection = graphicsSelection,
                                    selectedPresentation = selectedPresentation,
                                    sessionId = streamSessionId,
                                    listener = listener, renderer = renderer,
                                )
                                nativeConnection.set(connection)
                                System.err.println("[DELOS stream ${java.time.Instant.now()} session=${connection.sessionId}] native connection object created for appId=${app.id}")
                                streamStatus.value = "Negotiating the GameStream RTSP session…"
                                val result = withContext(IO) { connection.startBlocking(host.addresses.first()) }
                                if (result != 0) {
                                    System.err.println("[DELOS stream] native Moonlight startup failed with code $result")
                                    if (hostLaunchAccepted) {
                                        val cancel = runCatching { cancelRemoteLaunch() }
                                        if (cancel.isSuccess) hostLaunchAccepted = false
                                        else System.err.println("[DELOS stream] authenticated cleanup after RTSP startup failure also failed: ${cancel.exceptionOrNull()?.message ?: "unknown error"}")
                                    } else {
                                        System.err.println("[DELOS stream] preserving the host's pre-existing app after resume startup failure")
                                    }
                                    hostArtworkCoordinator.resumeLibrary(host.key)
                                    streamStatus.value = "Stream startup failed (native error $result). Disconnect to return to the library."
                                } else {
                                    runningAppId = app.id
                                    runningAppUuid = app.uuid
                                    if (streamStatus.value.startsWith("Negotiating")) streamStatus.value = "Native session ended before media started"
                                }
                            } catch (failure: Exception) {
                                if (failure is kotlinx.coroutines.CancellationException) {
                                    System.err.println("[DELOS stream ${java.time.Instant.now()}] stream coroutine cancelled for appId=${app.id}; screen=$screen; cancellation=${failure.message ?: "no message"}")
                                    withContext(kotlinx.coroutines.NonCancellable + IO) {
                                        SdlController.setStreamingForwarding(false)
                                        nativeConnection.getAndSet(null)?.close("stream coroutine cancelled: ${failure.message ?: "no message"}")
                                        renderer.cleanupVideo()
                                        hostArtworkCoordinator.resumeLibrary(host.key)
                                    }
                                    throw failure
                                }
                                if (failure is LinuxGameStreamTransport.ExistingGameConflictException) {
                                    renderer.cleanupVideo()
                                    streamRenderer = null
                                    hostArtworkCoordinator.resumeLibrary(host.key)
                                    selectedAppId = app.id
                                    pendingGameSwitch = app.id to failure
                                    streamStatus.value = "Another game is running on ${host.displayName}. Choose how to continue."
                                    screen = DesktopScreen.APPS
                                    System.err.println("[DELOS stream] game switch paused for user confirmation: currentgame=${failure.currentGameId}, state=${failure.serverState}, selected=${app.id}")
                                    return@launch
                                }
                                SdlController.setStreamingForwarding(false)
                                withContext(kotlinx.coroutines.NonCancellable + IO) {
                                    nativeConnection.getAndSet(null)?.close("launch/connect failure: ${failure.javaClass.simpleName}")
                                    renderer.cleanupVideo()
                                }
                                if (hostLaunchAccepted) {
                                    val cancel = runCatching { cancelRemoteLaunch() }
                                    if (cancel.isSuccess) hostLaunchAccepted = false
                                    else System.err.println("[DELOS stream] authenticated cleanup after launch failure also failed: ${cancel.exceptionOrNull()?.message ?: "unknown error"}")
                                }
                                hostArtworkCoordinator.resumeLibrary(host.key)
                                System.err.println("[DELOS stream] launch/connect failed for appId=${app.id}: ${failure.message ?: failure.javaClass.simpleName}")
                                streamStatus.value = "Could not start ${app.name}: ${failure.message ?: failure.javaClass.simpleName}. Disconnect to return to the library."
                            }
                        }
                    },
                    onBack = { screen = DesktopScreen.HOST },
                ) else if (screen == DesktopScreen.STREAM) StreamDesktopContent(
                    renderer = streamRenderer,
                    status = visibleStreamStatus,
                    onDisconnect = { disconnectStream("stream screen Disconnect button") },
                    onQuitGame = {
                        val host = checkNotNull(selectedHost)
                        coroutineScope.launch(IO) {
                            try {
                                val certificate = checkNotNull(hostCertificates.load(host)) { "The paired host certificate is unavailable" }
                                LinuxGameStreamTransport(host.addresses.first(), host.port, LinuxClientIdentity(),
                                    pinnedServerCertificate = certificate, initialHttpsPort = host.httpsPort).use { it.quitGame() }
                                withContext(Dispatchers.Main) {
                                    runningAppId = null
                                    runningAppUuid = ""
                                    disconnectStream("Quit Game confirmation")
                                }
                            } catch (failure: Exception) {
                                withContext(Dispatchers.Main) {
                                    streamStatus.value = "Could not quit the host game: ${failure.message ?: failure.javaClass.simpleName}. The stream remains connected."
                                }
                            }
                        }
                    },
                    onMousePosition = { x, y, width, height -> nativeConnection.get()?.sendMousePosition(x, y, width, height) },
                    onMouseButton = { button, down -> nativeConnection.get()?.sendMouseButton(button, down) },
                    onMouseScroll = { amount -> nativeConnection.get()?.sendMouseScroll(amount) },
                ) else if (showHome) HomePreviewContent(appearance.uiScale / 100f, onBack = { showHome = false }, onUnavailableAction = { showNotice = true })
                else if (screen == DesktopScreen.SETTINGS) SettingsDesktopContent(
                    settings = streamSettings, onChange = desktopSettings::update,
                    appearance = appearance, onAppearanceChange = ::updateAppearance,
                    profiles = profileState.profiles, currentProfileId = profileState.currentId,
                    onSelectProfile = { profile ->
                        profileState = profileStore.profiles().let { profileStore.select(profile.id); profileStore.profiles() }
                        appearance = profileStore.appearance(profile.id)
                    },
                    onCreateProfile = {
                        val next = (profileState.profiles.size + 1).coerceAtLeast(2)
                        val profile = profileStore.create("Player $next")
                        profileState = profileStore.profiles()
                        appearance = profileStore.appearance(profile.id)
                    },
                    onBack = { screen = DesktopScreen.DEVICES },
                )
                else BootContent(
                        // Android dropped firstrun_boot_begin for its welcome film; this look-alike boot goes in M2 (#2).
                        DelosStrings["firstrun_boot_tagline"], "Get started", "Find a PC",
                        onBegin = { showNotice = false; showHome = false; screen = DesktopScreen.DEVICES },
                        onSkip = { showHome = false; screen = DesktopScreen.DEVICES },
                    )
                }
                if (showExitConfirmation) {
                    DesktopOverlay(onDismissRequest = { showExitConfirmation = false }) {
                        DesktopFocusScope(onDismiss = { showExitConfirmation = false }) {
                        ExitConfirmationContent(
                            onConfirm = ::exitDelos,
                            onCancel = { showExitConfirmation = false },
                        )
                        }
                    }
                }
                if (showNotice) BasicText(
                    "UI preview · This action is not connected to a host. Press Esc to dismiss.",
                    Modifier.align(Alignment.BottomCenter).padding(32.px)
                        .background(colors.bg.copy(alpha = .88f)).padding(horizontal = 24.px, vertical = 12.px),
                    style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 18.tpx),
                )
            }
        }
    }
}

/** A real Compose/Skia raster render, usable without a display server or host PC. */
@OptIn(ExperimentalComposeUiApi::class)
fun renderPreview(options: DesktopOptions): ByteArray {
    val scene = ImageComposeScene(width = options.width, height = options.height, coroutineContext = Dispatchers.Unconfined)
    try {
        scene.setContent { DesktopPreview(options, animate = false) }
        scene.render(0L).close()
        scene.render(1_000_000_000L).close()
        return scene.render(2_000_000_000L).use { image ->
            checkNotNull(image.encodeToData()).use { it.bytes }
        }
    } finally { scene.close() }
}

enum class DesktopScreen { BOOT, DEVICES, HOST, PAIR, APPS, SETTINGS, STREAM }

private const val HOST_APP_LIBRARY_TIMEOUT_MS = 20_000L
