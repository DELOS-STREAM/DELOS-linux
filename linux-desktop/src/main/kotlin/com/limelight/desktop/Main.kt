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

data class DesktopOptions(
    val width: Int = 1280, val height: Int = 720,
    val appearance: Appearance = Appearance(),
    val render: Path? = null,
    val fullscreen: Boolean = false,
    val smokeWindow: Boolean = false,
    val homePreview: Boolean = false,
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
    if ("--help" in args) {
        println("DELOS Linux UI preview: --render FILE.png --size WIDTHxHEIGHT --palette NAME --background NAME --light --reduced-motion --fullscreen --smoke-window --home-preview --controller-smoke --core-smoke")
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
            println("Rendered original DELOS ${if (options.homePreview) "home" else "boot"} preview to $path (${options.width}x${options.height})")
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
            DesktopPreview(options, animate = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused,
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
fun DesktopPreview(options: DesktopOptions, animate: Boolean = true, onFrame: () -> Unit = {}, initiallyHome: Boolean = options.homePreview) {
    val appearance = options.appearance
    val colors = animateDelosColors(delosColors(appearance, null))
    val haze = remember { HazeState() }
    var showNotice by remember { mutableStateOf(false) }
    var showHome by remember { mutableStateOf(initiallyHome) }
    LaunchedEffect(Unit) {
        if (SdlController.initialize()) SdlController.pollUntilCancelled()
    }
    LaunchedEffect(showHome) {
        SdlController.actions.collect { action ->
            if (showHome) HomePreviewController.actions.emit(action)
            else when (action) {
                ControllerAction.RIGHT, ControllerAction.DOWN -> LocalPillFocusOrder.move(1)
                ControllerAction.LEFT, ControllerAction.UP -> LocalPillFocusOrder.move(-1)
                ControllerAction.ACCEPT -> LocalPillFocusOrder.activate()
                ControllerAction.BACK -> if (showNotice) showNotice = false else showHome = false
                ControllerAction.SECONDARY, ControllerAction.MENU -> showNotice = true
            }
        }
    }
    CompositionLocalProvider(LocalDelosColors provides colors, LocalBackdropHaze provides haze, LocalReducedMotion provides appearance.reducedMotion) {
        Stage(appearance.uiScale / 100f) {
            Box(Modifier.fillMaxSize().drawWithContent { drawContent(); onFrame() }.onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown && it.key == Key.Escape && showNotice) { showNotice = false; true }
                else false
            }) {
                DesktopBackdrop(appearance, colors, Modifier.hazeSource(haze), animate)
                if (showHome) HomePreviewContent(appearance.uiScale / 100f, onBack = { showHome = false }, onUnavailableAction = { showNotice = true })
                else BootContent(
                        DelosStrings["firstrun_boot_tagline"], DelosStrings["firstrun_boot_begin"], DelosStrings["firstrun_boot_skip"],
                        onBegin = { showNotice = false; showHome = true }, onSkip = null,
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

    @Synchronized fun activate(): Boolean {
        val item = ordered.firstOrNull { it.requester === focused } ?: return false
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
