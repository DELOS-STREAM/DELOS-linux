package com.limelight.shell.ps

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.limelight.R
import com.limelight.ps.PsPrefs
import com.limelight.ps.PsRoutes
import com.limelight.shell.LocalShell
import com.limelight.shell.Screen
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.LocalActivity
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.SharedPreferences
import com.limelight.shell.platform.ShellText
import com.limelight.shell.platform.stringResource
import com.limelight.shell.screens.SettingsContent
import com.limelight.shell.screens.SettingsItem
import com.limelight.shell.screens.settingSearchTerms
import com.limelight.shell.screens.settingsItem
import com.limelight.shell.settings.*
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The settings of a PS5 ([ps5]) or a PS4 (#180), whose own rows are in the model's file ([PsPrefs.FILE], [PsPrefs.FILE_PS4]); a PS4's do not
 * show what it cannot stream ([PsPrefs.PS5_ONLY]). [back]: these settings, to come back to from a screen opened here.
 */
@Composable
internal fun playStationSettings(profiles: ProfileStore, ps5: Boolean, back: Screen): SettingsContent {
    val kind = remember(ps5) { ConsoleSettingsKind.playStation(ps5) }
    return consoleSettings(profiles, kind, back, { PsPrefs.prefs(it, ps5) }) { values, prefs ->
        val internet = if (kind.internetPlay) internetPlayRows(values, prefs) else emptyList()
        internet + addConsoleRow(Screen.PairPs(PsPairStep.Find, back))
    }
}

/**
 * What a console's settings list: its own rows, from the file [open] gives and those only this [kind] of console has ([more]), and the stream
 * settings every platform shares, which are the profile's ([ConsoleStorage]).
 */
@Composable
internal fun consoleSettings(
    profiles: ProfileStore, kind: ConsoleSettingsKind, back: Screen, open: (com.limelight.shell.platform.Context) -> SharedPreferences,
    more: @Composable (values: Map<String, *>, prefs: SharedPreferences) -> List<SettingsItem>,
): SettingsContent {
    val context = LocalContext.current
    val catalog = profiles.catalog
    val profile by profiles.profiles.collectAsStateWithLifecycle()
    val prefs = remember(kind.side, kind.codecs, profile.currentId) { open(context) }
    val stream = remember(prefs) { StreamSettingsStore(catalog) { prefs } }
    val shared = remember(prefs) { StreamSettingsStore(catalog, profiles::settings) }
    DisposableEffect(stream, shared) { onDispose { stream.close(); shared.close() } }
    val values by stream.values.collectAsStateWithLifecycle()
    val device = com.limelight.shell.screens.rememberCapabilities { shared.capabilities = it }
    val caps = if (kind.side == PlatformSide.PLAYSTATION) com.limelight.shell.screens.rememberDecodable(device, PsSettingsLogic.decoded(values, VideoCodec.HEVC in kind.codecs), catalog, kind.allowed)
        else device
    val gpu = com.limelight.shell.screens.rememberGpuFit(values)
    // A Pearl or Tide that is on but too slow for these settings is turned off (owner, 2026-12-14)
    LaunchedEffect(gpu) { gpu?.let { stream.turnOffWhatDoesNotFit(it) } }
    val forAll = com.limelight.shell.screens.catalogRows(catalog.visible.filter { SettingScopes.global(it.row) }, stream, values, caps, gpu,
        com.limelight.shell.screens.settingsActions(shared, back)) { spec, value ->
        // The profile's own store, which knows what else follows (a cutout and the PC's resolution); choosing the value the profile has counts too
        shared.write(spec, value)
        ConsoleStorage.settle(context, listOf(spec.key))
    }
    val own = consoleRows(kind, catalog, stream, values, caps, gpu, prefs) + more(values, prefs)
    return SettingsContent(forAll + own.filter { it.key !in kind.hidden }, values, stringResource(kind.note))
}

/** "Add a console" of the Devices tab: the screens the start screen's own tile opens. */
@Composable
internal fun addConsoleRow(to: Screen): SettingsItem {
    val res = textResources()
    val shell = LocalShell.current
    return settingsItem(res, CONSOLE_ADD, Symbols.ADD_DEVICE, res.getString(R.string.xbox_add_console), res.getString(R.string.settings_console_add_description), RowValue.Action {
        shell.settings(if (to is Screen.Xbox) PlatformSide.XBOX else PlatformSide.PLAYSTATION).focus = CONSOLE_ADD
        shell.navigate(to)
    })
}

/** Where a console's bitrate slider and its zones end, in kbit/s: [most] with the lock open or not, [sure] and [reported] by the picture's lines. */
internal class ConsoleBitrate(val most: (unlocked: Boolean) -> Int, val sure: (Int) -> Int, val reported: (Int) -> Int,
                              /** What the help says besides the zones. */
                              @param:StringRes val note: Int? = null, /** The number in it, if it has one. */ val noteValue: Int = 0)

/** What the rows of a console's settings differ in; everything else is the same for a PlayStation and an XBOX ([consoleRows]). */
internal class ConsoleSettingsKind(
    val side: PlatformSide,
    /** What these settings are for. */
    @param:StringRes val note: Int,
    /** Rows of its side this model has no use for. */
    val hidden: Set<String>,
    /** The codecs it sends. */
    val codecs: Set<VideoCodec>,
    /** What it streams of a row's choices. */
    val allowed: Map<String, Set<String>>,
    /** Its own wording of the catalog's rows ([PsSettingsLogic.details]) and of the consoles' own. */
    val help: Map<String, Int>, val texts: Map<String, Int> = emptyMap(),
    val bitrate: ConsoleBitrate,
    @param:StringRes val gyroAimHeld: Int,
    val internetPlay: Boolean,
    /** Of a PlayStation: its model. */
    val ps5: Boolean? = null,
) {
    /** The names of the values of the rows only a console has, in their order. */
    val choices: Map<String, Map<String, Int>> = mapOf(
        PsPrefs.VIDEO_QUEUE to linkedMapOf("few" to R.string.ps_settings_video_queue_few, "normal" to R.string.ps_settings_video_queue_normal, "many" to R.string.ps_settings_video_queue_many),
        PsPrefs.AUDIO_BUFFER to linkedMapOf("low" to R.string.ps_settings_audio_buffer_low, "normal" to R.string.ps_settings_audio_buffer_normal, "high" to R.string.ps_settings_audio_buffer_high),
        PsPrefs.GYRO_AIM to linkedMapOf("off" to R.string.ps_settings_gyro_aim_off, "aim" to gyroAimHeld, "always" to R.string.ps_settings_gyro_aim_always),
    )

    /**
     * Whether a stream of this console takes [value] for [key], which its row or that row's slider then shows; [prefs]: its settings. With the
     * automatic bitrate on it takes no other, and its row is off.
     */
    fun offers(key: String, value: Any, prefs: SharedPreferences): Boolean = when (key) {
        BITRATE_KEY -> !PsPrefs.autoBitrate(prefs) && value is Int && value in PsPrefs.MIN_BITRATE_KBPS..bitrate.most(prefs.getBoolean(PsPrefs.UNLOCK_BITRATE, false))
        PsPrefs.METERED_BITRATE -> value is Int && value in PsPrefs.MIN_BITRATE_KBPS..bitrate.most(false)
        else -> allowed[key]?.let { value in it } ?: true
    }

    companion object {
        fun playStation(ps5: Boolean) = ConsoleSettingsKind(PlatformSide.PLAYSTATION, R.string.ps_settings_note, if (ps5) emptySet() else PsPrefs.PS5_ONLY, PsSettingsLogic.codecs(ps5), PsSettingsLogic.allowed, PsSettingsLogic.help,
            bitrate = ConsoleBitrate(PsSettingsLogic::maxBitrate, PsPrefs::idealBitrateKbps, PsPrefs::autoCeilingKbps),
            gyroAimHeld = R.string.ps_settings_gyro_aim_l2, internetPlay = ps5, ps5 = ps5)
    }
}

/** The rows of the console's own file: the catalogue's (choices narrowed to what the console streams), then those a PC has not; device-hidden ones left out. */
@Composable
private fun consoleRows(
    kind: ConsoleSettingsKind, catalog: SettingsCatalog, stream: StreamSettingsStore, values: Map<String, *>, caps: SettingsCapabilities?, gpu: GpuVerdict?,
    prefs: SharedPreferences,
): List<SettingsItem> {
    val res = textResources()
    val ranges = com.limelight.shell.ui.LocalDelosColors.current.status
    val auto = values[PsPrefs.AUTO_BITRATE] as? Boolean ?: true
    val unlocked = values[PsPrefs.UNLOCK_BITRATE] as? Boolean ?: false
    val maxBitrate = kind.bitrate.most(unlocked)
    val height = (values["list_resolution"] as? String)?.substringAfter('x')?.toIntOrNull() ?: 1080
    val budget = com.limelight.shell.screens.rememberFrameBudget()
    // A Kishi V3 Pro XL plays the console's DualSense haptics as Sensa HD frames: the Rumble feel row is left out
    val context = com.limelight.shell.platform.LocalContext.current
    val sensa = remember(context) { sensaPadConnected(context) }
    val touchscreen = LocalActivity.current?.let { com.limelight.shell.screens.hasTouchscreen(it) } != false
    val hidden = caps?.hidden.orEmpty()
    val searchTerms = remember(res) { HashMap<String, String>() }
    val classic = catalog.visible
        .filter { SettingScopes.of(it.row, kind.side) == SettingScopes.Scope.OWN && it.key !in hidden && it.row !in hidden && it.key !in kind.hidden &&
            TouchOnlySettings.shown(it, touchscreen) && PsSettingsLogic.shows(it.key, sensa) && rowShownFor(it.row, values) }
        .flatMap { pcSpec ->
            // The catalog's help speaks of the PC; the console's own wording replaces it where it matters
            val spec = kind.help[pcSpec.key]?.let { pcSpec.copy(description = res.getString(it)) } ?: pcSpec
            val current = values[spec.key] ?: spec.default
            // A console streams its own 16:9 sizes whatever this screen's shape: the resolution row does not take the device's sizes
            // (on a 16:10 Steam Deck they hold no 1920 x 1080, which then showed as unavailable), only their name for one that is this screen's own
            val device = if (spec.kind != SettingKind.CHOICE || caps == null) spec.choices else if (spec.key == "list_resolution") caps.named(res, spec.choices, values) else caps.choices(res, spec, values)
            val decoded = PsSettingsLogic.decoded(values, VideoCodec.HEVC in kind.codecs)
            val choices = (kind.allowed[spec.key]?.let { allowed -> device.filter { it.value in allowed } } ?: device)
                .let { caps?.decodable(spec.key, it, decoded) ?: it }
            val bitrate = spec.key == BITRATE_KEY
            val value = when (spec.kind) {
                SettingKind.TOGGLE -> RowValue.Toggle(current as? Boolean ?: false) { stream.write(spec, it) }
                SettingKind.CHOICE -> RowValue.Choice(spec.choiceLabel(res, current, choices), { dir ->
                    nextSettingChoice(current, choices, dir)?.let { stream.write(spec, it.value) }
                }, options = choices.map { it.label }, selected = choices.indexOfFirst { it.value == current },
                    onPick = { i -> choices.getOrNull(i)?.let { stream.write(spec, it.value) } })
                // The bitrate within what the console streams (PsPrefs.maxBitrateKbps), coloured by what this size is sure to get
                SettingKind.SLIDER -> if (bitrate) RowValue.Slider(PsSettingsLogic.bitrate(current, maxBitrate),
                    PsPrefs.MIN_BITRATE_KBPS, maxBitrate,
                    spec.step, spec.unit, spec.divisor, zones = listOf(
                        SliderZone(kind.bitrate.sure(height), ranges.online),
                        SliderZone(kind.bitrate.reported(height), ranges.high),
                        SliderZone(kind.bitrate.most(true), ranges.over),
                    )) { stream.write(spec, it) }
                    else com.limelight.shell.screens.sliderValue(res, spec, current) { stream.write(spec, it) }
                else -> RowValue.Info(current?.toString().orEmpty())
            }
            // The bitrate's help is its zones (the PC text points at the stream menu's bitrate, which a console stream lacks)
            val row = SettingsItem(spec.row, spec.tab, spec.section, spec.icon, spec.label, spec.description, value,
                detail = if (bitrate) listOfNotNull(res.getString(R.string.ps_settings_bitrate_zones), kind.bitrate.note?.let { res.getString(it, kind.bitrate.noteValue) }).joinToString("\n\n")
                else PsSettingsLogic.details(res, spec, values, choices, budget, caps?.note(res, spec.key, decoded, kind.codecs)),
                searchTerms = searchTerms.getOrPut(spec.key) { PsSettingsLogic.searchTerms(res, spec, kind.allowed) }, enabled = caps != null && stream.enabled(spec, caps, gpu) && !(bitrate && auto), impact = impact(spec.key, values),
                gpuFit = SettingsHelp.gpuFit(res, spec.key, values, gpu))
            // Automatic bitrate sits right above the bitrate it replaces, the unlock and the metered bitrate below it
            if (bitrate) listOf(autoBitrateRow(res, auto, prefs), row, unlockBitrateRow(res, unlocked, !auto, prefs),
                meteredBitrateRow(res, spec, values, prefs, kind.bitrate.most(false), kind.texts[PsPrefs.METERED_BITRATE] ?: R.string.ps_settings_metered_bitrate_description), meteredAutoBitrateRow(res, values, prefs)) else listOf(row)
        }
    // A console row the device has no use for is hidden as the classic ones (PlayStation sound on device without USB host)
    return classic + ownRows(kind, values, prefs).filter { it.key !in hidden }
}

/**
 * The most a stream asks for on a metered network (PsPrefs.METERED_BITRATE), as the PC streams' bitrate on metered networks; in the
 * bitrate's units ([spec]).
 */
private fun meteredBitrateRow(res: com.limelight.shell.platform.ShellText, spec: SettingSpec, values: Map<String, *>, prefs: SharedPreferences, most: Int,
                             @StringRes description: Int): SettingsItem {
    val text = res.getString(description)
    val value = PsSettingsLogic.meteredBitrate(values[PsPrefs.METERED_BITRATE], most)
    return settingsItem(res, PsPrefs.METERED_BITRATE, Symbols.METERED_NETWORK, res.getString(R.string.title_seekbar_metered_bitrate), text,
        RowValue.Slider(value, PsPrefs.MIN_BITRATE_KBPS, most, PsPrefs.METERED_BITRATE_STEP_KBPS, spec.unit, spec.divisor) {
            prefs.edit().putInt(PsPrefs.METERED_BITRATE, it).apply()
        })
}

/** Automatic bitrate on a metered network (PsPrefs.METERED_AUTO_BITRATE), apart from the home choice; capped by the row above. */
private fun meteredAutoBitrateRow(res: com.limelight.shell.platform.ShellText, values: Map<String, *>, prefs: SharedPreferences): SettingsItem {
    val text = res.getString(R.string.ps_settings_metered_auto_bitrate_description)
    return settingsItem(res, PsPrefs.METERED_AUTO_BITRATE, Symbols.METERED_NETWORK, res.getString(R.string.ps_settings_metered_auto_bitrate_title), text,
        RowValue.Toggle(values[PsPrefs.METERED_AUTO_BITRATE] as? Boolean ?: true) {
            prefs.edit().putBoolean(PsPrefs.METERED_AUTO_BITRATE, it).apply()
        })
}

private const val BITRATE_KEY = "seekbar_bitrate_kbps"

/** The console picks its bitrate from the loss DELOS reports (PsPrefs.AUTO_BITRATE); the fixed bitrate row is off while it does. */
private fun autoBitrateRow(res: com.limelight.shell.platform.ShellText, on: Boolean, prefs: SharedPreferences): SettingsItem {
    val text = res.getString(R.string.ps_settings_auto_bitrate_description)
    return settingsItem(res, PsPrefs.AUTO_BITRATE, Symbols.NETWORK_CHECK, res.getString(R.string.ps_settings_auto_bitrate_title), text,
        RowValue.Toggle(on) { prefs.edit().putBoolean(PsPrefs.AUTO_BITRATE, it).apply() })
}

/** A fixed bitrate past what a PS5 is reported to send (PsPrefs.UNLOCK_BITRATE); locking it again brings a higher bitrate back down. */
private fun unlockBitrateRow(res: com.limelight.shell.platform.ShellText, on: Boolean, enabled: Boolean, prefs: SharedPreferences): SettingsItem {
    val text = res.getString(R.string.ps_settings_unlock_bitrate_description)
    return settingsItem(res, PsPrefs.UNLOCK_BITRATE, Symbols.MANUAL_BITRATE, res.getString(R.string.ps_settings_unlock_bitrate_title), text,
        RowValue.Toggle(on) { unlock ->
            val edit = prefs.edit().putBoolean(PsPrefs.UNLOCK_BITRATE, unlock)
            val current = prefs.getInt(BITRATE_KEY, 0)
            val clamped = PsSettingsLogic.relockedBitrate(current, unlock)
            if (clamped != current) edit.putInt(BITRATE_KEY, clamped)
            edit.apply()
        }, enabled = enabled)
}

/** The rows that only a console has, written straight to the [PsPrefs] keys; [values] makes them follow every change of the file. */
@Composable
private fun ownRows(kind: ConsoleSettingsKind, values: Map<String, *>, prefs: SharedPreferences): List<SettingsItem> {
    val res = textResources()
    val askMicrophone = rememberPsMicrophone { prefs.edit().putBoolean(PsPrefs.MICROPHONE, true).apply() }
    fun toggle(key: String, icon: String, @StringRes label: Int, @StringRes description: Int): SettingsItem {
        val on = values[key] as? Boolean ?: PsPrefs.DEFAULTS[key] == true
        return settingsItem(res, key, icon, res.getString(label), res.getString(description),
            RowValue.Toggle(on) { prefs.edit().putBoolean(key, it).apply() })
    }
    fun choice(key: String, icon: String, @StringRes label: Int, @StringRes description: Int): SettingsItem {
        val choices = kind.choices.getValue(key)
        val options = choices.keys.toList()
        val names = choices.values.map { res.getString(it) }
        val index = PsSettingsLogic.choiceIndex(options, values[key] as? String ?: options[0])
        fun pick(i: Int) = prefs.edit().putString(key, options[i]).apply()
        val text = res.getString(description)
        return settingsItem(res, key, icon, res.getString(label), text,
            RowValue.Choice(names[index], { dir -> pick(PsSettingsLogic.nextChoice(index, dir, options.size)) }, options = names, selected = index, onPick = ::pick), "${names[index]}\n\n$text")
    }
    // One axis of the gyro aiming sensitivity, in percent: the default for games without their own value (PsPrefs.gyroAim)
    fun slider(key: String, @StringRes label: Int, @StringRes description: Int, default: Int): SettingsItem {
        val text = res.getString(description)
        val value = PsSettingsLogic.gyro(values[key], default)
        return settingsItem(res, key, Symbols.GYRO_AIM_SENSITIVITY, res.getString(label), text,
            RowValue.Slider(value, PsPrefs.GYRO_AIM_MIN, PsPrefs.GYRO_AIM_MAX, PsPrefs.GYRO_AIM_STEP, " %") { prefs.edit().putInt(key, it).apply() })
    }
    return listOf(
            toggle(PsPrefs.KEYFRAME_ON_LOSS, Symbols.REFRESH, R.string.ps_settings_keyframe_title, R.string.ps_settings_keyframe_description),
            toggle(PsPrefs.VISIBLE_LOSS, Symbols.HIGH_QUALITY, R.string.ps_settings_visible_loss_title, R.string.ps_settings_visible_loss_description),
            choice(PsPrefs.VIDEO_QUEUE, Symbols.HOURGLASS_TOP, R.string.ps_settings_video_queue_title, R.string.ps_settings_video_queue_description),
            toggle(PsPrefs.SOUND_ON_DEVICE, Symbols.PLAYER_VOLUME_LOW, R.string.title_checkbox_sound_on_device,
                R.string.summary_checkbox_sound_on_device),
            choice(PsPrefs.AUDIO_BUFFER, Symbols.TIMER, R.string.ps_settings_audio_buffer_title, R.string.ps_settings_audio_buffer_description),
            toggle(PsPrefs.SWAP_CHANNELS, Symbols.SWAP_HORIZ, R.string.ps_settings_swap_channels_title, R.string.ps_settings_swap_channels_description),
            run {
                val on = values[PsPrefs.MICROPHONE] as? Boolean ?: false
                val text = res.getString(R.string.ps_settings_microphone_description)
                settingsItem(res, PsPrefs.MICROPHONE, Symbols.MICROPHONE, res.getString(R.string.ps_settings_microphone_title), text, RowValue.Toggle(on) { want ->
                    if (want) askMicrophone()
                    else prefs.edit().putBoolean(PsPrefs.MICROPHONE, false).apply()
                })
            },
            toggle(PsPrefs.DUALSENSE_USB, Symbols.PAD_DUALSENSE_R2, R.string.ps_settings_dualsense_usb_title,
                R.string.ps_settings_dualsense_usb_description),
            toggle(PsPrefs.TOUCHSCREEN_TOUCHPAD, Symbols.PAD_DUALSENSE_TOUCHPAD, R.string.ps_settings_touchscreen_touchpad_title,
                R.string.ps_settings_touchscreen_touchpad_description),
            choice(PsPrefs.GYRO_AIM, Symbols.GYRO_AIM, R.string.ps_settings_gyro_aim_title, kind.texts[PsPrefs.GYRO_AIM] ?: R.string.ps_settings_gyro_aim_description),
            slider(PsPrefs.GYRO_AIM_H, R.string.ps_settings_gyro_aim_h_title, R.string.ps_settings_gyro_aim_h_description, PsPrefs.GYRO_AIM_H_DEFAULT),
            slider(PsPrefs.GYRO_AIM_V, R.string.ps_settings_gyro_aim_v_title, R.string.ps_settings_gyro_aim_v_description, PsPrefs.GYRO_AIM_V_DEFAULT),
    ).filter { SettingScopes.on(it.key, kind.side) }
}

/**
 * Internet play's rows (PsRoutes.internet; none on a platform without it). The switch (opt-in) turns it on with the PSN sign-in kept on
 * this device, refreshed silently when needed; only without one, or when PSN refuses it, it opens pairing's sign-in screen
 * (PsPairStep.InternetSignIn), so Sony's page opens as every PSN sign-in does, and its sign-in keeps the tokens; back there returns to
 * this row. Turning it off keeps the sign-in (owner, 2026-12-12: sign in once). The handover of a home stream needs it on. While a
 * sign-in is kept, Sign out of PSN deletes it after a confirmation, with every console's PSN id.
 */
@Composable
private fun internetPlayRows(values: Map<String, *>, prefs: SharedPreferences): List<SettingsItem> {
    val play = PsRoutes.internet ?: return emptyList()
    val res = textResources()
    val shell = LocalShell.current
    val context = LocalContext.current
    val tracker = com.limelight.shell.LocalFocusTracker.current
    val feedback = LocalFeedback.current
    val scope = rememberCoroutineScope()
    val on by remember(play) { play.on(context) }.collectAsStateWithLifecycle()
    val signedIn by remember(play) { play.signedIn(context) }.collectAsStateWithLifecycle()
    // One switch at a time: turning on may wait for PSN's refresh
    var switching by remember { mutableStateOf(false) }
    val playText = res.getString(R.string.ps_settings_internet_play_description)
    val handoverText = res.getString(R.string.ps_settings_internet_handover_description)
    val signOutText = res.getString(R.string.ps_settings_psn_sign_out_description)
    fun signOut() {
        feedback.play(Cue.OPEN)
        shell.openLayer(com.limelight.shell.Layer.Dialog(com.limelight.shell.DialogSpec(
            res.getString(R.string.ps_psn_sign_out_confirm_title), res.getString(R.string.ps_psn_sign_out_confirm_note), emptyList(),
            res.getString(R.string.ps_psn_sign_out_confirm_action),
        ) {
            play.signOut(context)
            forgetPsSignInPage()
            shell.showToast(res.getString(R.string.ps_psn_signed_out), Symbols.LOGOUT)
            true
        }), tracker)
    }
    return listOfNotNull(
        settingsItem(res, PsPrefs.INTERNET_PLAY, Symbols.PUBLIC, res.getString(R.string.ps_settings_internet_play_title), playText,
            RowValue.Toggle(on) { want ->
                if (switching) return@Toggle
                switching = true
                scope.launch {
                    val done = withContext(Dispatchers.IO) {
                        PsSettingsLogic.switchInternetPlay(want, signedIn, { play.turnOn(context) }, { play.turnOff(context) })
                    }
                    switching = false
                    when (done) {
                        PsSettingsLogic.InternetSwitch.OFF -> shell.showToast(res.getString(R.string.ps_internet_play_off), Symbols.PUBLIC)
                        PsSettingsLogic.InternetSwitch.ON ->
                            shell.showToast(res.getString(R.string.ps_internet_play_on), Symbols.PUBLIC, kind = com.limelight.utils.ToastKind.SUCCESS)
                        PsSettingsLogic.InternetSwitch.SIGN_IN -> shell.navigate(internetSignInScreen(ps5 = true))
                    }
                }
            }),
        settingsItem(res, PsPrefs.INTERNET_HANDOVER, Symbols.WIFI_OFF, res.getString(R.string.ps_settings_internet_handover_title), handoverText,
            RowValue.Toggle(values[PsPrefs.INTERNET_HANDOVER] as? Boolean ?: false) { prefs.edit().putBoolean(PsPrefs.INTERNET_HANDOVER, it).apply() },
            enabled = on),
        if (signedIn) settingsItem(res, PsPrefs.PSN_SIGN_OUT, Symbols.LOGOUT, res.getString(R.string.ps_settings_psn_sign_out_title), signOutText,
            RowValue.Action(::signOut)) else null,
    )
}

/** Where the internet play switch goes: pairing's sign-in screen, back to the switch in the settings of this model ([ps5]). */
internal fun internetSignInScreen(ps5: Boolean) =
    Screen.PairPs(PsPairStep.InternetSignIn, back = Screen.PsSettings(ps5, row = PsPrefs.INTERNET_PLAY))

/** Console-independent row values used by the screen for both PS4 and PS5. */
internal object PsSettingsLogic {
    val allowed = mapOf(
        "list_resolution" to setOf("640x360", "1280x720", "1920x1080"),
        "list_fps" to setOf("30", "60"),
        "video_format" to setOf("neverh265", "forceh265"),
        "frame_pacing" to PsPrefs.FRAME_PACING,
    )
    val help = mapOf(
        "list_resolution" to R.string.ps_help_list_resolution,
        "list_fps" to R.string.ps_help_list_fps,
        "video_format" to R.string.ps_help_video_format,
        "checkbox_enable_hdr" to R.string.ps_help_checkbox_enable_hdr,
        "frame_pacing" to R.string.ps_help_frame_pacing,
    ) + sharedHelp

    /** The rows whose PC help speaks of the PC, worded for both consoles. */
    val sharedHelp: Map<String, Int> get() = upscalerHelp + mapOf(
        "checkbox_auto_orientation" to R.string.ps_help_checkbox_auto_orientation,
        "checkbox_gamepad_motion_sensors" to R.string.ps_help_checkbox_gamepad_motion_sensors,
        "checkbox_gamepad_motion_other_pads" to R.string.ps_help_checkbox_gamepad_motion_other_pads,
    )

    /** The rows whose PC help says that the stream menu keeps a change for that app: a console's go to its settings, for every game (both consoles). */
    val upscalerHelp: Map<String, Int> get() = mapOf(
        "checkbox_sgsr" to R.string.ps_help_checkbox_sgsr,
        "list_sgsr_supersampling_level" to R.string.ps_help_list_sgsr_supersampling_level,
    )

    /**
     * Whether [key] has a row while a Kishi V3 Pro XL is connected ([sensa]): it plays the DualSense haptics as Sensa HD frames,
     * which the Rumble feel presets do not shape, so that row is left out; the strength stays.
     */
    fun shows(key: String, sensa: Boolean): Boolean = !(sensa && key == "list_rumble_feel")

    /** The codecs a PS5 ([ps5]) or a PS4 sends. */
    fun codecs(ps5: Boolean): Set<VideoCodec> = if (ps5) setOf(VideoCodec.HEVC, VideoCodec.H264) else setOf(VideoCodec.H264)

    /** The settings [values] as the console streams them: without [hevc] (a PS4, an XBOX) it sends H.264 without HDR whatever its file holds. */
    fun decoded(values: Map<String, *>, hevc: Boolean): Map<String, *> =
        if (hevc) values else values + mapOf("video_format" to "neverh265", "checkbox_enable_hdr" to false)

    /** What setting the internet play switch did: off, on with the kept sign-in, or a sign-in is needed first. */
    enum class InternetSwitch { OFF, ON, SIGN_IN }

    /**
     * The internet play switch set to [want] (owner, 2026-12-12: sign in once): off keeps the PSN sign-in ([turnOff]); on reuses the
     * kept one ([signedIn]; [turnOn] refreshes it when needed), and only without one, or when PSN refuses it, the sign-in opens.
     * Blocking ([turnOn] may ask PSN).
     */
    fun switchInternetPlay(want: Boolean, signedIn: Boolean, turnOn: () -> Boolean, turnOff: () -> Unit): InternetSwitch = when {
        !want -> { turnOff(); InternetSwitch.OFF }
        signedIn && turnOn() -> InternetSwitch.ON
        else -> InternetSwitch.SIGN_IN
    }

    /**
     * The panel text of a console row: the selected choice's text ([choiceHelp]; every choice of the rows in [help] has one, owner
     * 2026-12-01), else the setting's console description; rows without console wording use the PC help. The upscaler's rows keep the
     * notes of the PC's (dropped frames, Sharpen only).
     */
    fun details(res: ShellText, spec: SettingSpec, values: Map<String, *>, choices: List<SettingChoice>,
                budget: com.limelight.shell.settings.FrameBudgetHistory = com.limelight.shell.settings.FrameBudgetHistory.NONE,
                decoderNote: String? = null): String {
        if (spec.key !in help || spec.key in upscalerHelp) return SettingsHelp.details(res, spec, values, choices, budget, decoderNote) { anyChoiceHelp(res, spec.key, it) }
        val value = (values[spec.key] ?: spec.default)?.toString()
        val selected = choices.firstOrNull { it.value == value }
        val own = selected?.let { choiceHelp(res, spec.key, it.value) }
        return listOfNotNull(decoderNote, if (selected != null && own != null) "${selected.label}\n$own" else spec.description).joinToString("\n")
    }

    /** What the choice [value] of [key] does on a console: its console text (`ps_help_<key>_<value>`), else the PC's where that is true of both. */
    private fun choiceHelp(res: ShellText, key: String, value: String): String? {
        val name = "help_${key}_${com.limelight.shell.settings.slug(value)}"
        return com.limelight.shell.settings.lookup(res, "ps_$name") ?: com.limelight.shell.settings.lookup(res, name)
    }

    /** [choiceHelp], with the texts made for values the device added. */
    private fun anyChoiceHelp(res: ShellText, key: String, value: String): String = choiceHelp(res, key, value) ?: SettingsHelp.choice(res, key, value)

    /** What the search finds a console's row by: only the choices it offers ([allowed]), in the words the row shows. */
    fun searchTerms(res: ShellText, spec: SettingSpec, allowed: Map<String, Set<String>>): String {
        val offered = allowed[spec.key]?.let { values -> spec.copy(choices = spec.choices.filter { it.value in values }) } ?: spec
        return settingSearchTerms(res, offered) { anyChoiceHelp(res, spec.key, it) }
    }

    fun maxBitrate(unlocked: Boolean) = if (unlocked) PsPrefs.UNLOCKED_MAX_BITRATE_KBPS else PsPrefs.MAX_BITRATE_KBPS
    fun bitrate(current: Any?, most: Int) = ((current as? Number)?.toInt() ?: PsPrefs.MIN_BITRATE_KBPS).coerceIn(PsPrefs.MIN_BITRATE_KBPS, most)
    fun relockedBitrate(current: Int, unlocked: Boolean) =
        if (current > maxBitrate(unlocked)) maxBitrate(unlocked) else current
    fun meteredBitrate(current: Any?, most: Int = PsPrefs.MAX_BITRATE_KBPS) = ((current as? Number)?.toInt() ?: PsPrefs.METERED_BITRATE_DEFAULT_KBPS)
        .coerceIn(PsPrefs.MIN_BITRATE_KBPS, most)
    fun gyro(current: Any?, default: Int) = ((current as? Int) ?: default).coerceIn(PsPrefs.GYRO_AIM_MIN, PsPrefs.GYRO_AIM_MAX)
    fun <T> choiceIndex(options: List<T>, current: T) = options.indexOf(current).coerceAtLeast(0)
    fun nextChoice(index: Int, direction: Int, size: Int) = Math.floorMod(index + direction, size)
}
