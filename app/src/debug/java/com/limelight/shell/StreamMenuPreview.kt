package com.limelight.shell

import com.limelight.shell.side.PlatformSide
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import com.limelight.binding.video.UpscalerStatus
import com.limelight.preferences.UpscalerMode
import com.limelight.shell.settings.SettingChoice
import com.limelight.utils.RumblePresets
import kotlinx.coroutines.flow.emptyFlow
import kotlin.math.PI
import kotlin.math.sin

/**
 * Debug builds only: the real stream menu on a drawn game scene with fake state, started with
 * `adb shell am start -n io.github.meitoncz.delos.debug/com.limelight.shell.ShellActivity --es preview_screen stream_menu`
 * and optionally `--es preview_page <main|upscaler|bitrate|brightness|more|keys|commands|mouse|rumble|frame_gen>` or a More category
 * `<input|controller|display|visuals|pc|console>` (`console` with `--ez preview_ps true` or `--ez preview_xbox true`),
 * `--ei preview_focus <tile 0..8>`, `--ei preview_row <row of the page to focus>`, `--ei preview_upscaler_mode <0..4, the Mode
 * row's position; 4 = Sharpen only>`, `--ez preview_ps true` (a PlayStation stream's menu) and `--ez preview_animate true` (plays
 * the entrance; without it the menu is already open), `--es preview_input controller` (as if a pad was used last). Handled by `ShellActivity`
 * before the shell, so no profile is needed (docs/GUI.md, "Stream menu preview").
 */
internal object StreamMenuPreview {
    fun from(intent: Intent): (@Composable () -> Unit)? {
        if (intent.getStringExtra("preview_screen") != "stream_menu") return null
        // `--es preview_hint stream_menu`: the stream menu's first-use hint over the open menu, whatever the store says
        FirstUseHintPreview.kind = intent.getStringExtra("preview_hint")?.let { k -> com.limelight.shell.ui.HintKind.entries.firstOrNull { it.key == k } }
        previewInput(intent)
        val page = when (intent.getStringExtra("preview_page")) {
            "more" -> MenuPage.MORE
            "keys" -> MenuPage.KEYS
            "commands" -> MenuPage.COMMANDS
            "overlay" -> MenuPage.OVERLAY
            "brightness" -> MenuPage.BRIGHTNESS
            "bitrate" -> MenuPage.BITRATE
            "upscaler" -> MenuPage.UPSCALER
            "mouse" -> MenuPage.MOUSE
            "rumble" -> MenuPage.RUMBLE
            "frame_gen" -> MenuPage.FRAME_GEN
            "touch" -> MenuPage.TOUCH
            "input" -> MenuPage.INPUT
            "controller" -> MenuPage.CONTROLLER
            "display" -> MenuPage.DISPLAY
            "visuals" -> MenuPage.VISUALS
            "pc" -> MenuPage.PC
            "console" -> MenuPage.CONSOLE
            else -> MenuPage.MAIN
        }
        val focus = BarItem.entries.getOrElse(intent.getIntExtra("preview_focus", 0)) { BarItem.RESUME }
        val start = StreamMenuStart(page, focus, intent.getIntExtra("preview_row", 0), intent.getBooleanExtra("preview_animate", false))
        val upscalerMode = intent.getIntExtra("preview_upscaler_mode", 2)
        val side = when {
            intent.getBooleanExtra("preview_ps", false) -> PlatformSide.PLAYSTATION
            intent.getBooleanExtra("preview_xbox", false) -> PlatformSide.XBOX
            else -> PlatformSide.PC
        }
        // `--es preview_overlay <full|compact|off>` and `--ei preview_stats_size <80..120>`: the Overlay page's state
        val overlay = intent.getStringExtra("preview_overlay") ?: "full"
        val statsSize = intent.getIntExtra("preview_stats_size", StatsSize.DEFAULT)
        val geranos = intent.getStringExtra("preview_geranos")
        val touch = geranos != null || intent.getBooleanExtra("preview_touch", false)
        val hours = intent.getIntExtra("preview_hours", -1).takeIf { it >= 0 }
        val name = intent.getStringExtra("preview_name")
        return { androidx.compose.runtime.CompositionLocalProvider(com.limelight.shell.ui.LocalDelosColors provides com.limelight.shell.ui.overVideoColors(PreviewFixtures.look, null, side)) { StreamMenuPreviewScreen(start, upscalerMode, side, overlay, statsSize, touch, geranos, hours, name) } }
    }
}

/** The menu over the scene; closing it (Resume, B) leaves the scene alone, a tap on it opens the menu again. */
@Composable
private fun StreamMenuPreviewScreen(start: StreamMenuStart, upscalerMode: Int, side: PlatformSide, overlay: String, statsSize: Int, touch: Boolean, geranos: String?, hours: Int?, name: String?) {
    val scene = remember { SceneBackdrop() }
    val host = remember {
        FakeStreamMenuHost(upscalerMode).also {
            it.side = side
            it.touch = touch
            geranos?.let { layout -> it.setTouchControl("checkbox_geranos", true); it.setTouchControl("list_geranos_layout", layout) }
            it.liveBackdrop = scene
            name?.let { n -> it.gameName = n }
            it.cloudHours = hours?.let { left ->
                val start = android.os.SystemClock.elapsedRealtime()
                com.limelight.xbox.XboxHours(com.limelight.xbox.CloudTime(left, 600, resets = com.limelight.xbox.CloudReset.MONTHLY, leftSeconds = if (left == 0) 0 else left * 60 + 59),
                    { android.os.SystemClock.elapsedRealtime() - start }, android.os.SystemClock::elapsedRealtime, System::currentTimeMillis, ask = {}, ended = {})
            }
            it.overlayOn = overlay != "off"
            it.overlayCompact = overlay == "compact"
            it.statsSize = StatsSize.clamp(statsSize)
        }
    }
    var open by remember { mutableStateOf(true) }
    var session by remember { mutableIntStateOf(0) }
    host.onDismiss = { open = false }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val k = stageScale()
    Box(Modifier.fillMaxSize()) {
        // The scene stands in for the stream: blurred behind the menu as the menu's window blurs it, and copied as the stream's picture is
        // (StreamPictureCopy), so the menu's glass shows what it shows in a stream
        GameScene(Modifier.onGloballyPositioned { scene.update(it.size.width, it.size.height, it.positionInWindow(), density) }.graphicsLayer {
            val r = host.backdropAmount * 50f * k
            renderEffect = if (r > .5f) androidx.compose.ui.graphics.BlurEffect(r, r, androidx.compose.ui.graphics.TileMode.Clamp) else null
        })
        if (open) {
            key(session) {
                CompositionLocalProvider(LocalFocusTracker provides remember { FocusTracker() }) {
                    StreamMenuRoot(host, emptyFlow(), emptyFlow(), if (session == 0) start else StreamMenuStart())
                }
            }
        } else {
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { session++; open = true } })
        }
    }
}

/** The scene as the stream's copied picture (StreamPictureCopy): drawn once at 1/8 of its size where it lies. */
private class SceneBackdrop : LiveBackdrop {
    override var frame by mutableStateOf<BackdropFrame?>(null)
        private set

    override fun run(on: Boolean) = Unit

    fun update(width: Int, height: Int, at: Offset, density: androidx.compose.ui.unit.Density) {
        val bounds = androidx.compose.ui.geometry.Rect(at, androidx.compose.ui.geometry.Size(width.toFloat(), height.toFloat()))
        if (width <= 0 || height <= 0 || frame?.bounds == bounds) return
        val image = androidx.compose.ui.graphics.ImageBitmap((width / 8).coerceAtLeast(1), (height / 8).coerceAtLeast(1))
        androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(density, androidx.compose.ui.unit.LayoutDirection.Ltr,
            androidx.compose.ui.graphics.Canvas(image), androidx.compose.ui.geometry.Size(image.width.toFloat(), image.height.toFloat())) { drawGameScene() }
        frame = BackdropFrame(image, bounds)
    }
}

/** A sunset over hills (or the plain [PreviewFixtures.picture]), so the menu (and the Full keyboard preview) is seen on a picture like in a stream. */
@Composable
internal fun GameScene(modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxSize()) { drawGameScene() }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGameScene() {
    PreviewFixtures.picture?.let { return drawRect(it) }
    drawRect(
        Brush.verticalGradient(
            0f to Color(0xFF191347), .35f to Color(0xFF50237E), .55f to Color(0xFFE5518C), .68f to Color(0xFFFF9F5A), .75f to Color(0xFFFFD27A),
        )
    )
    fun hills(base: Float, amplitude: Float, wavelength: Float, phase: Float, color: Color) {
        val path = Path().apply {
            moveTo(0f, size.height)
            var x = 0f
            while (x <= size.width + 8f) {
                lineTo(x, size.height * base - amplitude * size.height * (sin((x / size.width) * 2f * PI.toFloat() * wavelength + phase)).toFloat())
                x += 8f
            }
            lineTo(size.width, size.height)
            close()
        }
        drawPath(path, color)
    }
    hills(.70f, .05f, 1.3f, 0.6f, Color(0xFF8A4A9E))
    hills(.76f, .045f, 1.8f, 2.1f, Color(0xFF5A2A78))
    hills(.84f, .04f, 1.1f, 4.0f, Color(0xFF2E1647))
    drawCircle(Color(0x55FFFFFF), 3f, Offset(size.width * .5f, size.height * .40f))
}

/** The stream menu's [StreamMenuHost] with made-up values: every row works, nothing reaches a stream. */
internal class FakeStreamMenuHost(initialUpscalerMode: Int = 2, private val longLists: Boolean = false) : StreamMenuHost {
    /** A touchscreen's dock with the Touch tile (`--ez preview_touch true`; on with `--es preview_geranos <layout>`). */
    var touch = false
    private var touchValues by mutableStateOf(com.limelight.binding.input.geranos.GeranosPrefs.DEFAULTS)
    override val touchControlsAvailable get() = touch
    override val touchControlValues get() = touchValues
    override fun setTouchControl(key: String, value: Any) { touchValues = touchValues + (key to value) }
    override fun takeScreenshot(onPicture: (android.graphics.Bitmap, android.graphics.Rect) -> Unit, onSaved: (Boolean) -> Unit) { onSaved(true) }
    var onDismiss: () -> Unit = {}
    private val handler = Handler(Looper.getMainLooper())

    override var gameName = "Returnal"
    /** `--ei preview_hours <minutes>`: a cloud game's menu with that much time left. */
    override var cloudHours: com.limelight.xbox.XboxHours? = null
    override fun dismiss() = onDismiss()
    override fun runWhenStreamFocused(action: () -> Unit) = action()

    // The stream menu preview's scene as the stream's picture: copied for the glass and blurred behind the menu
    override var liveBackdrop: LiveBackdrop? = null
    override val backdropBlurs get() = liveBackdrop != null
    var backdropAmount by androidx.compose.runtime.mutableFloatStateOf(0f)
        private set
    override fun setBackdrop(amount: Float) { backdropAmount = amount }

    override var overlayOn = true
    override var overlayCompact = false
    override fun toggleOverlay() {
        if (!overlayOn) overlayOn = true
        else if (!overlayCompact) overlayCompact = true
        else { overlayOn = false; overlayCompact = false }
    }
    var statsSize = StatsSize.DEFAULT
    override val overlaySize get() = statsSize
    override fun setOverlaySize(percent: Int) { statsSize = StatsSize.clamp(percent) }
    override fun toggleSystemKeyboard() = Unit

    override var brightnessPercent = 70
    override fun setBrightness(percent: Int) { brightnessPercent = percent }

    override var bitrateKbps = 50000
    override var bitrateBusy by mutableStateOf(false)
    override var bitrateResult by mutableStateOf<BitrateResult?>(null)
    // A tested Wi-Fi link that carries less than the 225 Mbps guide, so the Bitrate page shows its recommendation row
    override val linkGuidance: com.limelight.shell.link.LinkGuidance? get() = com.limelight.shell.link.linkGuidance(
        com.limelight.shell.link.linkFormat(com.limelight.shell.link.LinkCodec.PYROWAVE, 1920, 1080, 60, false, false)!!,
        com.limelight.nvstream.http.PyroWaveHostInfo.NONE,
        com.limelight.shell.link.LinkTest(180_000, System.currentTimeMillis() - 86_400_000L, com.limelight.shell.link.LinkTransport.WIFI, 50, 1392),
    )
    override fun applyBitrate(requested: Int, accepted: (Int) -> Unit) {
        if (bitrateBusy) return
        bitrateBusy = true
        bitrateResult = null
        handler.postDelayed({
            val applied = minOf(requested, 80000)
            bitrateKbps = applied
            accepted(applied)
            bitrateResult = if (applied < requested) BitrateResult.Limited(applied) else BitrateResult.Accepted(applied)
            bitrateBusy = false
        }, 700)
    }

    override val upscalerAvailable = true
    override var upscalerRequested = true
    override val upscalerStatus get() = if (upscalerRequested) UpscalerStatus.on(UpscalerMode.fromIndex(upscalerMode)) else UpscalerStatus.OFF
    // Like the renderer: a mode that does not scale has nothing to supersample
    override val supersamplingMode get() = UpscalerMode.fromIndex(upscalerMode).scales()
    private var level = 1
    override val supersamplingLevel get() = level
    override var upscalerMode = UpscalerMode.fromIndex(initialUpscalerMode).index()
    override var upscalerSharpness = 50
    override fun setUpscalingEnabled(on: Boolean) { upscalerRequested = on }
    override fun setUpscalingMode(mode: Int) { upscalerMode = mode }
    override fun setUpscalingSharpness(percent: Int) { upscalerSharpness = percent }
    private var chosenNet = 0
    override val pearlNet get() = chosenNet
    override fun setPearlNet(net: Int) { chosenNet = net }
    override fun setSupersamplingLevel(level: Int) { this.level = level }

    override val frameGenAvailable = true
    private var multiplier by mutableIntStateOf(1)
    private var choice = 2
    override val frameGenMultiplier get() = multiplier
    override val frameGenChoice get() = choice
    override fun setFrameGenMultiplier(multiplier: Int) {
        if (multiplier > 1) choice = multiplier
        this.multiplier = multiplier
    }
    override var side = PlatformSide.PC
    // A console takes no keyboard or mouse and has the microphone row, as PsConnection
    override val keyboardAndMouse get() = !console
    override val microphoneAvailable get() = playStation
    private var muted = false
    override val microphoneMuted get() = muted
    override fun setMicrophoneMuted(muted: Boolean) { this.muted = muted }

    /** What only some devices have (`preview_screen companion`): gyro aiming on a console, gyro smoothing and a measured GPU that keeps up. */
    var everything = false
    override val gpuVerdict get() = if (!everything) null else com.limelight.binding.video.GpuFit.Fit.FITS.let { com.limelight.shell.settings.GpuVerdict(it, true, it, 60, 120, 1080) }
    private var aim by mutableStateOf("aim")
    private var aimH by mutableIntStateOf(100)
    private var aimV by mutableIntStateOf(80)
    private var smoothing by mutableIntStateOf(30)
    override val gyroAimMode get() = aim.takeIf { everything && console }
    override val gyroAimAvailable get() = gyroAimMode != null && aim != "off"
    override fun setGyroAimMode(mode: String) { aim = mode }
    override fun gyroAimSensitivity(horizontal: Boolean) = if (horizontal) aimH else aimV
    override fun setGyroAimSensitivity(horizontal: Boolean, percent: Int) { if (horizontal) aimH = percent else aimV = percent }
    override val gyroSmoothingAvailable get() = everything
    override val gyroSmoothingEnabled get() = everything
    override val gyroSmoothing get() = smoothing
    override fun setGyroSmoothing(percent: Int) { smoothing = percent }
    private var fit by mutableStateOf(com.limelight.preferences.PreferenceConfiguration.ScaleMode.FIT)
    override val videoScaleMode get() = fit
    override fun setVideoScaleMode(mode: com.limelight.preferences.PreferenceConfiguration.ScaleMode) { fit = mode }

    override fun sendClipboard() = Unit
    override fun getClipboard() = Unit
    override fun sendTaskManager() = Unit
    override var zoomOn = false
    override fun toggleZoom() { zoomOn = !zoomOn }
    override var onscreenControlsOn = false
    override fun toggleOnscreenControls() { onscreenControlsOn = !onscreenControlsOn }
    private var opacity = 90
    override val oscOpacity get() = opacity
    override fun setOscOpacity(percent: Int) { opacity = percent }
    override var fullKeyboardOn = false
    override fun toggleFullKeyboard() { fullKeyboardOn = !fullKeyboardOn }
    override var touchSensitivityOn = false
    override fun toggleTouchSensitivity() { touchSensitivityOn = !touchSensitivityOn }

    // Live rumble feel selection state
    override var rumblePreset by mutableStateOf<RumblePresets?>(RumblePresets.ORIGINAL)
    override fun selectRumblePreset(preset: RumblePresets) { rumblePreset = preset }
    private var rumbleIntensity by mutableIntStateOf(100)
    override val controllerRumbleIntensity get() = rumbleIntensity
    override fun setControllerRumbleIntensity(percent: Int) { rumbleIntensity = percent }

    // Ambient mode on More → Visuals (the preview has no stream: only the rows change)
    override val ambientAvailable = true
    private var ambientSettings by mutableStateOf(com.limelight.binding.video.AmbientSettings())
    override val ambient get() = ambientSettings
    override fun setAmbient(settings: com.limelight.binding.video.AmbientSettings) { ambientSettings = settings }

    override val allowChangeMouseMode = true
    private var mode = 0
    override val mouseMode get() = mode
    override fun mouseModes() = listOf(
        SettingChoice("Multi-touch", "0"), SettingChoice("Trackpad", "1"), SettingChoice("Relative", "2"),
        SettingChoice("Classic mouse", "3"), SettingChoice("Disabled", "4"), SettingChoice("Multi-touch, buttons swapped", "5"),
    )
    override fun setMouseMode(mode: Int) { this.mode = mode }
    override var localMouseCursorVisible = false
    override fun toggleLocalMouseCursor() { localMouseCursorVisible = !localMouseCursorVisible }

    override val specialKeys = listOf(
        "Esc", "Tab", "Ctrl + C", "Ctrl + V", "Ctrl + Alt + Delete", "Alt + Tab", "Alt + F4", "Win", "Win + D", "Win + Tab",
        "Print Screen", "F1", "F5", "F11", "F12", "Ctrl + Shift + Esc",
    ) + if (longLists) listOf(
        "Ctrl + A", "Ctrl + X", "Ctrl + Z", "Ctrl + Y", "Ctrl + S", "Ctrl + F", "Ctrl + W", "Ctrl + T", "Ctrl + Shift + T", "Win + L", "Win + E", "Win + R", "F2", "F10",
    ) else emptyList()
    override fun sendSpecialKey(index: Int) = Unit
    override val serverCommands = listOf("Restart the game", "Open Steam Big Picture", "Sleep the PC", "Toggle HDR") + if (longLists) listOf(
        "Mute the PC", "Lock the PC", "Show the desktop", "Restart the PC", "Close the launcher", "Start the recorder", "Stop the recorder", "Switch to the TV",
    ) else emptyList()
    override fun runServerCommand(index: Int) = Unit

    override fun leave(quit: Boolean) = Unit
}
