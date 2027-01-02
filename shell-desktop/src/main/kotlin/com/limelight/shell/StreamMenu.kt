package com.limelight.shell

import com.limelight.binding.input.geranos.GeranosPrefs
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalWindowInfo
import com.limelight.DelosStreamActivity
import com.limelight.binding.video.UpscalerStatus
import com.limelight.nvstream.http.HostHttpResponseException
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.Handler
import com.limelight.shell.platform.InputDevice
import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.Looper
import com.limelight.shell.platform.MotionEvent
import com.limelight.shell.platform.StreamBitmap
import com.limelight.shell.platform.StreamRect
import com.limelight.shell.platform.SystemClock
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.settings.GameSettingsStore
import com.limelight.shell.settings.MenuSaveRule
import com.limelight.shell.settings.SettingChoice
import com.limelight.shell.settings.StreamMenuSettings
import com.limelight.shell.side.streamSide
import com.limelight.shell.settings.forLaunch
import com.limelight.shell.ui.Cue
import com.limelight.shell.ui.Feedback
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalFeedback
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.Stage
import com.limelight.shell.side.streamSide
import com.limelight.shell.ui.overVideoColors
import com.limelight.shell.ui.systemAccentHue
import com.limelight.utils.DelosToast
import com.limelight.utils.RumblePreferences
import com.limelight.utils.RumblePresets
import com.limelight.utils.ToastKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import java.io.FileNotFoundException

/**
 * The Delos stream menu on DELOS for Linux (Android: StreamMenu.android.kt, a dialog window of the stream activity): the same
 * [StreamMenuRoot] over the stream, as an overlay of its [StreamSession], with the same shortcut, key and pad handling and the same
 * answers to the menu's rows where the desktop stream has them. While it is open the stream behind it is blurred
 * ([StreamSession.videoBlur]) and the host gives every key and pad motion to [onExternalKey] / [onExternalMotion] (the menu then owns
 * them, as its focused window does on Android). The touch controls (DELOS Geranos), touch sensitivity, zoom and
 * the screen's brightness are where the platform has them ([StreamSession.screenBrightness], [StreamSession.zoomAvailable]). A PlayStation
 * or XBOX stream ([StreamSession.console]) gets the console's rows as on Android: its button, the microphone, gyro aiming, rest mode on Quit.
 */
class StreamMenu(private val game: StreamSession) {
    /**
     * The shortcut is complete; the menu opens (or, when open, closes) once its buttons are let go (the
     * game sees them released).
     */
    private val shortcut = ButtonShortcuts(StreamMenuSettings.additionalButtons(game)) { toggle() }
    private var remove: (() -> Unit)? = null
    private var menuReady = false
    private val externalActions = MutableSharedFlow<ExternalMenuAction>(
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    private val closeRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val analogNavigation = DirectionalRepeater()
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    var isOpen by mutableStateOf(false)
        private set

    /**
     * The stream's first-use hints (how to open this menu, a PlayStation's buttons); B and Esc close them before the game gets them.
     * An input-only stream's message says how to open the menu instead.
     */
    private val hints = StreamHints(game, scope).also { hints -> if (!game.isInputOnly) hints.watch { isOpen } }

    /** Returns whether the stream (or the open menu) must not see [event] (an open hint's B or Esc, the shortcut's final button). */
    fun onKey(event: KeyEvent): Boolean {
        if (!isOpen && hints.onKey(event)) return true
        return shortcut.onKey(event.keyCode, event.action, event.repeatCount)
    }

    /**
     * Opens the menu, or closes the open one with its exit as its own Resume does: the shortcut's press, and a button that stands
     * for it (the Steam Deck's back button for the menu). A close asked before the menu's first frame does nothing.
     */
    fun toggle() {
        if (!isOpen) show()
        else if (menuReady) requestClose()
    }

    /**
     * Every key from the host before the stream sees it: the shortcut, and while the menu is open its moves, Activate and Back
     * (the menu owns every key then; nothing reaches the stream).
     */
    fun onExternalKey(event: KeyEvent): Boolean {
        if (onKey(event)) return true
        if (!isOpen) return false

        externalMenuKeyAction(event.keyCode, event.action, event.repeatCount, event.isCanceled)
            ?.let { externalActions.tryEmit(it) }
        return true
    }

    /** Converts analog movement into focus actions at a controlled repeat rate, without fake keys. */
    fun onExternalMotion(event: MotionEvent): Boolean {
        if (!isOpen || event.source and InputDevice.SOURCE_JOYSTICK != InputDevice.SOURCE_JOYSTICK) return false
        if (event.actionMasked != MotionEvent.ACTION_MOVE) return true

        val horizontal = strongestAxis(event, MotionEvent.AXIS_HAT_X, MotionEvent.AXIS_X)
        val vertical = strongestAxis(event, MotionEvent.AXIS_HAT_Y, MotionEvent.AXIS_Y)
        val direction = when {
            kotlin.math.abs(horizontal) > kotlin.math.abs(vertical) && horizontal <= -ANALOG_THRESHOLD -> MenuDirection.LEFT
            kotlin.math.abs(horizontal) > kotlin.math.abs(vertical) && horizontal >= ANALOG_THRESHOLD -> MenuDirection.RIGHT
            vertical <= -ANALOG_THRESHOLD -> MenuDirection.UP
            vertical >= ANALOG_THRESHOLD -> MenuDirection.DOWN
            else -> null
        }
        // The host hands motion over as it happens: now is the event's time
        if (analogNavigation.shouldMove(direction, SystemClock.uptimeMillis())) {
            externalActions.tryEmit(ExternalMenuAction.Move(direction!!, analogNavigation.repeatCount))
        }
        return true
    }

    private fun strongestAxis(event: MotionEvent, primary: Int, fallback: Int): Float {
        val primaryValue = event.getAxisValue(primary)
        val fallbackValue = event.getAxisValue(fallback)
        return if (kotlin.math.abs(primaryValue) >= kotlin.math.abs(fallbackValue)) primaryValue else fallbackValue
    }

    /** The menu's sounds, made once for the stream (as on Android: a set made anew for every opening cut cues short). */
    private var feedbackOrNull: Feedback? = null
    private val feedback: Feedback get() = feedbackOrNull ?: Feedback().also { feedbackOrNull = it }

    /** Counts what brings the touch controls or takes them away while the menu may be open: its switch follows. */
    private var touchControlsMoves by androidx.compose.runtime.mutableIntStateOf(0)
    fun touchControlsMoved() { touchControlsMoves++ }

    private fun capture(onPicture: (StreamBitmap, StreamRect) -> Unit, onSaved: (Boolean) -> Unit) = game.captureScreenshot(onPicture) { saved ->
        onSaved(saved)
        if (!saved) DelosToast.show(game, com.limelight.R.string.stream_screenshot_failed, DelosToast.SHORT, ToastKind.ERROR)
    }

    private val shotOverlay = StreamShotOverlay(game)

    /** The controller's Share: the camera's screenshot without the menu. What the camera's "Saved" says is a toast here. */
    fun takeScreenshot() {
        if (isOpen || game.isFinishing) return
        captureOverStream { saved -> if (saved) DelosToast.show(game, com.limelight.R.string.stream_screenshot_saved, DelosToast.SHORT, ToastKind.SUCCESS) }
    }

    /** The screenshot with the camera's sound and, over the stream, its effect; with reduced motion no effect, as in the menu. */
    private fun captureOverStream(onSaved: (Boolean) -> Unit) {
        val appearance = AppearanceStore { ProfileStore.currentSettings(game) }.appearance.value
        feedback.also { it.hapticsEnabled = appearance.haptics; it.soundsEnabled = appearance.sounds }.play(Cue.SCREENSHOT)
        if (!appearance.reducedMotion) shotOverlay.play(appearance.stageSize)
        capture(shotOverlay::show, onSaved)
    }

    /** Frees the menu's sounds: the stream is going away. */
    fun release() {
        shotOverlay.end()
        hide()
        feedbackOrNull?.release()
        feedbackOrNull = null
        scope.cancel()
    }

    fun show() {
        if (isOpen || game.isFinishing) return
        shotOverlay.end()
        val appearance = AppearanceStore { ProfileStore.currentSettings(game) }.appearance.value
        val feedback = this.feedback.also { it.hapticsEnabled = appearance.haptics; it.soundsEnabled = appearance.sounds; it.silenceNextFocus() }
        // A PlayStation stream wears the PlayStation theme, as its loader and the shell's PlayStation mode do
        val colors = overVideoColors(appearance, systemAccentHue(game), game.intent.streamSide())
        val host = GameHost(menu = true)
        menuReady = false
        isOpen = true
        remove = game.addOverlay(StreamSession.Z_MENU) {
            LaunchedEffect(Unit) {
                withFrameNanos { }
                menuReady = true
            }
            // The blur behind the menu follows the soft gradient behind the tiles, as far as Android's window blur goes
            val window = LocalWindowInfo.current.containerSize
            host.blurRadius = 50f * minOf(window.width / 1920f, window.height / 1080f)
            CompositionLocalProvider(LocalDelosColors provides colors, LocalFeedback provides feedback, LocalFocusTracker provides remember { FocusTracker() }, LocalReducedMotion provides appearance.reducedMotion,
                com.limelight.shell.ui.LocalEdgeBlur provides appearance.edgeBlur.sigma,
                com.limelight.shell.ui.LocalAmbientMotion provides (!appearance.reducedMotion && !com.limelight.shell.ui.isTvDevice(game))) {
                Stage(appearance.stageSize) { StreamMenuRoot(host, externalActions, closeRequests) }
            }
        }
        // The statistics overlay lies over the menu's overlay and the menu blurs only the video: it stays in front of the blur, sharp
        // (StreamStatsPanel)
        game.statsPanel?.menuOpening()
        feedback.play(Cue.OPEN)
        hints.menuOpened()
    }

    fun hide() {
        val close = remove ?: return
        remove = null
        close()
        game.videoBlur = 0f
        game.statsPanel?.menuClosed()
        analogNavigation.reset()
        menuReady = false
        isOpen = false
        hints.menuClosed { isOpen }
    }

    /** Guide reached the PC (the platform's own way, the Steam Deck's L4): the game's Guide hint has done its job. */
    fun guideSent() = hints.guideSent()

    /** Closes the open menu the way its own Resume does, with its exit (the shortcut's second press). */
    private fun requestClose() {
        if (closeRequests.subscriptionCount.value > 0) closeRequests.tryEmit(Unit) else hide()
    }

    private var bitrateBusy by mutableStateOf(false)
    private var bitrateResult by mutableStateOf<BitrateResult?>(null)

    /** Disconnect or Quit game: back into the new UI through the portal. [askHost]: the game has to be quit there, the end of the stream does not. */
    private fun leave(quit: Boolean, askHost: Boolean = quit) {
        val end = if (askHost) Runnable { game.quitWithoutAsking() } else Runnable { game.disconnect() }
        game.playerLeaves(askHost)
        StreamExit.play(game, quit, end)
    }

    /** Asks the host for [requested] kbps (the Bitrate popover's Apply) and reports what it accepted. */
    private fun applyBitrate(requested: Int, accepted: (Int) -> Unit) {
        if (bitrateBusy) return
        if (!game.connected) {
            bitrateResult = BitrateResult.Failed(BitrateFailure.NOT_CONNECTED)
            return
        }
        bitrateBusy = true
        bitrateResult = null
        // The request blocks: off the UI thread, the answer back on it
        scope.launch {
            val answer = try { Result.success(game.setRuntimeBitrate(requested)) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { Result.failure(e) }
            main.post {
                answer.onSuccess { applied ->
                    if (game.connected && !game.isFinishing) {
                        game.prefConfig.bitrate = applied
                        accepted(applied)
                        bitrateResult = if (applied < requested) BitrateResult.Limited(applied) else BitrateResult.Accepted(applied)
                    }
                }.onFailure { e ->
                    bitrateResult = BitrateResult.Failed(when (e) {
                        is FileNotFoundException -> BitrateFailure.UNSUPPORTED
                        is HostHttpResponseException -> if (e.errorCode == 403) BitrateFailure.DENIED else BitrateFailure.rejected(e.message)
                        else -> BitrateFailure.UNCONFIRMED
                    })
                }
                bitrateBusy = false
            }
        }
    }

    /**
     * The game's per-game store, from the launch identity in its intent; null on a console and for a stream started without one,
     * whose menu changes then go to the profile.
     */
    private val gameStore: GameSettingsStore? by lazy { if (game.console != null) null else GameSettingsStore.forLaunch(game) }

    /**
     * Keeps a menu change of a setting: a PlayStation stream has no per-game settings, so it goes to the PlayStation settings and the
     * next console stream starts with it (owner, 2026-11-25); a PC stream as this game's own value (MenuSaveRule), the profile only
     * without a game.
     */
    private fun keepSetting(values: Map<String, Any>) {
        if (game.console != null) return saveConsole(values)
        MenuSaveRule.save(ProfileStore.currentSettings(game), gameStore, values)
        if (gameStore == null) {
            com.limelight.shell.settings.StreamProfileStore.keep(game, values.keys)
            com.limelight.shell.settings.ConsoleStorage.settle(game, values.keys)
        }
    }

    private fun saveConsole(values: Map<String, Any>) {
        val editor = game.console!!.settings.edit()
        values.forEach { (key, value) ->
            when (value) {
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                else -> editor.putString(key, value.toString())
            }
        }
        editor.apply()
    }

    /** The preferences a change of [key] is kept in (MenuSaveRule): this game's store, else the profile; on a console the PlayStation settings. */
    private fun savedIn(key: String) =
        game.console?.settings ?: MenuSaveRule.target(ProfileStore.currentSettings(game), gameStore, key)

    /**
     * The same handlers without a menu overlay, for a companion screen: its tiles call exactly what the tiles of the menu call. There
     * is nothing to dismiss or blur.
     */
    internal fun companionMenu(): StreamMenuHost = companionHost

    private val companionHost by lazy { GameHost(menu = false) }

    /** What the menu's composables read from and do to the stream: the live [StreamSession]; [menu]: the menu's own overlay (false: none). */
    private inner class GameHost(private val menu: Boolean) : StreamMenuHost {
        private val prefs get() = game.prefConfig

        /** The blur at full strength, window pixels (set by the overlay from the window's size, as Android's from the display's). */
        var blurRadius = 0f

        // A console's stream is named after its console
        override val gameName: String = (if (game.console != null) game.intent.getStringExtra(DelosStreamActivity.EXTRA_PC_NAME) else null)
            ?: game.intent.getStringExtra(DelosStreamActivity.EXTRA_APP_NAME) ?: "Stream"
        override val side = game.intent.streamSide()
        override val inputOnly get() = game.isInputOnly
        override val sensaPad get() = com.limelight.shell.ps.PsDesktopStreams.sensaPad?.invoke() == true
        override val keyboardAndMouse get() = game.console?.supportsKeyboardAndMouse() ?: true
        override fun pressCreateButton() {
            game.playStation?.tapButton(com.limelight.ps.PsButton.SHARE)
        }
        override fun pressXboxButton() { game.tapGuide() }
        override val cloudHours get() = game.cloudHours
        override val leavingQuits get() = game.console?.leavingQuits == true
        override val microphoneAvailable get() = game.console?.microphoneAvailable == true
        override val microphoneRefused get() = game.console?.microphoneRefused == true
        override val microphoneMuted get() = game.console?.microphoneMuted != false
        override fun setMicrophoneMuted(muted: Boolean) { game.console?.setMicrophoneMuted(muted) }
        override val gyroAimAvailable get() = game.console?.gyroAimAvailable == true
        override val gyroAimMode get() = game.console?.gyroAimMode
        override fun setGyroAimMode(mode: String) { game.console?.setGyroAimMode(mode) }
        override fun gyroAimSensitivity(horizontal: Boolean) = game.console?.gyroAimSensitivity(horizontal) ?: 100
        override fun setGyroAimSensitivity(horizontal: Boolean, percent: Int) { game.console?.setGyroAimSensitivity(horizontal, percent) }

        /**
         * Touch sensitivity and zoom where the computer has a touch screen (zoom only while the platform's presenter can zoom the picture).
         * The touchscreen mode is ([allowChangeMouseMode]).
         */
        override val touchscreen get() = com.limelight.shell.ui.hasTouchscreen(game)
        override val zoomAvailable get() = touchscreen && game.zoomAvailable && !inputOnly

        /** The screen's brightness where the platform can set it (a built-in panel's backlight). */
        override val screenBrightnessAvailable get() = game.screenBrightness != null
        override fun dismiss() { if (menu) hide() }

        override val backdropBlurs get() = menu
        override fun setBackdrop(amount: Float) {
            if (menu) game.videoBlur = amount * blurRadius
        }

        /** The menu is part of the stream's window: the stream has the focus again as soon as the menu is gone. */
        override fun runWhenStreamFocused(action: () -> Unit) {
            if (game.isFinishing) return
            main.post { action() }
        }

        override val overlayOn get() = prefs.enablePerfOverlay
        override val overlayCompact get() = prefs.enablePerfOverlayLite
        override fun toggleOverlay() { game.toggleHUD() }
        // The statistics redraw at once; kept like any other menu change here (this game's own value, the PlayStation settings on a console)
        override val overlaySize get() = prefs.statsSize
        override fun setOverlaySize(percent: Int) {
            prefs.statsSize = StatsSize.clamp(percent)
            game.statsPanel?.setSize(prefs.statsSize)
            keepSetting(mapOf(StatsSize.KEY to prefs.statsSize))
        }
        override val statsInMenu get() = if (menu && isOpen) game.statsPanel?.menuBox() else null
        // A desktop has no system on-screen keyboard: Steam's when Steam started DELOS, else the Delos keyboard (StreamSession.systemKeyboard)
        override fun toggleSystemKeyboard() { game.toggleKeyboard() }
        override val systemKeyboard get() = game.systemKeyboard
        // A saved picture shows on the camera itself (a check and "Saved"); only a failure shows the usual toast
        override fun takeScreenshot(onPicture: (StreamBitmap, StreamRect) -> Unit, onSaved: (Boolean) -> Unit) = capture(onPicture, onSaved)
        override fun takeScreenshotOutside(onSaved: (Boolean) -> Unit) {
            if (isOpen) capture({ _, _ -> }, onSaved) else captureOverStream(onSaved)
        }

        override val brightnessPercent get() = game.screenBrightness?.percent ?: 100
        override fun setBrightness(percent: Int) { game.screenBrightness?.set(percent) }

        override val bitrateKbps get() = prefs.bitrate
        override val bitrateBusy get() = this@StreamMenu.bitrateBusy
        override val bitrateResult get() = this@StreamMenu.bitrateResult
        override fun applyBitrate(requested: Int, accepted: (Int) -> Unit) = this@StreamMenu.applyBitrate(requested, accepted)

        // The upscaler and frame generation: the platform's presenter runs them where it can (StreamSurface), live; every change is kept
        // like any other menu change here (this game's own value, the PlayStation settings on a console), as Android's MenuAutoSave keeps
        // upscalerSaveValues and frameGenSaveValues
        private val upscaler get() = game.surfaceController
        override val upscalerAvailable get() = upscaler.isUpscalerAvailable
        override val upscalerRequested get() = upscaler.isUpscalingRequested
        override val upscalerStatus: UpscalerStatus get() = upscaler.upscalingStatus
        override val supersamplingMode get() = upscaler.isSupersamplingMode
        override val supersamplingLevel get() = upscaler.supersamplingLevel
        override val upscalerMode get() = prefs.upscalerMode.index()
        override val upscalerSharpness get() = prefs.upscalerSharpness
        override fun setUpscalingEnabled(on: Boolean) { upscaler.setUpscalingEnabled(on); upscalerChanged() }
        override fun setUpscalingMode(mode: Int) { upscaler.setUpscalingMode(mode); upscalerChanged() }
        override fun setUpscalingSharpness(percent: Int) { upscaler.setUpscalingSharpness(percent); upscalerChanged() }
        override fun setSupersamplingLevel(level: Int) { upscaler.setSupersamplingLevel(level); upscalerChanged() }
        override val pearlNet get() = prefs.pearlNet.index()
        override fun setPearlNet(net: Int) { upscaler.setPearlNet(net); upscalerChanged() }
        private fun upscalerChanged() = keepSetting(com.limelight.shell.settings.upscalerSaveValues(upscaler.isUpscalingRequested,
            prefs.upscalerMode.index(), prefs.pearlNet.index(), prefs.upscalerSharpness, upscaler.supersamplingLevel, prefs.parkedSharpness))

        override val frameGenAvailable get() = upscaler.isFrameGenAvailable
        override val frameGenMultiplier get() = upscaler.frameGenMultiplier
        // Android sets it when the host is made; here at the first read or change, before the change reaches prefConfig
        private var frameGenLastChoice: Int? = null
        override val frameGenChoice get() = frameGenLastChoice ?: if (prefs.frameGenMultiplier > 1) prefs.frameGenMultiplier else 2
        override fun setFrameGenMultiplier(multiplier: Int) {
            frameGenLastChoice = if (multiplier > 1) multiplier else frameGenChoice
            upscaler.setFrameGenMultiplier(multiplier)
            keepSetting(com.limelight.shell.settings.frameGenSaveValues(upscaler.frameGenMultiplier))
        }
        override fun setFrameGenChoice(multiplier: Int) { frameGenLastChoice = multiplier.coerceIn(2, 4) }
        // The same GPU fit verdict Settings greys DELOS Pearl and DELOS Tide out by (StreamMenu.android.kt:552-557)
        private val gpuFit by lazy { com.limelight.shell.settings.GpuFitStore(game) }
        override val gpuVerdict get() = gpuFit.verdict(com.limelight.shell.settings.GpuStream.of(prefs).copy(
                pearl = upscaler.isUpscalingRequested && prefs.upscalerMode == com.limelight.preferences.UpscalerMode.PEARL,
                supersamplingLevel = upscaler.supersamplingLevel,
                frameGenMultiplier = if (upscaler.frameGenMultiplier > 1) upscaler.frameGenMultiplier else frameGenChoice))

        override fun sendClipboard() { game.sendClipboard(true) }
        override fun getClipboard() { game.getClipboard(0) }
        // Ctrl+Shift+Escape (KeyboardTranslator's VK_LCONTROL, VK_LSHIFT, VK_ESCAPE)
        override fun sendTaskManager() { game.sendKeys(shortArrayOf(VK_LCONTROL, VK_LSHIFT, VK_ESCAPE)) }

        // DELOS Geranos (StreamMenu.android.kt:620), without the rows about a motor of the device's own
        override val touchControlsAvailable get() = touchscreen && game.touchControlsSupported
        override val touchControlValues: Map<String, Any> get() =
            // Reading the count follows the controls while the menu is open
            prefs.geranosValues + (GeranosPrefs.ENABLED to (touchControlsMoves >= 0 && game.areTouchControlsShown()))
        override val touchControlRows: List<String> get() {
            val values = touchControlValues + (GeranosPrefs.ENABLED to prefs.geranos)
            // A console has no mouse: its camera is the stick, whatever an older DELOS saved here
            return if (game.console == null) GeranosPrefs.rows(values, hiddenTouchControls)
                else GeranosPrefs.rows(values + (GeranosPrefs.CAMERA to "stick"), hiddenTouchControls + GeranosPrefs.CAMERA)
        }
        private val hiddenTouchControls: Set<String> = setOf(GeranosPrefs.HAPTICS, GeranosPrefs.RUMBLE, GeranosPrefs.FEEL, GeranosPrefs.STRENGTH)
        override val gameRumbleOn get() = prefs.enableRumble
        override fun setTouchControl(key: String, value: Any) {
            if (game.setTouchControl(key, value)) keepSetting(mapOf(key to value))
        }

        // Touch rows: zoom and touch sensitivity as on Android (StreamMenu.android.kt:553)
        override val zoomOn get() = game.zoomOn
        override fun toggleZoom() { game.toggleZoom() }
        // The Keyboard tile: the Delos keyboard over the stream, driven by the pad, a finger or the mouse
        override val fullKeyboardOn get() = game.isFullKeyboardShown
        override fun toggleFullKeyboard() { game.toggleFullKeyboard() }
        override val touchSensitivityOn get() = prefs.enableTouchSensitivity
        override fun toggleTouchSensitivity() {
            prefs.enableTouchSensitivity = !prefs.enableTouchSensitivity
            keepSetting(mapOf("checkbox_enable_touch_sensitivity" to prefs.enableTouchSensitivity))
        }

        // The laboratory's preset logic, live, as on Android: a console keeps it in the PlayStation settings, a PC as this game's own
        // value (the profile without a game); the stream reads prefConfig at every rumble event, so the next event uses the new preset
        override val rumblePreset get() = RumblePreferences.activePreset(
            game.console?.settings ?: gameStore?.preferences ?: ProfileStore.currentSettings(game))
        override fun selectRumblePreset(preset: RumblePresets) {
            if (rumbleUnavailable(preset) != null) return
            RumblePreferences.applyPreset(savedIn(RumblePreferences.FEEL), preset)
            prefs.rumbleProfile = preset.profile
            prefs.rumblePreset = preset
            prefs.rumbleTranslatorEnabled = preset.enabled
        }
        override val controllerRumbleIntensity get() = prefs.controllerRumbleIntensity
        override fun setControllerRumbleIntensity(percent: Int) {
            game.setControllerRumbleIntensity(RumblePreferences.saveIntensity(savedIn(RumblePreferences.INTENSITY), percent))
        }
        override val videoScaleMode: PreferenceConfiguration.ScaleMode get() = prefs.videoScaleMode
        override fun setVideoScaleMode(mode: PreferenceConfiguration.ScaleMode) {
            if (console) game.setConsoleVideoScaleMode(mode)
        }

        // The touchscreen modes (Android: MouseModeController), offered where the computer has a touch screen, all of Android's
        override val allowChangeMouseMode get() = game.mouseModeAvailable
        override val mouseMode get() = game.activeMouseMode
        override fun mouseModes(): List<SettingChoice> =
            com.limelight.shell.settings.SettingsCatalog(game).all.first { it.key == "mouse_mode_list" }.choices
        override fun setMouseMode(mode: Int) = game.setStreamMouseMode(mode)

        // Gyro smoothing: the pads' motion is forwarded through SDL (DELOS for Linux), so the row works as on Android 13; the pad
        // thread reads the volatile prefs.gyroSmoothing at every sample
        override val gyroSmoothingAvailable get() = gyroSmoothingShown(com.limelight.shell.settings.gamepadSensorSdk, false)
        override val gyroSmoothingEnabled get() = com.limelight.shell.settings.gyroSourceEnabled(com.limelight.shell.settings.gamepadSensorSdk,
            mapOf("checkbox_gamepad_motion_sensors" to prefs.gamepadMotionSensors,
                PreferenceConfiguration.DEVICE_MOTION_PREF_STRING to if (prefs.gamepadMotionSensorsFallbackToDevice) PreferenceConfiguration.DEVICE_FALLBACK else PreferenceConfiguration.DEVICE_OFF))
        override val gyroSmoothing get() = prefs.gyroSmoothing
        override fun setGyroSmoothing(percent: Int) {
            prefs.gyroSmoothing = percent.coerceIn(0, 100)
            keepSetting(mapOf("seekbar_gyro_smoothing" to prefs.gyroSmoothing))
        }

        // Ambient mode (More → Visuals): the stream's fill follows at once (StreamSession.ambient); kept in the profile like a menu
        // change of any other setting here (Ambient mode is never a game's own value, MenuSaveRule)
        override val ambientAvailable get() = com.limelight.shell.settings.DesktopDecoders.ambientFill && !inputOnly
        override val ambient get() = game.ambient
        override fun setAmbient(settings: com.limelight.binding.video.AmbientSettings) {
            if (settings == game.ambient) return
            game.ambient = settings
            keepSetting(settings.values())
        }

        override val localMouseCursorVisible get() = game.isLocalMouseCursorVisible
        override fun toggleLocalMouseCursor() {
            game.toggleMouseLocalCursor()
            keepSetting(mapOf("checkbox_mouse_local_cursor" to game.isLocalMouseCursorVisible))
        }

        override val specialKeys get() = game.specialKeys
        override fun sendSpecialKey(index: Int) = game.sendSpecialKey(index)
        override val serverCommands get() = game.serverCmds.orEmpty()
        override fun runServerCommand(index: Int) { game.sendExecServerCmd(index) }

        // Quit on a console: rest mode as the session ends (no game is quit; the console sleeps)
        override fun leave(quit: Boolean) {
            val console = game.console
            if (leavingQuits) return this@StreamMenu.leave(quit, askHost = false)
            if (console == null || !quit) return this@StreamMenu.leave(quit)
            console.rest { leave ->
                game.runOnUiThread {
                    if (game.isFinishing) return@runOnUiThread
                    if (leave) this@StreamMenu.leave(false)
                    else com.limelight.utils.DelosToast.show(game, com.limelight.R.string.xbox_menu_sleep_failed, com.limelight.utils.DelosToast.LONG, com.limelight.utils.ToastKind.ERROR)
                }
            }
        }
    }

    private companion object {
        const val ANALOG_THRESHOLD = .55f
        const val VK_LCONTROL: Short = 162
        const val VK_LSHIFT: Short = 160
        const val VK_ESCAPE: Short = 27
    }
}
