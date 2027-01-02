package com.limelight.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.limelight.binding.video.AmbientSettings
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Intent
import com.limelight.shell.platform.StreamBitmap
import com.limelight.shell.platform.StreamRect
import com.limelight.shell.side.streamConsole
import java.awt.EventQueue

/**
 * A running stream as DELOS for Linux's host hands it to the shell's in-stream UI (the loader, the stream menu, the statistics, the
 * exit portal and the toasts): the desktop counterpart of Android's DelosStreamActivity, and the platform name StreamActivity on the
 * desktop. Its members carry DelosStreamActivity's names, so the shared files (StreamLoader) and the desktop twins of the Android
 * windows (StreamMenu, StreamExit.play, StreamStatsPanel, DelosToastOverlay, StreamOutcome) read it the way Android reads the activity.
 *
 * How a host uses it:
 * - [Context.startActivity] of an Intent whose className is com.limelight.DelosStreamActivity starts a stream, with the same extras as
 *   Android ([intent]). The host makes one StreamSession for it (it is a [Context], the app's files and texts), sets [instance] while it
 *   runs and clears it when it ends.
 * - It draws the video and, above it in the same Box, [Overlays]; it applies [videoScale] and [videoBlur] to the video layer only (the
 *   exit zooms into the stream, the menu and the exit blur it behind them; the overlays stay sharp).
 * - It shows the loader ([StreamLoader.show]), the statistics ([StreamStatsPanel.attach]) and the volume dial ([VolumeHud.attach]),
 *   gives every key to the dial first ([VolumeHud.dispatch]), makes a [StreamMenu] and gives it every other key
 *   ([StreamMenu.onExternalKey]) and pad motion before the stream sees them, and ends the stream with [StreamOutcome].
 * Everything a stream does on its own (connecting, decoding, input) stays in the host; this class is only what the UI needs of it.
 */
abstract class StreamSession(app: Context, val intent: Intent) : Context(app.dataDir, app.cacheDir, app.resources, app.packageName) {
    init {
        // The shell is the app's other half: a request from the stream (back to the shell) goes where the app's requests go
        activityStarter = { app.startActivity(it) }
    }

    /** The PC's Remote Input: this stream takes input only and never has a picture (DelosStreamActivity.isInputOnly). */
    val isInputOnly: Boolean = intent.streamConsole() == null &&
        com.limelight.nvstream.http.NvApp.isInputOnly(intent.getStringExtra(com.limelight.DelosStreamActivity.EXTRA_APP_UUID))

    /** The stream is ending (the host stops it): the overlays stop waiting for it. */
    abstract val isFinishing: Boolean

    /** Ends the stream's part of the window: the host stops the stream and shows the shell again. */
    abstract fun finish()

    /** Runs [action] on the UI thread (AWT's event thread, where Compose for Desktop runs): now when already there. */
    fun runOnUiThread(action: Runnable) {
        if (EventQueue.isDispatchThread()) action.run() else EventQueue.invokeLater(action)
    }

    /** The stream's settings as it started with them (the profile with this game's own values). */
    abstract val prefConfig: PreferenceConfiguration

    /** The connection is established (the host's flag of the same name on Android). */
    abstract val connected: Boolean

    /** Asks the PC for [kbps] during the stream and returns the bitrate it accepted. Blocking; throws when the PC refuses or fails. */
    abstract fun setRuntimeBitrate(kbps: Int): Int

    /** Leaves the stream with the game running on the PC; [quitWithoutAsking] quits the game too. Both end the session. */
    abstract fun disconnect()
    abstract fun quitWithoutAsking()

    /** Stops sending input to the PC: the stream is being left. */
    abstract fun blockInput()

    /**
     * The player chose to leave; the portal plays before the stream is stopped (DelosStreamActivity.playerLeaves). [quit]: the game is quit on
     * the PC too, which counts from now on: a stream that ends before the portal has played quits it as well.
     */
    open fun playerLeaves(quit: Boolean) = blockInput()

    /** Presses and releases Guide on the host (the stream menu's XBOX button; DelosStreamActivity.tapGuide). */
    open fun tapGuide() {}

    // The loader

    /** The decoder side of the launch arrival (the opening of the tunnel into the first picture). */
    abstract val surfaceController: StreamSurface

    /** The stream's real parameters once it runs ("2560 × 1440 · HEVC · 120 FPS"), shown as the loader opens. */
    abstract val launchStreamParameters: String

    /** Whether the loader can still be cancelled, and cancelling it (the loader's Cancel, B, Escape). */
    abstract val isLoaderCancellable: Boolean
    abstract fun cancelLoader()

    /** The loader is gone (the stream shows). */
    abstract fun onStreamLoaderGone()

    // The stream menu

    /** Shows or hides the statistics (the menu's Overlay tile; the panel follows [PreferenceConfiguration.enablePerfOverlay]). */
    abstract fun toggleHUD()

    /** The statistics panel, which stays in front of the menu's blur while the menu is open; null without one (DelosStreamActivity.getStatsPanel). */
    open val statsPanel: StreamStatsPanel? get() = null

    /** Opens or closes the platform's own keyboard (the menu's More row, [systemKeyboard]; Android's toggleKeyboard opens its system one). */
    abstract fun toggleKeyboard()

    /** Which keyboard [toggleKeyboard] opens: Steam's when Steam started DELOS, else the Delos keyboard ([SystemKeyboard]). */
    abstract val systemKeyboard: SystemKeyboard

    /** The Delos keyboard over the stream is up (the menu's Keyboard tile, DelosStreamActivity.isFullKeyboardShown). */
    abstract val isFullKeyboardShown: Boolean

    /** Shows or hides the Delos keyboard over the stream (the menu's Keyboard tile, DelosStreamActivity.toggleFullKeyboard). */
    abstract fun toggleFullKeyboard()

    /** Saves the stream picture: [onPicture] with the copied frame and where the video sits in the window, then [onResult]. */
    abstract fun captureScreenshot(onPicture: (StreamBitmap, StreamRect) -> Unit, onResult: (Boolean) -> Unit)

    /** Sends this device's clipboard to the PC ([force]: even when it did not change) and takes the PC's ([delay] in ms). */
    abstract fun sendClipboard(force: Boolean): Boolean
    abstract fun getClipboard(delay: Int): Boolean

    /** Presses and releases the keys [keys] (Windows virtual-key codes) on the PC together. */
    abstract fun sendKeys(keys: ShortArray)

    /** The key combinations the menu offers (their names) and sending one. */
    abstract val specialKeys: List<String>
    abstract fun sendSpecialKey(index: Int)

    /** The PC's commands (Apollo's server commands) and running one. */
    abstract val serverCmds: List<String>?
    abstract fun sendExecServerCmd(cmdId: Int)

    /** Whether the device draws its own mouse cursor over the stream, and switching it. */
    abstract val isLocalMouseCursorVisible: Boolean
    abstract fun toggleMouseLocalCursor()

    /**
     * The touchscreen's mode (Android: MouseModeController): whether the menu offers it (the device has a touch screen), the
     * active mode (mouse_mode_list: 0 multi-touch, 1 mouse, 2 trackpad natural, 3 trackpad gaming, 4 touch disabled, 5 mouse with
     * swapped buttons) and switching it, which applies at once and is kept as the touchscreen mode for later streams.
     */
    abstract val mouseModeAvailable: Boolean
    abstract val activeMouseMode: Int
    abstract fun setStreamMouseMode(mode: Int)

    /** Applies a controller rumble strength in percent to the running stream. */
    abstract fun setControllerRumbleIntensity(percent: Int)

    // A console's stream

    /** The console stream behind this session (DelosStreamActivity's conn as a ConsoleConnection); null for a PC stream. */
    open val console: com.limelight.console.ConsoleConnection? get() = null

    /** The plan's hours while a game of XBOX's cloud is played (DelosStreamActivity.cloudHours); null for everything else. */
    internal open val cloudHours: com.limelight.xbox.XboxHours? get() = null

    /** The same as a PlayStation stream; null for every other. */
    val playStation: com.limelight.ps.PsConnection? get() = console as? com.limelight.ps.PsConnection

    /** Changes only the console picture's local geometry and keeps it in the console's settings (setConsoleVideoScaleMode). */
    open fun setConsoleVideoScaleMode(mode: PreferenceConfiguration.ScaleMode) {}

    // The stream menu's display and touch rows

    /** The screen's brightness while the stream runs (the stream menu's slider); null where the platform cannot set it. */
    open val screenBrightness: StreamBrightness? get() = null

    /**
     * The touch controls (DELOS Geranos) where the host lays them over the stream; off by default, so a host without them offers no tile
     * (DelosStreamActivity.areTouchControlsShown, setTouchControl).
     */
    open val touchControlsSupported: Boolean get() = false
    open fun areTouchControlsShown(): Boolean = false
    /** False where the settings stay as they were: the switch may show the controls beside a controller for now. */
    open fun setTouchControl(key: String, value: Any): Boolean = false

    /** Whether a swipe up opens the stream menu, for the hints that name it. */
    open val menuSwipeOn: Boolean get() = true

    /** Whether the picture can be zoomed and panned by touch now (StreamPointerHandler's pan and zoom mode). */
    open val zoomAvailable: Boolean get() = false
    open val zoomOn: Boolean get() = false
    open fun toggleZoom() {}

    // What the host draws

    private class Overlay(val z: Int, val content: @Composable () -> Unit)

    private val overlays = mutableStateListOf<Overlay>()

    /**
     * Puts [content] over the video, in front of every overlay of a lower [z] (the order of Android's windows: the Delos keyboard
     * [Z_KEYBOARD] in the stream's own window, [Z_MENU] under [Z_STATS], which moves into the menu's window, then [Z_LOADER], [Z_EXIT],
     * [Z_TOAST] and the volume dial's window, [Z_VOLUME]). Returns what takes it off again.
     */
    fun addOverlay(z: Int, content: @Composable () -> Unit): () -> Unit {
        val overlay = Overlay(z, content)
        runOnUiThread { overlays.add(overlays.indexOfFirst { it.z > z }.takeIf { it >= 0 } ?: overlays.size, overlay) }
        return { runOnUiThread { overlays.remove(overlay) } }
    }

    /**
     * The stream's first picture is on the screen and the loader gone (Android `DelosStreamActivity.firstPictureShown`): the stream's
     * first-use hints wait for it ([StreamHints]). The loader is the overlay at [Z_LOADER] (`addStreamOverlay`).
     */
    fun firstPictureShown(): Boolean = connected && surfaceController.isLaunchFrameReady && overlays.none { it.z == Z_LOADER }

    /** The overlays, each over the whole stream; the host draws them above its video. */
    @Composable
    fun Overlays() {
        for (overlay in overlays) key(overlay) { Box(Modifier.fillMaxSize()) { overlay.content() } }
    }

    /** The video's zoom (1 = none) and the blur over it in window pixels (0 = none); the host applies both to its video layer. */
    val videoScale = Animatable(1f)
    var videoBlur by mutableFloatStateOf(0f)

    /**
     * Ambient mode as the stream draws it (Android: DelosStreamActivity.getAmbient / setAmbient): Settings → Appearance's
     * ([PreferenceConfiguration.ambient]) until More → Visuals changes it. The host fills the bars of a fitted picture with it; a
     * change redraws the video's layer, so a still picture shows it too.
     */
    var ambient: AmbientSettings
        get() = ambientChange ?: prefConfig.ambient
        set(value) {
            prefConfig.ambient = value
            ambientChange = value
        }
    private var ambientChange by mutableStateOf<AmbientSettings?>(null)

    companion object {
        const val Z_KEYBOARD = -1
        const val Z_MENU = 0
        const val Z_STATS = 1
        const val Z_LOADER = 2
        const val Z_EXIT = 3
        const val Z_TOAST = 4
        const val Z_VOLUME = 5

        /**
         * The running stream, null when none runs (Android: DelosStreamActivity.instance). The GPU benchmark waits while one runs
         * ([com.limelight.shell.settings.GpuBenchmarkGate]).
         */
        @Volatile
        @JvmStatic
        var instance: StreamSession? = null
            set(value) {
                field = value
                com.limelight.shell.settings.GpuBenchmarkGate.stream(value != null)
            }
    }
}

/** The decoder side of the launch arrival and the live upscaler, as Android's StreamSurfaceController offers them to the loader and the menu. */
interface StreamSurface {
    /** A first decoded frame has been presented. */
    val isLaunchFrameReady: Boolean

    /** What the loader waits for before it opens (LaunchFlow). A presenter that only knows its first frame keeps the default. */
    val launchVideo: com.limelight.binding.video.LaunchVideo get() = com.limelight.binding.video.LaunchVideo(isLaunchFrameReady)

    /** The arrival effect is prepared, and done; [launchArrivalError] says why it cannot run (then the loader opens without it). */
    val isLaunchArrivalReady: Boolean
    val isLaunchArrivalComplete: Boolean
    val launchArrivalError: String?

    /** How far the arrival is, 0 to 1 (-1: none). */
    fun setLaunchArrivalProgress(progress: Float)
    fun reportLaunchArrivalError(error: String)

    /**
     * The stream menu's upscaler (DELOS Pearl, Sharpen only) and supersampling, live (Android: StreamSurfaceController and
     * MediaCodecDecoderRenderer's controls of the same names). A presenter without the DELOS output keeps the defaults: none.
     */
    val isUpscalerAvailable: Boolean get() = false
    val isUpscalingRequested: Boolean get() = false
    val upscalingStatus: com.limelight.binding.video.UpscalerStatus get() = com.limelight.binding.video.UpscalerStatus.UNAVAILABLE
    val isSupersamplingMode: Boolean get() = false
    val supersamplingLevel: Int get() = 1
    fun setUpscalingEnabled(enabled: Boolean) {}
    /** [mode]: the position in [com.limelight.preferences.UpscalerMode] (0 DELOS Pearl, 1 Sharpen only). */
    fun setUpscalingMode(mode: Int) {}
    fun setUpscalingSharpness(percent: Int) {}
    fun setSupersamplingLevel(level: Int) {}
    /** [net]: the position in [com.limelight.preferences.PearlNet], live; the presenter keeps it in the stream's prefConfig.pearlNet. */
    fun setPearlNet(net: Int) {}

    /** DELOS Tide, live: frames shown per game frame (1 = off, 2 to 4). A presenter without it keeps the defaults: none. */
    val isFrameGenAvailable: Boolean get() = false
    val frameGenMultiplier: Int get() = 1
    fun setFrameGenMultiplier(multiplier: Int) {}
}
