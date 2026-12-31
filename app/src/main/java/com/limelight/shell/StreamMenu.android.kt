package com.limelight.shell

import com.limelight.binding.input.geranos.GeranosPrefs
import com.limelight.shell.platform.ShellKeys
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.provider.Settings
import android.os.Build
import android.view.InputDevice
import com.limelight.shell.platform.KeyEvent
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentDialog
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.limelight.utils.DelosToast
import com.limelight.utils.ToastKind
import kotlin.math.roundToInt
import com.limelight.DelosStreamActivity
import com.limelight.binding.input.KeyboardTranslator
import com.limelight.console.ConsoleConnection
import com.limelight.nvstream.http.HostHttpResponseException
import com.limelight.nvstream.http.PyroWaveHostInfo
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.link.LinkCodec
import com.limelight.shell.link.LinkGuidance
import com.limelight.shell.link.LinkTestStore
import com.limelight.shell.link.currentTransport
import com.limelight.shell.settings.forLaunch
import com.limelight.shell.link.linkFormat
import com.limelight.shell.link.linkGuidance
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.settings.GameSettingsStore
import com.limelight.shell.settings.StreamMenuSettings
import com.limelight.shell.settings.MenuAutoSave
import com.limelight.shell.settings.MenuSaveRule
import com.limelight.shell.settings.MenuSavedSetting
import com.limelight.shell.settings.gyroSmoothingSaveValues
import com.limelight.shell.settings.upscalerSaveValues
import com.limelight.shell.settings.frameGenSaveValues
import com.limelight.shell.ui.Feedback
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalFeedback
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.Stage
import com.limelight.shell.side.streamSide
import com.limelight.shell.ui.overVideoColors
import com.limelight.shell.ui.systemAccentHue
import com.limelight.utils.ExternalDisplayControlActivity
import com.limelight.utils.RumblePreferences
import com.limelight.utils.RumbleCapabilities
import com.limelight.utils.RumblePresets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException

/**
 * The Delos stream menu (the prototype's `#quickmenu`, "Console tiles"): over the lower part of the stream the game's
 * name and one row of nine glass tiles (Resume, Keyboard, Overlay, Brightness, Bitrate, Upscaler, More, Disconnect,
 * Quit game) with the complete help of the focused tile under them; the pages behind the tiles open in a popover above the tile that opened them. It opens with
 * Select + Start and the player's own buttons (StreamMenuSettings), a phone's Back gesture or a remote's Back, a swipe up from the band above the bottom edge (unless turned off; beside DELOS Geranos from its free middle) and every
 * way the classic menu opened. It is its own window, so the controller does not reach the game while it is
 * open. This class is that window and the bridge to the stream ([GameHost]); what is drawn is [StreamMenuRoot].
 * Created by DelosStreamActivity (a small "Delos:" hook).
 */
class StreamMenu(private val game: DelosStreamActivity) {
    val swipe = StreamMenuSettings.swipe(game)

    /** Counts what brings the touch controls or takes them away while the menu may be open: its switch follows. */
    private var touchControlsMoves by mutableIntStateOf(0)
    fun touchControlsMoved(inputOnly: Boolean) {
        touchControlsMoves++
        if (inputOnly) onScreenControlsMoved()
    }

    init {
        // A stream started without the shell (a shortcut, a link) still gets the TV look in its menu
        com.limelight.shell.ui.TvLook.on = com.limelight.shell.ui.isTvDevice(game)
    }

    /**
     * The shortcut is complete; the menu opens (or, when open, closes) once its buttons are let go (the
     * game sees them released).
     */
    private val shortcut = ButtonShortcuts(StreamMenuSettings.additionalButtons(game)) {
        if (!isOpen) show()
        else if (menuReady) requestClose()
    }
    private val edgeGesture = StreamMenuSwipeGesture()
    private var dialog: ComponentDialog? = null
    private var menuReady = false
    private val externalActions = MutableSharedFlow<ExternalMenuAction>(
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    private val closeRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val analogNavigation = DirectionalRepeater()

    val isOpen: Boolean get() = dialog?.isShowing == true

    /** The stream's first-use hints (how to open this menu, a PlayStation's buttons); B closes them before the game gets it. */
    private val hints = StreamHints(game)

    /** Whether one of them shows; from any thread. */
    val hintOpen: Boolean get() = hints.open

    /** The stream connected: its hints appear once its first picture shows. */
    fun streamStarted() = hints.streamStarted()

    /** What an input-only stream shows in place of its picture; null for every other stream. */
    private val inputOnly = if (game.isInputOnly) InputOnlyOverlay(game) else null

    /** The input-only stream runs and its loader is gone. */
    fun showInputOnly() { inputOnly?.show() }

    /** The on-screen controls of an input-only stream were laid out again. */
    fun onScreenControlsMoved() { inputOnly?.controlsMoved() }

    /** The keyboard's Ctrl+Shift+M (StreamMenuKeyboard): opens the menu, or closes it when open, as the buttons' shortcut does. */
    private val keyboardShortcut = com.limelight.shell.settings.StreamMenuKeyboard.Combo()

    /** Returns whether the stream (or the open menu) must not see [event] (the shortcut's final button, the keyboard shortcut's M). */
    fun onKey(event: KeyEvent): Boolean {
        if (!isOpen && hints.onKey(event)) return true
        val step = keyboardShortcut.onKey(event.keyCode, event.action, event.repeatCount,
            event.isCtrlPressed, event.isAltPressed, event.isShiftPressed, event.isMetaPressed)
        if (step == com.limelight.shell.settings.StreamMenuKeyboard.Step.OPEN) {
            if (!isOpen) show() else if (menuReady) requestClose()
        }
        if (step != com.limelight.shell.settings.StreamMenuKeyboard.Step.PASS) return true
        return shortcut.onKey(event.keyCode, event.action, event.repeatCount, game.controllerButton(event))
    }

    /**
     * Accepts controller and keyboard input from the activity on the built-in display. Android
     * deliberately sends untargeted controller input only to the globally focused display, so an
     * external-display menu cannot receive it through its own window. We forward semantic UI actions
     * instead of injecting synthetic key events into the TV window. While the menu is open it owns
     * every key event, as its focused window does on-device: nothing reaches the stream.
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
        if (analogNavigation.shouldMove(direction, event.eventTime)) {
            externalActions.tryEmit(ExternalMenuAction.Move(direction!!, analogNavigation.repeatCount))
        }
        return true
    }

    private fun strongestAxis(event: MotionEvent, primary: Int, fallback: Int): Float {
        val primaryValue = event.getAxisValue(primary)
        val fallbackValue = event.getAxisValue(fallback)
        return if (kotlin.math.abs(primaryValue) >= kotlin.math.abs(fallbackValue)) primaryValue else fallbackValue
    }

    /**
     * The bottom band only takes a recognized menu swipe. Pending touches reach their normal targets;
     * recognition cancels those targets before the menu opens.
     */
    fun onTouch(event: MotionEvent): Boolean {
        if (!swipe) return false
        val height = game.window.decorView.height.takeIf { it > 0 } ?: return false
        val decision = when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val view = game.window.decorView
                val inset = ViewCompat.getRootWindowInsets(view)?.getInsets(WindowInsetsCompat.Type.systemGestures())?.bottom ?: 0
                val minDeadEdge = (StreamMenuSwipe.MIN_DEAD_EDGE_DP * game.resources.displayMetrics.density).roundToInt()
                val starts = game.touchControlsBeginMenuSwipe(event.x, event.y, maxOf(inset, minDeadEdge).toFloat())
                    ?: StreamMenuSwipe.starts(StreamMenuSwipe.zone(height, inset, minDeadEdge), event.y)
                edgeGesture.down(starts, event.x, event.y)
            }
            MotionEvent.ACTION_MOVE -> edgeGesture.move(event.x, event.y, height)
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> edgeGesture.additionalPointer()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> edgeGesture.end()
            else -> return false
        }
        if (decision == StreamMenuSwipeGesture.Decision.Capture) {
            game.cancelStreamTouch(event)
            if (!isOpen) show()
        }
        return decision != StreamMenuSwipeGesture.Decision.Pass
    }

    /**
     * The menu's sounds and haptics, made once for the stream: a set made anew for every opening decoded the sounds and built their
     * tracks each time, and a cue played on a track that new could come out cut short (owner, 2026-11-25).
     */
    private var feedbackOrNull: Feedback? = null
    private val feedback: Feedback get() = feedbackOrNull ?: Feedback(game).also { feedbackOrNull = it }

    private fun capture(onPicture: (android.graphics.Bitmap, android.graphics.Rect) -> Unit, onSaved: (Boolean) -> Unit) {
        game.captureScreenshot({ bitmap, where -> onPicture(bitmap, where) }) { saved ->
            onSaved(saved)
            if (!saved) DelosToast.show(game, com.limelight.R.string.stream_screenshot_failed, DelosToast.SHORT, ToastKind.ERROR)
        }
    }

    private val shotOverlay = StreamShotOverlay(game)

    /** The controller's Share (ControllerHandler): the camera's screenshot without the menu. What the camera's "Saved" says is a toast here. */
    fun takeScreenshot() = captureOverStream { saved ->
        if (saved) DelosToast.show(game, com.limelight.R.string.stream_screenshot_saved, DelosToast.SHORT, ToastKind.SUCCESS)
    }

    /** The screenshot with the camera's sound and, over the stream, its effect; with reduced motion no effect, as in the menu. */
    private fun captureOverStream(onSaved: (Boolean) -> Unit) {
        val appearance = AppearanceStore { ProfileStore.currentSettings(game) }.appearance.value
        feedback.also { it.hapticsEnabled = appearance.haptics; it.soundsEnabled = appearance.sounds; it.view = game.window.decorView }
            .play(com.limelight.shell.ui.Cue.SCREENSHOT)
        val video = game.streamPictureView()
        if (!appearance.reducedMotion && video != null) {
            val at = IntArray(2).also(video::getLocationInWindow)
            shotOverlay.play(android.graphics.Rect(at[0], at[1], at[0] + video.width, at[1] + video.height), appearance.stageSize)
        }
        capture(shotOverlay::show, onSaved)
    }

    /** Frees the menu's sounds: the stream activity is going away. */
    fun release() {
        shotOverlay.end()
        feedbackOrNull?.release()
        feedbackOrNull = null
    }

    fun show() {
        if (isOpen || game.isFinishing) return
        shotOverlay.end()
        hints.menuOpened()
        inputOnly?.menuOpen = true
        val appearance = AppearanceStore { ProfileStore.currentSettings(game) }.appearance.value
        val feedback = this.feedback.also { it.hapticsEnabled = appearance.haptics; it.soundsEnabled = appearance.sounds; it.watchKishi(true); it.silenceNextFocus() }
        val stats = game.statsPanel
        val d = object : ComponentDialog(game, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen) {
            private var closing = false

            // The statistics overlay is drawn by the stream's window again before this one goes (StreamStatsPanel.menuClosing)
            override fun dismiss() {
                if (closing) return
                closing = true
                if (stats == null || game.isFinishing) super.dismiss() else stats.menuClosing { super.dismiss() }
            }
        }
        d.window?.apply {
            setBackgroundDrawable(ColorDrawable(AndroidColor.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_FULLSCREEN)
            if (game.isOnExternalDisplay()) addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
            attributes = attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS }
            WindowCompat.setDecorFitsSystemWindows(this, false)
        }
        // A PlayStation stream wears the PlayStation theme, as its loader and the shell's PlayStation mode do
        val colors = overVideoColors(appearance, systemAccentHue(game), game.intent.streamSide())
        val host = GameHost(d)
        menuReady = false
        val composeView = ComposeView(d.context).apply {
            setContent {
                LaunchedEffect(Unit) {
                    withFrameNanos { }
                    menuReady = true
                }
                CompositionLocalProvider(LocalDelosColors provides colors, LocalFeedback provides feedback, LocalFocusTracker provides remember { FocusTracker() }, LocalReducedMotion provides appearance.reducedMotion,
                    com.limelight.shell.ui.LocalEdgeBlur provides appearance.edgeBlur.sigma,
                    com.limelight.shell.ui.LocalAmbientMotion provides (!appearance.reducedMotion && !com.limelight.shell.ui.isTvDevice(d.context)),
                    // The tiles' glass follows the device's tilt as the shell's does; the sensor stops with the menu's composition
                    com.limelight.shell.ui.LocalGlassLight provides com.limelight.shell.ui.rememberGlassLight(
                        moves = !appearance.reducedMotion && !com.limelight.shell.ui.isTvDevice(d.context), resumed = game)) {
                    Stage(appearance.stageSize) { StreamMenuRoot(host, externalActions, closeRequests) }
                }
            }
        }
        val root = FrameLayout(d.context)
        root.addView(composeView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // The stream behind the menu is blurred, so the statistics overlay is drawn in the menu's window too while it is open, in front of
        // the blur, sharp (StreamStatsPanel)
        stats?.menuOpening(root, root.childCount)
        // The same goes for a toast: the window's own host draws it, the topmost layer of the window (above the tiles, the popover and the
        // statistics), sharp; the stream window's host stops while this one is up and carries on where it was when the window is gone
        val toastCover = DelosToastOverlay.coverView(game, d.context, appearance)
        if (toastCover != null) {
            root.addView(toastCover.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        d.setContentView(root)
        // While the menu is open the buttons reach its window, not the stream: the shortcut closes it again
        d.setOnKeyListener { _, _, event -> VolumeHud.dispatch(game, event) || onKey(event) }
        d.setOnDismissListener {
            toastCover?.release?.invoke()
            stats?.menuClosed()
            analogNavigation.reset()
            menuReady = false
            dialog = null
            flushAutoSave()
            hints.menuClosed()
            inputOnly?.menuOpen = false
        }
        // The menu takes the input: what is held on the PC is let go (DelosStreamActivity.releaseHeldInput)
        game.releaseHeldInput()
        dialog = d
        d.show()
        d.window?.let { w ->
            WindowCompat.getInsetsController(w, w.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        feedback.view = d.window?.decorView
        feedback.play(com.limelight.shell.ui.Cue.OPEN)
    }

    fun hide() {
        dialog?.dismiss()
    }

    /** Closes the open menu the way its own Resume does, with its exit (the shortcut's second press). */
    private fun requestClose() {
        if (closeRequests.subscriptionCount.value > 0) closeRequests.tryEmit(Unit) else hide()
    }

    /** The external display can disappear without giving its dialog a normal dismiss sequence. */
    fun closeForDisplayRemoval() {
        hide()
    }

    private var bitrateBusy by mutableStateOf(false)
    private var bitrateResult by mutableStateOf<BitrateResult?>(null)

    // Delos: the stream's brightness in percent for this stream, -1 = the system's (from Moonlight X's
    // brightness slider)
    private var brightness = -1

    private fun brightnessPercent(): Int {
        if (brightness >= 0) return brightness
        val system = runCatching { Settings.System.getInt(game.contentResolver, Settings.System.SCREEN_BRIGHTNESS) }.getOrDefault(128)
        return (system * 100 / 255).coerceIn(5, 100) / 5 * 5
    }

    /**
     * Sets this device's screen brightness while the stream runs: the stream window's (and the menu's, so
     * the change shows at once), or the controller Activity's when the stream is on an external display,
     * whose window brightness the TV ignores.
     */
    private fun applyBrightness(percent: Int, menu: ComponentDialog?) {
        brightness = percent
        if (game.isOnExternalDisplay()) {
            ExternalDisplayControlActivity.setStreamBrightness(percent / 100f)
            return
        }
        for (window in listOfNotNull(game.window, menu?.window)) {
            window.attributes = window.attributes.apply { screenBrightness = percent / 100f }
        }
    }

    /** Disconnect or Quit game: back into the new UI through the portal. [askHost]: the game has to be quit there, the end of the stream does not. */
    private fun leave(quit: Boolean, askHost: Boolean = quit) {
        val end = if (askHost) Runnable { game.quitWithoutAsking() } else Runnable { game.disconnect() }
        game.playerLeaves()
        StreamExit.play(game, quit, end)
    }

    /** Runs [action] once the stream's input window has focus again (after the menu closed). */
    private fun whenGameFocused(action: () -> Unit) {
        if (game.isFinishing) return
        val inputFocused = if (game.isOnExternalDisplay()) {
            ExternalDisplayControlActivity.instance?.hasWindowFocus() == true
        } else {
            game.hasWindowFocus()
        }
        if (!inputFocused) {
            game.window.decorView.postDelayed({ whenGameFocused(action) }, 50)
            return
        }
        action()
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
        game.lifecycleScope.launch {
            try {
                val applied = withContext(Dispatchers.IO) { game.conn.setRuntimeBitrate(requested) }
                if (game.connected && !game.isFinishing) {
                    game.prefConfig.bitrate = applied
                    accepted(applied)
                    bitrateResult = if (applied < requested) BitrateResult.Limited(applied) else BitrateResult.Accepted(applied)
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                bitrateResult = BitrateResult.Failed(when (e) {
                    is FileNotFoundException -> BitrateFailure.UNSUPPORTED
                    is HostHttpResponseException -> if (e.errorCode == 403) BitrateFailure.DENIED else BitrateFailure.rejected(e.message)
                    else -> BitrateFailure.UNCONFIRMED
                })
            } finally { bitrateBusy = false }
        }
    }

    /**
     * The game's per-game store, from the launch identity in its intent; null on a console and for a stream started without
     * one (no snapshot, PC or app ID), whose menu changes then go to the profile.
     */
    private val gameStore: GameSettingsStore? by lazy {
        if (game.conn is ConsoleConnection) null else GameSettingsStore.forLaunch(game)
    }

    /** Keeps a menu change of a setting as this game's own value (MenuSaveRule); the profile only without a game. */
    private fun keepSetting(values: Map<String, Any>) {
        MenuSaveRule.save(ProfileStore.currentSettings(game), gameStore, values)
        if (gameStore == null) {
            com.limelight.shell.settings.StreamProfileStore.keep(game, values.keys)
            com.limelight.shell.settings.ConsoleStorage.settle(game, values.keys)
        }
    }

    /** The same for a setting a console stream reads from the PlayStation settings and the menu did not keep there: a PC stream only. */
    private fun keepPcSetting(key: String, value: Any) {
        if (game.conn !is ConsoleConnection) keepSetting(mapOf(key to value))
    }

    /**
     * Where the debounced menu settings go. A PlayStation stream has no per-game settings: what the menu changes is kept in the
     * PlayStation settings, so the next console stream starts with it (owner, 2026-11-25). A PC stream follows MenuSaveRule.
     */
    private fun saveTarget(values: Map<String, Any>) {
        if (game.conn is ConsoleConnection) saveConsole(values) else keepSetting(values)
    }

    private fun saveConsole(values: Map<String, Any>) {
        val editor = (game.conn as ConsoleConnection).settings.edit()
        values.forEach { (key, value) ->
            when (value) {
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                else -> editor.putString(key, value.toString())
            }
        }
        editor.apply()
    }
    private val autoSaveHandler = com.limelight.shell.platform.Handler(com.limelight.shell.platform.Looper.getMainLooper())
    private val autoSaveTick = Runnable { autoSave.tick(); scheduleAutoSave() }
    private val autoSave = MenuAutoSave(MenuAutoSave.DELAY_MS, com.limelight.shell.platform.SystemClock::uptimeMillis, ::liveValues, ::saveTarget)

    /** The live upscaler and supersampling controls of the running stream. */
    private val upscaler get() = game.surfaceController

    /** The live value of [setting] as the stream has it now (read when written, so the last change wins). */
    private fun liveValues(setting: MenuSavedSetting): Map<String, Any> = when (setting) {
        MenuSavedSetting.UPSCALER -> upscalerSaveValues(upscaler.isUpscalingRequested, game.prefConfig.upscalerMode.index(), game.prefConfig.pearlNet.index(), game.prefConfig.upscalerSharpness, upscaler.supersamplingLevel,
            game.prefConfig.parkedSharpness)
        MenuSavedSetting.GYRO_SMOOTHING -> gyroSmoothingSaveValues(game.prefConfig.gyroSmoothing)
        MenuSavedSetting.FRAME_GEN -> frameGenSaveValues(upscaler.frameGenMultiplier)
        MenuSavedSetting.AMBIENT -> game.ambient.values()
        MenuSavedSetting.OVERLAY_SIZE -> mapOf(StatsSize.KEY to game.prefConfig.statsSize)
    }

    /** Called only by a user's change of a menu row (never while the menu opens). */
    private fun menuSettingChanged(setting: MenuSavedSetting) {
        autoSave.changed(setting)
        scheduleAutoSave()
    }

    private fun scheduleAutoSave() {
        autoSaveHandler.removeCallbacks(autoSaveTick)
        autoSave.nextDelay()?.let { autoSaveHandler.postDelayed(autoSaveTick, it) }
    }

    /** Writes the pending menu changes now: the menu closed or the stream ends. */
    fun flushAutoSave() {
        autoSaveHandler.removeCallbacks(autoSaveTick)
        autoSave.flush()
    }

    /**
     * The same handlers without a menu window, for the companion screen on the other panel (docs/DUAL_SCREEN.md): its tiles call
     * exactly what the tiles of the menu on the main panel call. There is no window to dismiss or blur; brightness applies to the stream's.
     */
    internal fun companionMenu(): StreamMenuHost = companionHost

    private val companionHost by lazy { GameHost(null) }

    /** What the menu's composables read from and do to the stream: the live [DelosStreamActivity], with [menu] as the menu's own window (null: none, see [companionMenu]). */
    private inner class GameHost(private val menu: ComponentDialog?) : StreamMenuHost {
        private val prefs get() = game.prefConfig
        private val classic get() = game.gameMenuCallbacks

        // A console's stream is named after its console
        override val gameName: String = (if (game.conn is ConsoleConnection) game.intent.getStringExtra(DelosStreamActivity.EXTRA_PC_NAME) else null)
            ?: game.intent.getStringExtra(DelosStreamActivity.EXTRA_APP_NAME) ?: "Stream"
        override val side = game.intent.streamSide()
        override val inputOnly get() = game.isInputOnly
        override val sensaPad get() = com.limelight.binding.input.razer.RazerHapticsOutput.sensaConnected(game)
        override val touchscreen = game.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_TOUCHSCREEN)
        override val zoomAvailable get() = touchscreen && !inputOnly
        override val screenBrightnessAvailable = !com.limelight.shell.ui.isTvDevice(game)
        override fun pressCreateButton() {
            (game.conn as? com.limelight.ps.PsConnection)?.tapButton(com.limelight.ps.PsButton.SHARE)
        }
        override fun pressXboxButton() { game.tapGuide() }
        override val cloudHours get() = game.cloudHours
        override val leavingQuits get() = (game.conn as? ConsoleConnection)?.leavingQuits == true
        override val microphoneAvailable get() = (game.conn as? ConsoleConnection)?.microphoneAvailable == true
        override val microphoneRefused get() = (game.conn as? ConsoleConnection)?.microphoneRefused == true
        override val microphoneMuted get() = (game.conn as? ConsoleConnection)?.microphoneMuted != false
        override fun setMicrophoneMuted(muted: Boolean) { (game.conn as? ConsoleConnection)?.setMicrophoneMuted(muted) }
        override val gyroAimAvailable get() = (game.conn as? ConsoleConnection)?.gyroAimAvailable == true
        override val gyroAimMode get() = (game.conn as? ConsoleConnection)?.gyroAimMode
        override fun setGyroAimMode(mode: String) { (game.conn as? ConsoleConnection)?.setGyroAimMode(mode) }
        override fun gyroAimSensitivity(horizontal: Boolean) = (game.conn as? ConsoleConnection)?.gyroAimSensitivity(horizontal) ?: 100
        override fun setGyroAimSensitivity(horizontal: Boolean, percent: Int) { (game.conn as? ConsoleConnection)?.setGyroAimSensitivity(horizontal, percent) }
        override fun dismiss() { menu?.dismiss() }

        // The whole stream behind the menu is blurred (the way leaving a stream does it): a window can only blur what lies
        // behind its whole rectangle, so not the tiles one by one. Android 12 and newer, with window blur enabled.
        private val blurRadius = run {
            val m = game.resources.displayMetrics
            50f * minOf(m.widthPixels / 1920f, m.heightPixels / 1080f)
        }
        private val blurOn = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && game.getSystemService(WindowManager::class.java).isCrossWindowBlurEnabled
        override val backdropBlurs get() = blurOn
        override val liveBackdrop: LiveBackdrop? = if (menu != null) StreamPictureCopy({ game.streamPictureView() }, { menu.window?.decorView }) else null
        override val statsInMenu get() = if (menu != null) game.statsPanel?.menuBox() else null
        init {
            if (blurOn) menu?.window?.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        }
        override fun setBackdrop(amount: Float) {
            if (!blurOn || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
            val w = menu?.window ?: return
            // New window attributes are a round trip to the window manager: only when the radius really changes
            val radius = (amount * blurRadius).toInt()
            if (w.attributes.blurBehindRadius != radius) w.attributes = w.attributes.apply { blurBehindRadius = radius }
        }
        override fun runWhenStreamFocused(action: () -> Unit) = whenGameFocused(action)
        override val keyboardAndMouse get() = game.conn?.supportsKeyboardAndMouse() ?: true

        override val overlayOn get() = prefs.enablePerfOverlay
        override val overlayCompact get() = prefs.enablePerfOverlayLite
        override fun toggleOverlay() { game.toggleHUD() }
        // The statistics redraw at once; kept like the upscaler (MenuAutoSave), so a slider drag writes once
        override val overlaySize get() = prefs.statsSize
        override fun setOverlaySize(percent: Int) {
            prefs.statsSize = StatsSize.clamp(percent)
            game.statsPanel?.setSize(prefs.statsSize)
            this@StreamMenu.menuSettingChanged(MenuSavedSetting.OVERLAY_SIZE)
        }
        override fun toggleSystemKeyboard() { game.toggleKeyboard() }
        // A saved picture shows on the camera itself (a check and "Saved"); only a failure shows the usual toast
        override fun takeScreenshot(onPicture: (android.graphics.Bitmap, android.graphics.Rect) -> Unit, onSaved: (Boolean) -> Unit) {
            capture(onPicture, onSaved)
        }
        override fun takeScreenshotOutside(onSaved: (Boolean) -> Unit) {
            if (isOpen) capture({ _, _ -> }, onSaved) else captureOverStream(onSaved)
        }

        override val brightnessPercent get() = this@StreamMenu.brightnessPercent()
        override fun setBrightness(percent: Int) { applyBrightness(percent, menu) }

        override val bitrateKbps get() = prefs.bitrate
        override val bitrateBusy get() = this@StreamMenu.bitrateBusy
        override val bitrateResult get() = this@StreamMenu.bitrateResult
        override fun applyBitrate(requested: Int, accepted: (Int) -> Unit) = this@StreamMenu.applyBitrate(requested, accepted)

        private val linkTests by lazy { LinkTestStore(game) }
        private val pcUuid: String? = game.intent.getStringExtra(DelosStreamActivity.EXTRA_PC_UUID)

        // The format asked for, the last link test of this PC on the current kind of network and, for PyroWave, the stream's own
        // drop counters. The PC's own link speed is not known here (it is read when testing). An ordinary codec shows the row
        // only once a test exists: testing happens in Settings, before connecting.
        override val linkGuidance: LinkGuidance? get() {
            val codec = when {
                upscaler.isPyroWave -> LinkCodec.PYROWAVE
                else -> when (prefs.videoFormat) {
                    PreferenceConfiguration.FormatOption.FORCE_AV1 -> LinkCodec.AV1
                    PreferenceConfiguration.FormatOption.FORCE_HEVC -> LinkCodec.HEVC
                    PreferenceConfiguration.FormatOption.FORCE_H264 -> LinkCodec.H264
                    else -> LinkCodec.AUTO
                }
            }
            val format = linkFormat(codec, prefs.width, prefs.height, Math.round(prefs.fps), prefs.enableHdr, prefs.pyroWaveChroma444) ?: return null
            val tested = pcUuid?.let { linkTests.get(it, currentTransport(game)) }
            if (codec != LinkCodec.PYROWAVE && tested == null) return null
            return linkGuidance(format, PyroWaveHostInfo.NONE, tested, if (codec == LinkCodec.PYROWAVE) upscaler.linkMonitor?.hint() else null)
        }

        // A TV offers neither the upscaler nor frame generation (SettingsCapabilities hides them in Settings as well)
        override val upscalerAvailable get() = !com.limelight.shell.ui.isTvDevice(game) && com.limelight.binding.video.DelosOutput.isSupported(game)
        override val upscalerRequested get() = upscaler.isUpscalingRequested
        override val upscalerStatus get() = upscaler.upscalingStatus
        override val supersamplingMode get() = upscaler.isSupersamplingMode
        override val supersamplingPossible get() = upscaler.canSupersample()
        override val supersamplingLevel get() = upscaler.supersamplingLevel
        override val upscalerMode get() = prefs.upscalerMode.index()
        override val upscalerSharpness get() = prefs.upscalerSharpness
        // Every change applies live and is kept as this game's own value (MenuAutoSave, MenuSaveRule)
        override fun setUpscalingEnabled(on: Boolean) { upscaler.setUpscalingEnabled(on); upscalerChanged() }
        override fun setUpscalingMode(mode: Int) { upscaler.setUpscalingMode(mode); upscalerChanged() }
        override fun setUpscalingSharpness(percent: Int) { upscaler.setUpscalingSharpness(percent); upscalerChanged() }
        override fun setSupersamplingLevel(level: Int) { upscaler.setSupersamplingLevel(level); upscalerChanged() }
        override val pearlNet get() = prefs.pearlNet.index()
        override fun setPearlNet(net: Int) { upscaler.setPearlNet(com.limelight.preferences.PearlNet.fromIndex(net)); upscalerChanged() }
        private fun upscalerChanged() = this@StreamMenu.menuSettingChanged(MenuSavedSetting.UPSCALER)

        // Frame generation: live, and kept like the upscaler (in the PlayStation settings on a console)
        override val frameGenAvailable get() = !com.limelight.shell.ui.isTvDevice(game) && upscaler.isFrameGenAvailable
        override val frameGenMultiplier get() = upscaler.frameGenMultiplier
        private var frameGenLastChoice = if (prefs.frameGenMultiplier > 1) prefs.frameGenMultiplier else 2
        override val frameGenChoice get() = frameGenLastChoice
        override fun setFrameGenMultiplier(multiplier: Int) {
            if (multiplier > 1) frameGenLastChoice = multiplier
            upscaler.setFrameGenMultiplier(multiplier)
            this@StreamMenu.menuSettingChanged(MenuSavedSetting.FRAME_GEN)
        }
        override fun setFrameGenChoice(multiplier: Int) { frameGenLastChoice = multiplier.coerceIn(2, 4) }
        private val gpuFit by lazy { com.limelight.shell.settings.GpuFitStore(game) }
        // The stream as the menu would run it now: its size and rate, the upscaler's live state and Tide's live or next multiplier
        override val gpuVerdict get() = gpuFit.verdict(com.limelight.shell.settings.GpuStream.of(prefs).copy(
            pearl = upscaler.isUpscalingRequested && prefs.upscalerMode == com.limelight.preferences.UpscalerMode.PEARL,
            supersamplingLevel = upscaler.supersamplingLevel,
            frameGenMultiplier = if (upscaler.frameGenMultiplier > 1) upscaler.frameGenMultiplier else frameGenLastChoice))

        override fun sendClipboard() { game.sendClipboard(true) }
        override fun getClipboard() { game.getClipboard(0) }
        override fun sendTaskManager() { game.keyHandler.sendKeys(shortArrayOf(KeyboardTranslator.VK_LCONTROL.toShort(), KeyboardTranslator.VK_LSHIFT.toShort(), KeyboardTranslator.VK_ESCAPE.toShort())) }
        override val zoomOn get() = game.pointerHandler.isZoomModeEnabled
        override fun toggleZoom() { game.pointerHandler.toggleZoomMode() }
        override val touchControlsAvailable get() = touchscreen
        override val touchControlValues: Map<String, Any> get() =
            // Reading the count follows the controls while the menu is open
            prefs.geranosValues + mapOf(GeranosPrefs.ENABLED to (touchControlsMoves >= 0 && game.areTouchControlsShown()),
                GeranosPrefs.FEEL to RumblePreferences.feelValue(rumbleSettings), GeranosPrefs.STRENGTH to prefs.vibrateFallbackToDeviceStrength)
        override val touchControlRows: List<String> get() = GeranosPrefs.rows(touchControlValues + (GeranosPrefs.ENABLED to prefs.geranos), hiddenTouchControls)
        // As Settings hides them (SettingsCapabilities)
        private val hiddenTouchControls: Set<String> by lazy {
            val motor = game.getSystemService(android.os.Vibrator::class.java)
            val vibration = when {
                motor?.hasVibrator() != true -> setOf(GeranosPrefs.RUMBLE, GeranosPrefs.FEEL, GeranosPrefs.STRENGTH)
                !motor.hasAmplitudeControl() -> setOf(GeranosPrefs.STRENGTH)
                else -> emptySet()
            }
            // A console takes no mouse for the camera (SettingScopes)
            if (console) vibration + GeranosPrefs.CAMERA else vibration
        }
        override val gameRumbleOn get() = prefs.enableRumble
        override fun setTouchControl(key: String, value: Any) {
            // The switch may show the controls beside a controller for now, which is no setting
            if (!game.setTouchControl(key, value)) return
            if (console) saveConsole(mapOf(key to value)) else keepSetting(mapOf(key to value))
        }
        override val fullKeyboardOn get() = game.isFullKeyboardShown
        override fun toggleFullKeyboard() { game.toggleFullKeyboard() }
        override val touchSensitivityOn get() = prefs.enableTouchSensitivity
        override fun toggleTouchSensitivity() {
            game.pointerHandler.switchTouchSensitivity()
            keepPcSetting("checkbox_enable_touch_sensitivity", prefs.enableTouchSensitivity)
        }

        /** The preferences a change of [key] is kept in (MenuSaveRule): this game's store, else the profile. */
        private fun savedIn(key: String) = MenuSaveRule.target(ProfileStore.currentSettings(game), gameStore, key)

        // The laboratory's preset logic, live. RumblePreferences saves the whole preset in one edit; the
        // stream's ControllerHandler reads prefConfig at every rumble event, so the next event uses the new preset.
        // A console keeps it in the PlayStation settings; a PC as this game's own value (the profile without a game)
        private val rumbleSettings get() =
            if (console) (game.conn as ConsoleConnection).settings else gameStore?.preferences ?: ProfileStore.currentSettings(game)
        override val rumblePreset get() = RumblePreferences.activePreset(rumbleSettings)
        override fun rumbleUnavailable(preset: RumblePresets) =
            RumbleCapabilities.get(game).unavailableReason(preset.profile.technique)
        override val rumbleRuntimeProblem get() = game.rumbleProblem
        override fun selectRumblePreset(preset: RumblePresets) {
            if (rumbleUnavailable(preset) != null) return
            RumblePreferences.applyPreset(if (console) rumbleSettings else savedIn(RumblePreferences.FEEL), preset)
            prefs.rumbleProfile = preset.profile
            prefs.rumblePreset = preset
            prefs.rumbleTranslatorEnabled = preset.enabled
        }
        override val controllerRumbleIntensity get() = prefs.controllerRumbleIntensity
        override fun setControllerRumbleIntensity(percent: Int) {
            game.setControllerRumbleIntensity(RumblePreferences.saveIntensity(if (console) rumbleSettings else savedIn(RumblePreferences.INTENSITY), percent))
        }
        override val videoScaleMode get() = prefs.videoScaleMode
        override fun setVideoScaleMode(mode: com.limelight.preferences.PreferenceConfiguration.ScaleMode) {
            if (console) game.setConsoleVideoScaleMode(mode)
        }

        // Gyro smoothing: the sensor threads read the volatile prefs.gyroSmoothing at every sample, so the new strength
        // is used by the next one, including by listeners that already run and by controllers that connect later.
        override val gyroSmoothingAvailable get() = gyroSmoothingShown(android.os.Build.VERSION.SDK_INT, game.packageManager.let {
            it.hasSystemFeature(android.content.pm.PackageManager.FEATURE_SENSOR_ACCELEROMETER) ||
                it.hasSystemFeature(android.content.pm.PackageManager.FEATURE_SENSOR_GYROSCOPE)
        })
        override val gyroSmoothingEnabled get() = com.limelight.shell.settings.gyroSourceEnabled(android.os.Build.VERSION.SDK_INT,
            mapOf("checkbox_gamepad_motion_sensors" to prefs.gamepadMotionSensors,
                PreferenceConfiguration.DEVICE_MOTION_PREF_STRING to if (prefs.gamepadMotionSensorsFallbackToDevice) PreferenceConfiguration.DEVICE_FALLBACK else PreferenceConfiguration.DEVICE_OFF))
        override val gyroSmoothing get() = prefs.gyroSmoothing
        // Applies live and is kept like the upscaler (MenuAutoSave), as this game's own value
        override fun setGyroSmoothing(percent: Int) {
            prefs.gyroSmoothing = percent.coerceIn(0, 100)
            this@StreamMenu.menuSettingChanged(MenuSavedSetting.GYRO_SMOOTHING)
        }

        // Ambient mode: the stream's fill follows at once; kept like the upscaler (MenuAutoSave), so a slider drag writes once
        override val ambientAvailable get() = !inputOnly
        override val ambient: com.limelight.binding.video.AmbientSettings get() = game.ambient
        override fun setAmbient(settings: com.limelight.binding.video.AmbientSettings) {
            if (settings == game.ambient) return
            game.ambient = settings
            this@StreamMenu.menuSettingChanged(MenuSavedSetting.AMBIENT)
        }

        override val allowChangeMouseMode get() = game.mouseModeController.isChangeAllowed
        override val mouseMode get() = game.mouseModeController.activeMouseMode
        override fun mouseModes() = com.limelight.shell.settings.SettingsCatalog(game).all.first { it.key == "mouse_mode_list" }.choices
            .filter { !game.isOnExternalDisplay || it.value in setOf("2", "3", "4") }
        override fun setMouseMode(mode: Int) { game.mouseModeController.setStreamMouseMode(mode) }
        override val localMouseCursorVisible get() = game.isLocalMouseCursorVisible
        override fun toggleLocalMouseCursor() {
            game.toggleMouseLocalCursor()
            keepPcSetting("checkbox_mouse_local_cursor", game.isLocalMouseCursorVisible)
        }

        override val specialKeys get() = classic?.specialKeyOptions().orEmpty().map { it.label }
        override fun sendSpecialKey(index: Int) {
            val option = classic?.specialKeyOptions()?.getOrNull(index) ?: return
            classic?.run(option)
        }
        override val serverCommands get() = game.serverCmds.orEmpty()
        override fun runServerCommand(index: Int) { game.sendExecServerCmd(index) }

        // Quit on a console: rest mode as the session ends (no game is quit; the console sleeps)
        override fun leave(quit: Boolean) {
            val console = game.conn as? ConsoleConnection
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
    }
}
