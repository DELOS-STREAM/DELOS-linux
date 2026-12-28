package com.limelight.shell.companion

import com.limelight.binding.video.AmbientSettings
import com.limelight.binding.video.UpscalerStatus
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.MenuKey
import com.limelight.shell.MoreRow
import com.limelight.shell.StreamMenuHost
import com.limelight.shell.gpuFitNote
import com.limelight.shell.gyroSmoothingHelpKey
import com.limelight.shell.moreMenuSections
import com.limelight.shell.platform.ShellText
import com.limelight.shell.settings.StreamMenuHelp
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.text
import com.limelight.utils.RumblePresets
import com.limelight.R

/*
 * The Controls page of the companion without its drawing: which tiles and which functions of the stream menu a stream offers, the pages and where
 * Back leads, and one immutable reading of the menu ([ControlsState]). Tested in CompanionControlsTest.
 */

/** A tile of the Controls page, in its order. */
internal enum class ControlTile {
    OVERLAY, BITRATE, UPSCALER, FRAME_GEN, BRIGHTNESS, SCREENSHOT, MORE, CREATE, XBOX_BUTTON, DISCONNECT, QUIT;

    companion object {
        /**
         * The tiles of a stream: a console keeps its bitrate for the session and has the button a handheld may not have; what the stream cannot do is left out.
         * An [inputOnly] stream has no picture tiles and no Quit ([StreamMenuHost.inputOnly]), one with [leavingQuits] no Disconnect.
         */
        fun of(side: PlatformSide, upscaler: Boolean = true, frameGen: Boolean = true, brightness: Boolean = true, inputOnly: Boolean = false, leavingQuits: Boolean = false): List<ControlTile> = entries.filter {
            if (inputOnly && it in PICTURE_AND_QUIT) false else when (it) {
                BITRATE -> side == PlatformSide.PC
                CREATE -> side == PlatformSide.PLAYSTATION
                XBOX_BUTTON -> side == PlatformSide.XBOX
                DISCONNECT -> !leavingQuits
                UPSCALER -> upscaler
                FRAME_GEN -> frameGen
                BRIGHTNESS -> brightness
                else -> true
            }
        }

        private val PICTURE_AND_QUIT = setOf(OVERLAY, BITRATE, UPSCALER, FRAME_GEN, SCREENSHOT, QUIT)

        /** How many tiles each row of [count] has, [columns] at most: the rows share them, so the tiles fill the panel and a left out one leaves no hole. */
        fun rows(count: Int, columns: Int = 3): List<Int> {
            if (count <= 0) return emptyList()
            val rows = (count + columns - 1) / columns
            return List(rows) { count / rows + if (it < count % rows) 1 else 0 }
        }
    }
}

/** A page that opens from a tile, from More or from another page ([parent]; null: the tiles). A debug preview opens one by its name. */
internal enum class ControlSheet {
    OVERLAY, BITRATE, UPSCALER, FRAME_GEN, BRIGHTNESS, MORE, KEYS, COMMANDS, MOUSE, MAIN_TOUCH, ONSCREEN, TOUCH_CONTROLS, PICTURE_FIT, RUMBLE, GYRO_AIM, GYRO_SMOOTHING, AMBIENT;

    val parent: ControlSheet?
        get() = when (this) {
            OVERLAY, BITRATE, UPSCALER, FRAME_GEN, BRIGHTNESS, MORE -> null
            MAIN_TOUCH -> MOUSE
            else -> MORE
        }

    companion object {
        fun named(name: String?): ControlSheet? = entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
    }
}

/** An item of the More page, in its order; [sheet]: the page it opens, null when it acts or switches at once. */
internal enum class MoreItem(val label: Int, val icon: String, val sheet: ControlSheet? = null) {
    KEYS(R.string.stream_menu_row_send_keys, Symbols.KEYBOARD_COMMAND_KEY, ControlSheet.KEYS),
    COMMANDS(R.string.stream_menu_row_commands, Symbols.TERMINAL, ControlSheet.COMMANDS),
    TASK_MANAGER(R.string.stream_menu_row_task_manager, Symbols.TASK_MANAGER),
    SEND_CLIPBOARD(R.string.stream_menu_row_send_clipboard, Symbols.SEND),
    GET_CLIPBOARD(R.string.stream_menu_row_get_clipboard, Symbols.RECEIVE),
    MOUSE(R.string.companion_controls_mouse, Symbols.MOUSE, ControlSheet.MOUSE),

    /** The label is the host's ([StreamMenuHost.systemKeyboard]): Android's keyboard, or a desktop's. */
    SYSTEM_KEYBOARD(R.string.stream_menu_row_android_keyboard, Symbols.ANDROID_KEYBOARD),
    PICTURE_FIT(R.string.title_video_scale_mode, Symbols.SCALE_MODE, ControlSheet.PICTURE_FIT),
    ZOOM(R.string.stream_menu_row_zoom, Symbols.ZOOM_IN),
    TOUCH_SENSITIVITY(R.string.stream_menu_row_touch_sensitivity, Symbols.TOUCH_SENSITIVITY),
    ONSCREEN(R.string.stream_menu_row_onscreen_controls, Symbols.JOYSTICK, ControlSheet.ONSCREEN),
    TOUCH_CONTROLS(R.string.subtitle_geranos, Symbols.DELOS_GERANOS, ControlSheet.TOUCH_CONTROLS),
    MICROPHONE(R.string.stream_menu_row_microphone, Symbols.MICROPHONE),
    RUMBLE(R.string.companion_controls_rumble, Symbols.VIBRATION, ControlSheet.RUMBLE),
    GYRO_AIM(R.string.ps_settings_gyro_aim_title, Symbols.GYRO_AIM, ControlSheet.GYRO_AIM),
    GYRO_SMOOTHING(R.string.stream_menu_row_gyro_smoothing, Symbols.SMOOTHING, ControlSheet.GYRO_SMOOTHING),
    AMBIENT(R.string.title_ambient_mode, Symbols.SCREEN_SHARE, ControlSheet.AMBIENT);

    companion object {
        /** Where a row of the stream menu's More lives here; null for a row that is a tile of the Controls page itself ([tileOf]). */
        fun of(row: String): MoreItem? = when (row) {
            MoreRow.KEYS -> KEYS
            MoreRow.COMMANDS -> COMMANDS
            MenuKey.TASK_MANAGER -> TASK_MANAGER
            MenuKey.SEND_CLIPBOARD -> SEND_CLIPBOARD
            MenuKey.GET_CLIPBOARD -> GET_CLIPBOARD
            MoreRow.MOUSE -> MOUSE
            MoreRow.ANDROID_KEYBOARD -> SYSTEM_KEYBOARD
            MoreRow.VIDEO_SCALE_MODE -> PICTURE_FIT
            MenuKey.ZOOM -> ZOOM
            MenuKey.TOUCH_SENSITIVITY -> TOUCH_SENSITIVITY
            MenuKey.ONSCREEN_CONTROLS, MoreRow.OSC_OPACITY -> ONSCREEN
            MoreRow.MICROPHONE -> MICROPHONE
            MoreRow.RUMBLE, MoreRow.RUMBLE_INTENSITY -> RUMBLE
            MoreRow.GYRO_AIM, MoreRow.GYRO_AIM_H, MoreRow.GYRO_AIM_V -> GYRO_AIM
            MoreRow.GYRO -> GYRO_SMOOTHING
            in MoreRow.AMBIENT_ROWS -> AMBIENT
            else -> null
        }

        /** The tile a row of the stream menu's More is here. */
        fun tileOf(row: String): ControlTile? = when (row) {
            MenuKey.SCREEN_BRIGHTNESS -> ControlTile.BRIGHTNESS
            MoreRow.CREATE -> ControlTile.CREATE
            MoreRow.XBOX_BUTTON -> ControlTile.XBOX_BUTTON
            else -> null
        }

        /**
         * The items for the [rows] the stream menu's More shows now. A host that takes a mouse has [MOUSE] even where the mouse mode cannot be changed: the
         * companion's own touchpad is set there. [touchControls]: DELOS Geranos, a tile of its own in the stream menu.
         */
        fun visible(rows: Collection<String>, keyboardAndMouse: Boolean, touchControls: Boolean): List<MoreItem> {
            val shown = rows.mapNotNullTo(HashSet(), ::of)
            if (keyboardAndMouse) shown += MOUSE
            if (touchControls) shown += TOUCH_CONTROLS
            return entries.filter { it in shown }
        }
    }
}

/** The statistics over the stream as the Overlay page offers them. */
internal enum class OverlayMode {
    OFF, COMPACT, FULL;

    companion object {
        fun of(on: Boolean, compact: Boolean) = if (!on) OFF else if (compact) COMPACT else FULL
    }
}

/** The range of the bitrate slider, in Mbps: [NORMAL] is enough for most streams and stays fine to aim at; its end reached, it goes on to the menu's [MOST]. */
internal object BitrateScale {
    const val MIN = 5
    const val STEP = 5
    const val NORMAL = 300
    const val MOST = 1000
    val PRESETS = listOf(20, 50, 80, 150)

    fun start(current: Int, recommended: Int?): Int = if (maxOf(current, recommended ?: 0) >= NORMAL) MOST else NORMAL

    /** The end of the slider after the finger left it at [value]. */
    fun after(max: Int, value: Int): Int = if (value >= max) MOST else max
}

/**
 * What DELOS Tide makes of the stream with [multiplier]: from which frame rate to which. A stream too fast for the screen's [refreshHz] (0: unknown) gives the
 * rate that fills it exactly, as 40 to 120 with 3x: more frames would never be shown.
 */
internal fun tideFps(streamFps: Int, refreshHz: Int, multiplier: Int): Pair<Int, Int> =
    if (refreshHz <= 0 || streamFps * multiplier <= refreshHz) streamFps to streamFps * multiplier else refreshHz / multiplier to refreshHz

/**
 * One reading of the stream menu's getters, which cannot be observed. It is read again after every command and once a second; an equal reading is the same
 * state, so nothing recomposes while nothing changed. The long lists (keys, mouse modes) are read when their page opens.
 */
internal data class ControlsState(
    val playStation: Boolean,
    val tiles: List<ControlTile>,
    val more: List<MoreItem>,
    val overlay: OverlayMode,
    val overlaySize: Int,
    val bitrateMbps: Int,
    val recommendedMbps: Int?,
    val recommendedWhy: String?,
    val upscalerOn: Boolean,
    val upscalerStatus: UpscalerStatus,
    val supersampling: Boolean,
    val supersamplingPossible: Boolean,
    val supersamplingLevel: Int,
    val upscalerMode: Int,
    val sharpness: Int,
    val pearlNet: Int,
    /** False: this device is too slow for DELOS Pearl with this stream. */
    val pearlFits: Boolean,
    /** Why the upscaler, or a mode of it, cannot be used; null while everything can. */
    val upscalerNote: String?,
    val frameGen: Int,
    val frameGenChoice: Int,
    /** Why DELOS Tide is not offered here; null while it is. */
    val tideBlocked: String?,
    /** The stream's frame rate and the screen's refresh rate, 0 while unknown. */
    val streamFps: Int,
    val refreshHz: Int,
    val brightness: Int,
    val zoom: Boolean,
    val touchSensitivity: Boolean,
    val onscreen: Boolean,
    val onscreenOpacity: Int,
    val touchControls: Map<String, Any>,
    val touchControlsOn: Boolean,
    val microphone: Boolean,
    val rumblePresets: Boolean,
    val rumble: RumblePresets?,
    val rumbleProblem: String?,
    val rumbleStrength: Int,
    val gyroAim: String?,
    val gyroAimAvailable: Boolean,
    val gyroAimH: Int,
    val gyroAimV: Int,
    val gyroSmoothing: Int,
    val gyroSmoothingEnabled: Boolean,
    val gyroSmoothingHelp: String,
    val ambient: AmbientSettings,
    val pictureFit: PreferenceConfiguration.ScaleMode,
    val mouseModeAllowed: Boolean,
    val mouseMode: Int,
    val localCursor: Boolean,
    val commands: List<String>,
) {
    companion object {
        fun read(menu: StreamMenuHost, res: ShellText): ControlsState {
            val rows = moreMenuSections(menu).flatMap { it.rows }
            val guidance = menu.linkGuidance?.recommendation
            val verdict = menu.gpuVerdict
            val status = menu.upscalerStatus
            val gyroEnabled = menu.gyroSmoothingEnabled
            return ControlsState(
                playStation = menu.playStation,
                tiles = ControlTile.of(menu.side, menu.upscalerAvailable, menu.frameGenAvailable, menu.screenBrightnessAvailable, menu.inputOnly, menu.leavingQuits),
                more = MoreItem.visible(rows, menu.keyboardAndMouse, menu.touchControlsAvailable),
                overlay = OverlayMode.of(menu.overlayOn, menu.overlayCompact),
                overlaySize = menu.overlaySize,
                bitrateMbps = (menu.bitrateKbps / 1000).coerceIn(1, BitrateScale.MOST),
                recommendedMbps = guidance?.let { (it.kbps / 1000).coerceIn(1, BitrateScale.MOST) },
                recommendedWhy = guidance?.reasonText(res),
                upscalerOn = menu.upscalerRequested,
                upscalerStatus = status,
                supersampling = menu.supersamplingMode,
                supersamplingPossible = menu.supersamplingPossible,
                supersamplingLevel = menu.supersamplingLevel,
                upscalerMode = menu.upscalerMode,
                sharpness = menu.upscalerSharpness,
                pearlNet = menu.pearlNet,
                pearlFits = verdict?.pearlFits != false,
                upscalerNote = when {
                    verdict?.pearlFits == false -> gpuFitNote(res, MenuKey.MODE, menu)?.text
                    status.state == UpscalerStatus.State.UNAVAILABLE -> res.getString(R.string.stream_menu_upscaler_unavailable_status)
                    else -> null
                },
                frameGen = menu.frameGenMultiplier,
                frameGenChoice = menu.frameGenChoice,
                tideBlocked = if (verdict?.tideFits == false) gpuFitNote(res, MenuKey.FRAME_GEN_ON, menu)?.text else null,
                streamFps = verdict?.fps ?: 0,
                refreshHz = verdict?.refreshHz ?: 0,
                brightness = menu.brightnessPercent,
                zoom = menu.zoomOn,
                touchSensitivity = menu.touchSensitivityOn,
                onscreen = menu.onscreenControlsOn,
                onscreenOpacity = menu.oscOpacity,
                touchControls = menu.touchControlValues,
                touchControlsOn = menu.touchControlsOn,
                microphone = menu.microphoneAvailable && !menu.microphoneMuted,
                rumblePresets = MoreRow.RUMBLE in rows,
                rumble = menu.rumblePreset,
                rumbleProblem = menu.rumblePreset?.let { menu.rumbleProblemText(res, it) },
                rumbleStrength = menu.controllerRumbleIntensity,
                gyroAim = menu.gyroAimMode,
                gyroAimAvailable = menu.gyroAimAvailable,
                gyroAimH = menu.gyroAimSensitivity(horizontal = true),
                gyroAimV = menu.gyroAimSensitivity(horizontal = false),
                gyroSmoothing = menu.gyroSmoothing,
                gyroSmoothingEnabled = gyroEnabled,
                gyroSmoothingHelp = StreamMenuHelp.description(res, gyroSmoothingHelpKey(gyroEnabled)),
                ambient = menu.ambient,
                pictureFit = menu.videoScaleMode,
                mouseModeAllowed = MoreRow.MOUSE in rows,
                mouseMode = menu.mouseMode,
                localCursor = menu.localMouseCursorVisible,
                commands = menu.serverCommands,
            )
        }
    }
}
