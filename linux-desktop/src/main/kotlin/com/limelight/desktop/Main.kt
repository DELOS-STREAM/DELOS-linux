// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import com.limelight.shell.screens.BootContent
import com.limelight.shell.settings.Appearance
import com.limelight.shell.settings.BackgroundKind
import com.limelight.shell.settings.Palette
import com.limelight.shell.ui.*
import com.limelight.desktop.input.ControllerAction
import com.limelight.desktop.input.SdlController
import com.limelight.desktop.storage.LinuxProfileStore
import com.limelight.desktop.nativeapi.NativeMoonlightCore
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import java.nio.file.Path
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

data class DesktopOptions(
    val width: Int = 1280, val height: Int = 720,
    val appearance: Appearance = Appearance(),
    val render: Path? = null,
    val fullscreen: Boolean = false,
    val smokeWindow: Boolean = false,
    val homePreview: Boolean = false,
    val devicesPreview: Boolean = false,
    val appearanceOverrides: Set<String> = emptySet(),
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
    if ("--discovery-smoke" in args) {
        val discovery = LinuxHostDiscovery()
        try {
            discovery.start()
            Thread.sleep(5_000)
            println("PASS: GameStream mDNS listener started; ${discovery.hosts.value.size} host service(s) resolved")
        } finally { discovery.close() }
        return
    }
    if ("--help" in args) {
        println("DELOS Linux UI preview: --render FILE.png --size WIDTHxHEIGHT --palette NAME --background NAME --light --reduced-motion --fullscreen --smoke-window --home-preview --devices-preview --controller-smoke --core-smoke --discovery-smoke")
        return
    }
    var options = DesktopOptions.parse(args)
    if (options.render == null) {
        val store = LinuxProfileStore()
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
    application {
        val firstFrame = remember { CompletableDeferred<Unit>() }
        val state = rememberWindowState(width = options.width.dp, height = options.height.dp,
            placement = if (options.fullscreen) WindowPlacement.Fullscreen else WindowPlacement.Floating)
        Window(onCloseRequest = ::exitApplication, title = "DELOS 1.3.3 — Linux UI preview", state = state,
            onPreviewKeyEvent = {
                if (it.key == Key.F11 && it.type == KeyEventType.KeyDown) {
                    state.placement = if (state.placement == WindowPlacement.Fullscreen) WindowPlacement.Floating else WindowPlacement.Fullscreen
                    true
                } else false
            },
        ) {
            DesktopPreview(options, animate = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused, discoveryEnabled = true,
                onFrame = { firstFrame.complete(Unit) })
            if (options.smokeWindow) LaunchedEffect(Unit) {
                withTimeout(10_000) { firstFrame.await() }
                check(window.isShowing) { "Desktop window was not visible" }
                println("PASS: desktop window drew its first frame")
                exitApplication()
            }
        }
    }
}

@Composable
fun DesktopPreview(options: DesktopOptions, animate: Boolean = true, onFrame: () -> Unit = {}, initiallyHome: Boolean = options.homePreview, initiallyDevices: Boolean = options.devicesPreview, discoveryEnabled: Boolean = false, discoveredHosts: List<com.limelight.desktop.discovery.LinuxDiscoveredHost>? = null) {
    val appearance = options.appearance
    val colors = animateDelosColors(delosColors(appearance, null))
    val haze = remember { HazeState() }
    var showNotice by remember { mutableStateOf(false) }
    var showHome by remember { mutableStateOf(initiallyHome) }
    var screen by remember { mutableStateOf(if (initiallyDevices) DesktopScreen.DEVICES else DesktopScreen.BOOT) }
    var selectedHost by remember { mutableStateOf<com.limelight.desktop.discovery.LinuxDiscoveredHost?>(null) }
    var pin by remember { mutableStateOf("") }
    var discoveryError by remember { mutableStateOf<String?>(null) }
    val discovery = remember { LinuxHostDiscovery() }
    val hosts by discovery.hosts.collectAsState()
    val visibleHosts = discoveredHosts ?: hosts
    LaunchedEffect(screen, discoveryEnabled) {
        if (!discoveryEnabled) return@LaunchedEffect
        if (screen == DesktopScreen.DEVICES) {
            discoveryError = null
            try { withContext(IO) { discovery.start() } }
            catch (failure: Exception) { discoveryError = failure.message ?: failure.javaClass.simpleName }
        } else withContext(IO) { discovery.stop() }
    }
    DisposableEffect(discovery) { onDispose { discovery.close() } }
    LaunchedEffect(screen) {
        if (screen != DesktopScreen.BOOT) {
            androidx.compose.runtime.withFrameNanos { }
            LocalPillFocusOrder.focusFirst()
        }
    }
    LaunchedEffect(Unit) {
        if (SdlController.initialize()) SdlController.pollUntilCancelled()
    }
    LaunchedEffect(showHome, screen) {
        SdlController.actions.collect { action ->
            if (showHome) HomePreviewController.actions.emit(action)
            else when (action) {
                ControllerAction.RIGHT, ControllerAction.DOWN -> LocalPillFocusOrder.move(1)
                ControllerAction.LEFT, ControllerAction.UP -> LocalPillFocusOrder.move(-1)
                ControllerAction.ACCEPT -> LocalPillFocusOrder.activate()
                ControllerAction.BACK -> if (showNotice) showNotice = false else when (screen) {
                    DesktopScreen.BOOT -> if (initiallyDevices) screen = DesktopScreen.BOOT else showHome = false
                    DesktopScreen.DEVICES -> screen = DesktopScreen.BOOT
                    DesktopScreen.HOST -> screen = DesktopScreen.DEVICES
                    DesktopScreen.PAIR, DesktopScreen.APPS -> screen = DesktopScreen.HOST
                }
                ControllerAction.SECONDARY, ControllerAction.MENU -> showNotice = true
            }
        }
    }
    CompositionLocalProvider(LocalDelosColors provides colors, LocalBackdropHaze provides haze, LocalReducedMotion provides appearance.reducedMotion) {
        Stage(appearance.uiScale / 100f) {
            Box(Modifier.fillMaxSize().drawWithContent { drawContent(); onFrame() }.onPreviewKeyEvent {
                if (it.type != KeyEventType.KeyDown || it.key != Key.Escape) false
                else if (showNotice) { showNotice = false; true }
                else if (showHome) false
                else { when (screen) {
                    DesktopScreen.BOOT -> return@onPreviewKeyEvent false
                    DesktopScreen.DEVICES -> screen = DesktopScreen.BOOT
                    DesktopScreen.HOST -> screen = DesktopScreen.DEVICES
                    DesktopScreen.PAIR, DesktopScreen.APPS -> screen = DesktopScreen.HOST
                }; true }
            }.onPreviewKeyEvent {
                if (it.type != KeyEventType.KeyDown || showHome || screen !in setOf(DesktopScreen.DEVICES, DesktopScreen.HOST, DesktopScreen.APPS)) false
                else when (it.key) {
                    Key.DirectionRight, Key.DirectionDown -> LocalPillFocusOrder.move(1)
                    Key.DirectionLeft, Key.DirectionUp -> LocalPillFocusOrder.move(-1)
                    Key.Enter, Key.Spacebar -> LocalPillFocusOrder.activate()
                    else -> false
                }
            }) {
                DesktopBackdrop(appearance, colors, Modifier.hazeSource(haze), animate)
                if (screen == DesktopScreen.DEVICES) DevicesDesktopContent(
                    hosts = visibleHosts, error = discoveryError,
                    onRefresh = { runCatching { discovery.rescan() }.onFailure { discoveryError = it.message ?: it.javaClass.simpleName } },
                    onSelect = { selectedHost = it; screen = DesktopScreen.HOST }, onBack = { screen = DesktopScreen.BOOT },
                ) else if (screen == DesktopScreen.HOST) HostDesktopContent(
                    host = checkNotNull(selectedHost), onPair = { screen = DesktopScreen.PAIR },
                    onApps = { screen = DesktopScreen.APPS }, onBack = { screen = DesktopScreen.DEVICES },
                ) else if (screen == DesktopScreen.PAIR) PairDesktopContent(
                    host = checkNotNull(selectedHost), pin = pin, onPinChange = { pin = it },
                    onBack = { screen = DesktopScreen.HOST },
                ) else if (screen == DesktopScreen.APPS) AppsDesktopContent(
                    host = checkNotNull(selectedHost), onBack = { screen = DesktopScreen.HOST },
                ) else if (showHome) HomePreviewContent(appearance.uiScale / 100f, onBack = { showHome = false }, onUnavailableAction = { showNotice = true })
                else BootContent(
                        DelosStrings["firstrun_boot_tagline"], DelosStrings["firstrun_boot_begin"], DelosStrings["firstrun_boot_skip"],
                        onBegin = { showNotice = false; showHome = true }, onSkip = { screen = DesktopScreen.DEVICES },
                    )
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

/** Published by the shared DELOS boot controls when their ordered row is composed. */
object LocalPillFocusOrder {
    private data class Item(val requester: FocusRequester, val activate: () -> Unit)
    private val ordered = mutableListOf<Item>()
    private var focused: FocusRequester? = null

    @Synchronized fun register(requester: FocusRequester, activate: () -> Unit) {
        val index = ordered.indexOfFirst { it.requester === requester }
        if (index < 0) ordered += Item(requester, activate) else ordered[index] = Item(requester, activate)
    }

    @Synchronized fun unregister(requester: FocusRequester) {
        ordered.removeAll { it.requester === requester }
        if (focused === requester) focused = null
    }

    @Synchronized fun focus(requester: FocusRequester, isFocused: Boolean) {
        if (isFocused) focused = requester else if (focused === requester) focused = null
    }

    @Synchronized fun move(direction: Int): Boolean {
        if (ordered.isEmpty()) return false
        val current = ordered.indexOfFirst { it.requester === focused }.let { if (it < 0) 0 else it }
        val next = (current + direction).coerceIn(0, ordered.lastIndex)
        if (next == current) return true
        return runCatching { ordered[next].requester.requestFocus() }.getOrDefault(false)
    }

    @Synchronized fun focusFirst(): Boolean = ordered.firstOrNull()?.let { runCatching { it.requester.requestFocus() }.getOrDefault(false) } ?: false

    @Synchronized fun activate(): Boolean {
        val item = ordered.firstOrNull { it.requester === focused } ?: ordered.firstOrNull() ?: return false
        item.activate()
        return true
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

enum class DesktopScreen { BOOT, DEVICES, HOST, PAIR, APPS }
