package com.limelight.shell

import com.limelight.shell.platform.ShellText
import com.limelight.binding.video.UpscalerStatus
import com.limelight.shell.link.LinkGuidance
import com.limelight.shell.settings.SettingChoice
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.text
import com.limelight.utils.RumbleCapabilities
import com.limelight.utils.RumblePresets
import com.limelight.utils.RumbleProblem

/** What the host answered to the last Apply on the Bitrate page. */
internal sealed interface BitrateResult {
    data class Accepted(val kbps: Int) : BitrateResult
    data class Limited(val kbps: Int) : BitrateResult
    data class Failed(val reason: BitrateFailure) : BitrateResult
}

/**
 * Everything the stream menu's composables read from and do to the running stream. [StreamMenu] implements it
 * with the live [com.limelight.DelosStreamActivity]; the debug build's preview (docs/GUI.md, "Stream menu preview") implements
 * it with fake state, so the real menu can be drawn without a stream. The getters are read while composing and
 * again after every change the menu makes, so they may simply return the current value.
 */
internal interface StreamMenuHost {
    /** The name of the game, shown above the tiles. */
    val gameName: String

    /** Closes the menu's window at once (the menu has played its exit before). */
    fun dismiss()

    /**
     * How much the stream behind the menu is blurred, 0 to 1: it follows the soft gradient behind the tiles (in with the
     * entrance, out with the exit). A host without a window of its own to blur (the debug preview) ignores it.
     */
    fun setBackdrop(amount: Float) = Unit

    /** The live stream for glass drawn over it (the hint's); null where the host has no picture to copy (the debug preview). */
    val liveBackdrop: LiveBackdrop? get() = null

    /** Whether [setBackdrop] really blurs the stream (window blur on); the capture effect then blurs its copy the same way. */
    val backdropBlurs: Boolean get() = false

    /**
     * Where the statistics overlay that stays over the menu lies, stage pixels on the whole stage; null while none does. The
     * Screenshot button keeps clear of it ([screenshotButtonShows]). Read while composing: it follows the overlay's setting.
     */
    val statsInMenu: StageBox? get() = null

    /** Runs [action] once the stream has the focus again (after the menu closed). */
    fun runWhenStreamFocused(action: () -> Unit)

    /** Whether the host takes keyboard, mouse, text and commands: a PlayStation does not, so their rows are not offered. */
    val keyboardAndMouse: Boolean get() = true

    /** Whether the device has a touchscreen: the touch controls, touch sensitivity and zoom rows need one. */
    val touchscreen: Boolean get() = true

    /** Whether the picture can be zoomed and panned by touch (a touchscreen's, unless the platform's presenter cannot). */
    val zoomAvailable: Boolean get() = touchscreen

    /** Whether the stream window can set the screen's brightness: a TV's panel ignores a window's brightness. */
    val screenBrightnessAvailable: Boolean get() = true

    /** The side the stream belongs to. */
    val side: PlatformSide get() = PlatformSide.PC

    /**
     * A console's stream: the dock has no Keyboard tile and Brightness in the Bitrate's place, and the More page presses the button a handheld
     * may not have ([pressCreateButton], [pressXboxButton]).
     */
    val console: Boolean get() = side != PlatformSide.PC

    /** A game of XBOX's cloud: the hours the plan has left, over the game's name; null everywhere else. */
    val cloudHours: com.limelight.xbox.XboxHours? get() = null

    /** Whether leaving quits the game, as in XBOX's cloud: the one tile that leaves says so, and there is no Disconnect. */
    val leavingQuits: Boolean get() = false

    /** A PlayStation stream. */
    val playStation: Boolean get() = side == PlatformSide.PLAYSTATION

    /**
     * An input-only stream ([com.limelight.nvstream.http.NvApp.isInputOnly]): nothing about a picture is offered, and no Quit, which would
     * end the app it only joined on the PC.
     */
    val inputOnly: Boolean get() = false

    /**
     * A Kishi V3 Pro XL is connected: on a console stream it plays the DualSense haptics as Sensa HD frames, which the rumble
     * feel presets do not shape, so the Rumble feel row is left out (the strength stays).
     */
    val sensaPad: Boolean get() = false

    /** Presses and releases the Create button on the console. */
    fun pressCreateButton() {}

    /** Presses and releases the XBOX button on the console. */
    fun pressXboxButton() {}

    /** A console stream with the microphone on (PsPrefs.MICROPHONE): whether it is sending, and muting it live. */
    val microphoneAvailable: Boolean get() = false
    /** The console did not take it: the row says so for this stream. */
    val microphoneRefused: Boolean get() = false
    val microphoneMuted: Boolean get() = true
    fun setMicrophoneMuted(muted: Boolean) {}

    /**
     * A PlayStation stream with gyro aiming on (PsPrefs.GYRO_AIM): the sensitivity sideways ([horizontal]) and up and down, in
     * percent; a change applies at once and is stored (the same values as the PlayStation settings' rows).
     */
    val gyroAimAvailable: Boolean get() = false

    /** A PlayStation stream's gyro aiming ("off", "aim": while L2 is held, "always"), changed live and stored (PsPrefs.GYRO_AIM); null on a PC stream. */
    val gyroAimMode: String? get() = null
    fun setGyroAimMode(mode: String) {}
    fun gyroAimSensitivity(horizontal: Boolean): Int = 100
    fun setGyroAimSensitivity(horizontal: Boolean, percent: Int) {}

    // Overlay and keyboard
    val overlayOn: Boolean
    val overlayCompact: Boolean

    /** One press of the statistics' cycle, Full → Compact → Off → Full: the Overlay page's rows switch through it ([setOverlay]). */
    fun toggleOverlay()

    /** The statistics' size in percent ([StatsSize]); a change applies at once and is kept like the corner (this game's own value, on a console the PlayStation settings). */
    val overlaySize: Int
    fun setOverlaySize(percent: Int)

    /** Opens or closes the platform's own keyboard ([systemKeyboard]): Android's system keyboard. */
    fun toggleSystemKeyboard()

    /** Which keyboard [toggleSystemKeyboard] opens: it names the More row and its help. */
    val systemKeyboard: SystemKeyboard get() = SystemKeyboard.ANDROID
    /**
     * Saves the stream picture. [onPicture]: the copied picture and where the video sits in the window (pixels), for the capture
     * effect; [onSaved]: whether it was written. Both on the main thread.
     */
    fun takeScreenshot(onPicture: (com.limelight.shell.platform.StreamBitmap, com.limelight.shell.platform.StreamRect) -> Unit, onSaved: (Boolean) -> Unit)

    /** The same from outside the menu (the Companion Screen): with the menu closed the capture effect runs over the stream, and its sound plays. */
    fun takeScreenshotOutside(onSaved: (Boolean) -> Unit) = takeScreenshot({ _, _ -> }, onSaved)

    // Brightness
    val brightnessPercent: Int
    fun setBrightness(percent: Int)

    // Bitrate: the host's answer to [applyBitrate] arrives later, through [bitrateBusy] and [bitrateResult]
    val bitrateKbps: Int
    val bitrateBusy: Boolean
    val bitrateResult: BitrateResult?
    fun applyBitrate(requested: Int, accepted: (Int) -> Unit)

    /**
     * PyroWave only (null for other codecs): the recommended bitrate with its reason, from the last link test and the
     * running stream's own drop counters. Read while composing; the Bitrate page refreshes it every second.
     */
    val linkGuidance: LinkGuidance? get() = null

    // Upscaler and supersampling
    val upscalerAvailable: Boolean
    val upscalerRequested: Boolean
    val upscalerStatus: UpscalerStatus
    val supersamplingMode: Boolean

    /**
     * Whether DELOS Pearl would supersample this stream, whatever the mode is now: the Upscaler page's Pearl rows stay the same while the
     * mode switches (its Supersampling quality row is there exactly when this is).
     */
    val supersamplingPossible: Boolean get() = supersamplingMode
    val supersamplingLevel: Int

    /** The position in the Mode row ([com.limelight.preferences.UpscalerMode.index]): 0 = DELOS Pearl, 1 = Sharpen only. */
    val upscalerMode: Int
    val upscalerSharpness: Int
    fun setUpscalingEnabled(on: Boolean)
    fun setUpscalingMode(mode: Int)
    fun setUpscalingSharpness(percent: Int)
    fun setSupersamplingLevel(level: Int)

    /** The position in the Neural model row ([com.limelight.preferences.PearlNet.index]): the model DELOS Pearl runs. */
    val pearlNet: Int
    fun setPearlNet(net: Int)

    // Frame generation: frames shown per game frame (1 = off); [frameGenChoice] the multiplier the switch turns on (2 to 4)
    val frameGenAvailable: Boolean get() = false
    val frameGenMultiplier: Int get() = 1
    val frameGenChoice: Int get() = 2
    fun setFrameGenMultiplier(multiplier: Int) {}
    /** The multiplier the switch turns on next, without turning frame generation on. */
    fun setFrameGenChoice(multiplier: Int) {}
    /**
     * This device's GPU verdict for the stream as the menu would now run it ([com.limelight.shell.settings.GpuFitStore], the same one
     * Settings greys DELOS Pearl and DELOS Tide out by): the menu does not turn on what does not fit. Null: nothing measured.
     */
    val gpuVerdict: com.limelight.shell.settings.GpuVerdict? get() = null

    // More
    fun sendClipboard()
    fun getClipboard()
    fun sendTaskManager()
    val zoomOn: Boolean
    fun toggleZoom()
    /**
     * DELOS Geranos, the touch controls: its tile and page, on a touchscreen. [touchControlValues] are its rows as the stream has them now
     * (the switch on only while the controls are up), [touchControlRows] those it lists: all of them also while only a controller keeps the
     * controls away. [setTouchControl] applies one at once and keeps it. The rumble feel is [selectRumblePreset]'s.
     */
    val touchControlsAvailable: Boolean get() = false
    val touchControlValues: Map<String, Any> get() = com.limelight.binding.input.geranos.GeranosPrefs.DEFAULTS
    val touchControlRows: List<String> get() = com.limelight.binding.input.geranos.GeranosPrefs.rows(touchControlValues)

    /** Whether anything of a game vibrates (Gamepad rumble): off, the touch controls' rows for it rest. */
    val gameRumbleOn: Boolean get() = true
    val touchControlsOn: Boolean get() = touchControlValues[com.limelight.binding.input.geranos.GeranosPrefs.ENABLED] == true
    fun setTouchControl(key: String, value: Any) {}
    val fullKeyboardOn: Boolean
    fun toggleFullKeyboard()
    val touchSensitivityOn: Boolean
    fun toggleTouchSensitivity()

    // Live selection of the rumble presets (same as the Debug laboratory) in a running stream
    /** The active preset, or null for Custom (parameters edited in the laboratory). */
    val rumblePreset: RumblePresets?

    /** Why [preset] cannot run on this device (an experimental technique the hardware lacks), or null when it can. */
    fun rumbleUnavailable(preset: RumblePresets): RumbleCapabilities.Unavailable? = null

    /** Why the running stream could not use the technique of the active preset (plain amplitude is used instead), or null. */
    val rumbleRuntimeProblem: RumbleProblem? get() = null

    /** Why [preset] shows a problem: the device cannot run it, or it is active and its technique failed in the stream. */
    fun rumbleHasProblem(preset: RumblePresets): Boolean =
        rumbleUnavailable(preset) != null || (preset == rumblePreset && rumbleRuntimeProblem != null)

    /** The sentence for [rumbleHasProblem], in the language of [res]; null when there is none. */
    fun rumbleProblemText(res: ShellText, preset: RumblePresets): String? =
        rumbleUnavailable(preset)?.text(res) ?: if (preset == rumblePreset) rumbleRuntimeProblem?.text(res) else null

    /** Saves [preset] like the laboratory does and applies it to the running stream at once; no sample is played. */
    fun selectRumblePreset(preset: RumblePresets)
    val controllerRumbleIntensity: Int
    fun setControllerRumbleIntensity(percent: Int)

    /** The console picture's local scale mode, applied live and kept in the PlayStation settings. */
    val videoScaleMode: com.limelight.preferences.PreferenceConfiguration.ScaleMode
        get() = com.limelight.preferences.PreferenceConfiguration.ScaleMode.FIT
    fun setVideoScaleMode(mode: com.limelight.preferences.PreferenceConfiguration.ScaleMode) {}

    // Gyro smoothing (More page): applies at once and is kept automatically like the upscaler (MenuAutoSave): as this game's
    // own value, the profile only without a game (MenuSaveRule), the PlayStation settings on a console
    /** False where the Settings row is hidden too (no gyroscope source on this device). */
    val gyroSmoothingAvailable: Boolean get() = false

    /** False while neither the external nor the built-in gyroscope is on: the row shows but cannot be used. */
    val gyroSmoothingEnabled: Boolean get() = false
    val gyroSmoothing: Int get() = 0
    fun setGyroSmoothing(percent: Int) {}

    // Ambient mode (More → Visuals, #174): applies at once and is kept like the upscaler (MenuAutoSave): in the profile on a PC,
    // in the PlayStation settings on a console
    /** False where the stream cannot draw it (SettingsCapabilities hides the Settings rows there too: DeviceFacts.ambientFill). */
    val ambientAvailable: Boolean get() = false
    val ambient: com.limelight.binding.video.AmbientSettings get() = com.limelight.binding.video.AmbientSettings()
    fun setAmbient(settings: com.limelight.binding.video.AmbientSettings) {}

    // Mouse mode
    val allowChangeMouseMode: Boolean
    val mouseMode: Int
    fun mouseModes(): List<SettingChoice>
    fun setMouseMode(mode: Int)
    val localMouseCursorVisible: Boolean
    fun toggleLocalMouseCursor()

    // Key combinations and the PC's commands
    val specialKeys: List<String>
    fun sendSpecialKey(index: Int)
    val serverCommands: List<String>
    fun runServerCommand(index: Int)

    // Leaving the stream
    fun leave(quit: Boolean)
}

/** Switches the statistics to [on] and, while on, [compact], with the presses of the cycle that take them there ([overlayPresses]). */
internal fun StreamMenuHost.setOverlay(on: Boolean, compact: Boolean) {
    repeat(overlayPresses(overlayOn, overlayCompact, on, compact)) { toggleOverlay() }
}

/** Turns off a DELOS Pearl or DELOS Tide that runs but is too slow for the stream as it is now, by this [verdict]; true when it did. */
internal fun StreamMenuHost.turnOffWhatDoesNotFit(verdict: com.limelight.shell.settings.GpuVerdict?): Boolean {
    if (verdict == null) return false
    val pearl = verdict.measured && !verdict.pearlFits && upscalerRequested && upscalerMode == com.limelight.preferences.UpscalerMode.PEARL.index()
    val tide = frameGenMultiplier > 1 && !verdict.tideFits && (verdict.measured || !verdict.tideRoom)
    if (pearl) setUpscalingEnabled(false)
    if (tide) setFrameGenMultiplier(1)
    return pearl || tide
}
