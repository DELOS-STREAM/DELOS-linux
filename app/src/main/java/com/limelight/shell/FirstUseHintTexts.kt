package com.limelight.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.limelight.R
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.ShellText
import com.limelight.shell.screens.PAD_BACK
import com.limelight.shell.screens.GUIDE
import com.limelight.shell.screens.PadKind
import com.limelight.shell.screens.TutorialDevice
import com.limelight.shell.screens.TutorialInput
import com.limelight.shell.screens.TutorialPlan
import com.limelight.binding.video.GpuFit
import com.limelight.shell.settings.GpuVerdict
import com.limelight.shell.settings.StreamMenuSettings
import com.limelight.shell.settings.rememberBackGameBarValue
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.ControllerGlyphs
import com.limelight.shell.ui.Glyph
import com.limelight.shell.ui.HintChip
import com.limelight.shell.ui.HintContent
import com.limelight.shell.ui.HintRow
import com.limelight.shell.ui.InputCap
import com.limelight.shell.ui.InputKind
import com.limelight.shell.ui.PadFamily
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.hasBuiltInPad
import com.limelight.shell.ui.hasKeyboardOrMouse
import com.limelight.shell.ui.keyboardOrMouseConnected
import com.limelight.shell.ui.hasTouchscreen
import com.limelight.shell.ui.isSteamDeck
import com.limelight.shell.ui.isTvDevice
import com.limelight.shell.ui.textResources

/** The input in use now, as the tutorial and the hints name it: a TV remote, touch, the keyboard or mouse, or a controller. */
internal fun currentTutorialInput(): TutorialInput = when (ControllerGlyphs.kind) {
    InputKind.TOUCH -> TutorialInput.TOUCH
    InputKind.KEYBOARD, InputKind.POINTER -> TutorialInput.KEYBOARD
    InputKind.CONTROLLER -> if (ControllerGlyphs.remote != null) TutorialInput.REMOTE else TutorialInput.CONTROLLER
}

/**
 * The input the Guide hint ([guideHint]) teaches: a connected pad's, whatever touched the game last. In a stream the pointer moves without
 * meaning to leave the pad (a Steam Deck's trackpad, the touch screen), and the hint is about the pad's Guide all the same.
 */
internal fun guideInput(): TutorialInput = if (ControllerGlyphs.padConnected && ControllerGlyphs.remote == null) TutorialInput.CONTROLLER else currentTutorialInput()

/**
 * The controller kind for [family] on a device with [deck] (a Steam Deck) or a [builtIn] pad (a handheld): a PlayStation pad is one
 * wherever it is connected; else the Deck's or the handheld's own controls; else a Nintendo or other pad, or an Xbox-style one.
 */
internal fun padKind(family: PadFamily, deck: Boolean, builtIn: Boolean): PadKind = when {
    family == PadFamily.DUALSENSE || family == PadFamily.DUALSHOCK -> PadKind.PLAYSTATION
    deck -> PadKind.DECK
    // An AYN handheld reports its own pad as an external Xbox controller
    builtIn || family == PadFamily.AYN -> PadKind.HANDHELD
    family == PadFamily.NINTENDO -> PadKind.OTHER
    else -> PadKind.XBOX
}

/** This device as the tutorial and the hints see it ([TutorialDevice]), for the profile's settings [prefs] and the controller [family] in use. */
internal fun tutorialDevice(context: com.limelight.shell.platform.Context, prefs: com.limelight.shell.platform.SharedPreferences, family: PadFamily): TutorialDevice {
    val tv = isTvDevice(context)
    val deck = isSteamDeck(context)
    return TutorialDevice(
        tv = tv, touchscreen = hasTouchscreen(context) && !tv, keyboard = hasKeyboardOrMouse(context) && !tv,
        keyboardConnected = keyboardOrMouseConnected(context) && !tv,
        pad = padKind(family, deck, hasBuiltInPad(context)),
        // A system Back the player can press: a phone's gesture, a handheld's key (not a computer's, not a Deck's)
        deviceBack = !tv && com.limelight.shell.platform.SYSTEM_BACK && !deck,
        windowsBack = prefs.getBoolean(com.limelight.preferences.PreferenceConfiguration.BACK_GAME_BAR_PREF_STRING,
            com.limelight.preferences.PreferenceConfiguration.DEFAULT_BACK_GAME_BAR),
    )
}

/** [tutorialDevice] in a composition: it follows the controller in use and the Windows Back preference. */
@Composable
internal fun rememberTutorialDevice(prefs: com.limelight.shell.platform.SharedPreferences): TutorialDevice {
    val context = LocalContext.current
    val windowsBack = rememberBackGameBarValue(prefs).on
    val family = ControllerGlyphs.family
    return remember(context, prefs, family, windowsBack) { tutorialDevice(context, prefs, family) }
}

/** The text of [control]'s hint ([StreamControl.hint]) with its argument: the keyboard shortcut or a TV's buttons. */
private fun ShellText.streamHintText(control: com.limelight.shell.screens.StreamControl): String = when {
    control.chord.isNotEmpty() -> getString(control.hint, StreamMenuSettings.label(this, control.chord))
    control.arg != null -> getString(control.hint, control.arg)
    else -> getString(control.hint)
}

/** Home's first visit (prototype "First Home"): Game info, options and Back for the input in hand. */
@Composable
internal fun homeHint(): HintContent {
    val res = textResources()
    val ps = ControllerGlyphs.family == PadFamily.DUALSENSE || ControllerGlyphs.family == PadFamily.DUALSHOCK
    return HintContent(res.getString(when (currentTutorialInput()) {
        TutorialInput.TOUCH -> R.string.hint_home_touch
        TutorialInput.KEYBOARD -> R.string.hint_home_keys
        TutorialInput.REMOTE -> R.string.hint_home_remote
        TutorialInput.CONTROLLER -> if (ps) R.string.hint_home_ps else R.string.hint_home_pad
    }))
}

/**
 * Game info's first visit (prototype "First Game info"): scroll for more, Back. The text names the keys ({DOWN}, {B}); only touch, whose
 * text names a gesture, draws the swipe beside it ([FirstUseHints.sideGlyphs]).
 */
@Composable
internal fun gameInfoHint(): HintContent {
    val res = textResources()
    val ps = ControllerGlyphs.family == PadFamily.DUALSENSE || ControllerGlyphs.family == PadFamily.DUALSHOCK
    val input = currentTutorialInput()
    return HintContent(
        res.getString(when (input) {
            TutorialInput.TOUCH -> R.string.hint_game_info_touch
            TutorialInput.KEYBOARD -> R.string.hint_game_info_keys
            TutorialInput.REMOTE -> R.string.hint_game_info_remote
            TutorialInput.CONTROLLER -> if (ps) R.string.hint_game_info_ps else R.string.hint_game_info_pad
        }),
        glyphs = if (input == TutorialInput.TOUCH) listOf(listOf(Glyph.Icon(Symbols.SWIPE_UP))) else emptyList(),
    )
}

/** The first stream (prototype "First stream"): how [input] opens the stream menu on [device]. */
internal fun streamHint(res: ShellText, input: TutorialInput, device: TutorialDevice): HintContent {
    val control = TutorialPlan.streamControl(input, device)
    return HintContent(res.streamHintText(control), glyphs = control.glyphs, backIsAction = control.backIsAction)
}

/**
 * One step of the stream menu's tour ([StreamMenuTour]; prototype `build/stream-tour-proto`): what the tile [label] does, in a plain
 * sentence (the consoles' streams, [side], have their own More, Disconnect and Rest mode), "Press A to try it" where the tile opens a page,
 * DELOS Pearl's verdict from the device benchmark ([verdict]) on the Upscaler, where the tour stands ([index] of [count]) and its chips:
 * Next (Done on the last step), Back (not on the first), End tips.
 */
internal fun tourHint(res: ShellText, step: StreamMenuTour.Step, index: Int, count: Int, label: String, side: PlatformSide, verdict: GpuVerdict?,
                      leavingQuits: Boolean = false): HintContent {
    val console = side != PlatformSide.PC
    val text = res.getString(when (step.item) {
        BarItem.RESUME -> R.string.stream_tour_resume
        BarItem.KEYBOARD -> R.string.stream_tour_keyboard
        BarItem.OVERLAY -> R.string.stream_tour_overlay
        // The Brightness slot holds the Bitrate on a PC, the brightness on a console; the Bitrate slot the Upscaler, the Upscaler slot
        // Frame generation (StreamMenuRoot's circles)
        BarItem.BRIGHTNESS -> if (console) R.string.stream_tour_brightness else R.string.stream_tour_bitrate
        BarItem.BITRATE -> R.string.stream_tour_upscaler
        BarItem.UPSCALER -> R.string.stream_tour_frame_gen
        BarItem.TOUCH -> R.string.stream_tour_touch
        BarItem.MORE -> when (side) {
            PlatformSide.PC -> R.string.stream_tour_more
            PlatformSide.PLAYSTATION -> R.string.stream_tour_more_ps
            PlatformSide.XBOX -> R.string.stream_tour_more_xbox
        }
        BarItem.DISCONNECT -> if (console) R.string.stream_tour_disconnect_ps else R.string.stream_tour_disconnect
        BarItem.QUIT -> if (leavingQuits) R.string.xbox_tour_quit_game else if (console) R.string.stream_tour_rest else R.string.stream_tour_quit
    }, label) + if (step.kind == StreamMenuTour.Kind.TRY) " " + res.getString(R.string.stream_tour_try) else ""
    val pearl = verdict?.takeIf { step.item == UPSCALER_TILE && it.measured }?.let {
        HintRow(if (it.pearl == GpuFit.Fit.TOO_SLOW) res.getString(R.string.hint_pearl_slow) else res.getString(R.string.hint_pearl_fits, it.lines, it.fps),
            icon = Symbols.DELOS_PEARL)
    }
    val chips = listOfNotNull(
        HintChip(StreamMenuTour.CHIP_NEXT, Glyph.DPAD_HORIZONTAL, res.getString(if (index == count - 1) R.string.stream_tour_done else R.string.stream_tour_next)),
        if (index > 0) HintChip(StreamMenuTour.CHIP_BACK, Glyph.DPAD_HORIZONTAL, res.getString(R.string.stream_tour_back)) else null,
        HintChip(StreamMenuTour.CHIP_END, Glyph.B, res.getString(R.string.stream_tour_end)),
    )
    return HintContent(text, rows = listOfNotNull(pearl), card = true, step = res.getString(R.string.stream_tour_step, index + 1, count), chips = chips)
}

/**
 * Back in the game after the stream menu's tour (owner, 2026-12-22: the stream menu taught Guide while Guide did nothing in it): how the
 * input in hand sends Guide to the PC (Guide itself, DELOS-android#320; a handheld's Back too, a tap or, with the Windows Back preference
 * off, a hold; the Deck's L4; on a TV the line that a few TVs keep Guide, where a controller's Back sends it); null for any other input.
 */
internal fun guideHint(res: ShellText, input: TutorialInput, device: TutorialDevice): HintContent? {
    if (input != TutorialInput.CONTROLLER) return null
    val (glyphs, text) = when (device.pad) {
        PadKind.DECK -> listOf(listOf(GUIDE)) to R.string.hint_guide_deck
        PadKind.HANDHELD -> listOf(listOf(GUIDE), listOf(PAD_BACK)) to if (device.windowsBack) R.string.hint_guide_back else R.string.hint_guide_handheld
        PadKind.PLAYSTATION, PadKind.OTHER, PadKind.XBOX -> listOf(listOf(GUIDE)) to R.string.hint_guide_pc
    }
    val note = when {
        device.pad == PadKind.HANDHELD -> R.string.hint_windows_back.takeIf { !device.windowsBack }
        device.tv -> R.string.hint_guide_note_tv
        else -> null
    }
    // A handheld's Back is one of the ways it teaches: Back reaches the stream then and ends the hint (FirstUseHints.key)
    return HintContent(res.getString(R.string.hint_guide_title), rows = listOf(HintRow(res.getString(text), glyphs = glyphs)),
        note = note?.let(res::getString), card = true, backIsAction = device.pad == PadKind.HANDHELD)
}

/**
 * The first PlayStation stream (prototype "First PlayStation stream"): the PS button, the touchpad and Create on the input in hand
 * (owner's device facts, 2026-12-16): a handheld's Select (tap: touchpad, hold: Create) and Back (PS); the Deck's View (tap, hold)
 * and L4 (PS); another pad's View and held Guide; a DualSense's own buttons, only its held PS named; on a TV the same, with the line that a
 * few TVs keep the PS or Guide button, where a controller's Back is PS (DELOS-android#320: most TVs pass it to the app); touch: the screen is
 * the touchpad; a remote: connect a controller. Null for the keyboard (nothing to show).
 */
internal fun playStationHint(res: ShellText, input: TutorialInput, device: TutorialDevice): HintContent? {
    val icon = Symbols.PLAYSTATION_MARK
    return when (input) {
        TutorialInput.KEYBOARD -> null
        TutorialInput.REMOTE -> HintContent(res.getString(R.string.hint_ps_remote), icon = icon)
        TutorialInput.TOUCH -> HintContent(res.getString(R.string.tutorial_ps_touch_body), glyphs = listOf(listOf(Glyph.Pad(com.limelight.shell.ui.GlyphRole.TOUCHPAD))), icon = icon, card = true)
        TutorialInput.CONTROLLER -> {
            val ps = res.getString(R.string.hint_ps_ps)
            val touchpad = res.getString(R.string.hint_ps_touchpad)
            val create = res.getString(R.string.hint_ps_create)
            val view = listOf(listOf(Glyph.MENU_LEFT))
            val rows = when {
                device.pad == PadKind.PLAYSTATION -> listOf(HintRow(res.getString(R.string.hint_ps_press_ps), listOf(listOf(GUIDE)), result = ps))
                device.pad == PadKind.HANDHELD -> listOf(
                    HintRow(res.getString(R.string.hint_ps_press_back), listOf(listOf(PAD_BACK)), result = ps),
                    HintRow(res.getString(R.string.tutorial_ps_select_tap), view, result = touchpad),
                    HintRow(res.getString(R.string.tutorial_ps_select_hold), view, result = create),
                )
                else -> listOf(
                    if (device.pad == PadKind.DECK) HintRow(res.getString(R.string.hint_ps_press_l4), listOf(listOf(GUIDE)), result = ps)
                    else HintRow(res.getString(R.string.hint_ps_press_guide), listOf(listOf(GUIDE)), result = ps),
                    HintRow(res.getString(R.string.hint_ps_tap_view), view, result = touchpad),
                    HintRow(res.getString(R.string.hint_ps_hold_view), view, result = create),
                )
            }
            val note = res.getString(when {
                device.tv -> R.string.hint_ps_note_tv
                device.pad == PadKind.PLAYSTATION -> R.string.hint_ps_note_ps
                device.pad == PadKind.HANDHELD -> R.string.hint_ps_note_handheld
                device.pad == PadKind.DECK -> R.string.hint_ps_note_deck
                else -> R.string.hint_ps_note_pad
            })
            HintContent(res.getString(R.string.hint_ps_title), rows = rows, note = note, icon = icon, card = true)
        }
    }
}

/** The first XBOX stream: the device's Back is the XBOX button there; null where nothing has such a Back (a pad's own Guide needs no hint). */
internal fun xboxHint(res: ShellText, input: TutorialInput, device: TutorialDevice): HintContent? = when {
    input == TutorialInput.CONTROLLER && device.pad == PadKind.HANDHELD -> HintContent(res.getString(R.string.hint_xbox_back), glyphs = listOf(listOf(PAD_BACK)), icon = Symbols.XBOX_MARK)
    input == TutorialInput.TOUCH && device.deviceBack -> HintContent(res.getString(R.string.hint_xbox_back_touch), icon = Symbols.XBOX_MARK)
    else -> null
}

/** The profile's settings, for the hints outside the shell (the stream window). */
internal fun hintPrefs(context: com.limelight.shell.platform.Context) = ProfileStore.currentSettings(context)
