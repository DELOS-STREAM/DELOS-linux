package com.limelight.shell.companion

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.limelight.R
import com.limelight.binding.input.geranos.GeranosPrefs
import com.limelight.binding.video.AmbientSettings
import com.limelight.preferences.PearlNet
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.preferences.UpscalerMode
import com.limelight.ps.PsPrefs
import com.limelight.shell.BitrateResult
import com.limelight.shell.MenuKey
import com.limelight.shell.MoreRow
import com.limelight.shell.StatsSize
import com.limelight.shell.StreamStats
import com.limelight.shell.bitrateStatusText
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.stringResource
import com.limelight.shell.setOverlay
import com.limelight.shell.settings.OscOpacity
import com.limelight.shell.settings.SettingKind
import com.limelight.shell.settings.SettingSpec
import com.limelight.shell.settings.SettingsCatalog
import com.limelight.shell.settings.SettingsHelp
import com.limelight.shell.settings.StreamMenuHelp
import com.limelight.shell.showsSupersamplingQuality
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.icon
import com.limelight.shell.ui.label
import com.limelight.shell.ui.px
import com.limelight.shell.ui.textResources
import com.limelight.shell.ui.tpx
import com.limelight.utils.RumblePreferences
import com.limelight.utils.RumblePresets
import java.util.Locale
import kotlin.math.roundToInt

/* The pages of the Controls. Each is one box with its heading and controls that fill it; every handler is the stream menu's own ([ControlsModel.run]). */

private val percent: (Int) -> String = { "$it %" } // l10n-ignore

@Composable
internal fun ControlSheetPage(sheet: ControlSheet, model: ControlsModel, stats: State<StreamStats?>, toaster: CompanionToaster, onBack: () -> Unit, onOpen: (ControlSheet) -> Unit) {
    when (sheet) {
        ControlSheet.OVERLAY -> OverlaySheet(model, stats, onBack)
        ControlSheet.BITRATE -> BitrateSheet(model, toaster, onBack)
        ControlSheet.UPSCALER -> UpscalerSheet(model, onBack)
        ControlSheet.FRAME_GEN -> FrameGenSheet(model, onBack)
        ControlSheet.BRIGHTNESS -> BrightnessSheet(model, onBack)
        ControlSheet.MORE -> MoreSheet(model, toaster, onBack, onOpen)
        ControlSheet.KEYS -> KeysSheet(model, onBack)
        ControlSheet.COMMANDS -> CommandsSheet(model, toaster, onBack)
        ControlSheet.MOUSE -> MouseSheet(model, onBack) { onOpen(ControlSheet.MAIN_TOUCH) }
        ControlSheet.MAIN_TOUCH -> MainTouchSheet(model, onBack)
        ControlSheet.ONSCREEN -> OnscreenSheet(model, onBack)
        ControlSheet.TOUCH_CONTROLS -> TouchControlsSheet(model, onBack)
        ControlSheet.PICTURE_FIT -> PictureFitSheet(model, onBack)
        ControlSheet.RUMBLE -> RumbleSheet(model, toaster, onBack)
        ControlSheet.GYRO_AIM -> GyroAimSheet(model, onBack)
        ControlSheet.GYRO_SMOOTHING -> GyroSmoothingSheet(model, onBack)
        ControlSheet.AMBIENT -> AmbientSheet(model, onBack)
    }
}

@Composable
private fun Sheet(title: Int, icon: String, onBack: () -> Unit, end: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    CompanionColumnBox(Modifier.fillMaxSize()) {
        CompanionHeading(stringResource(title), icon, onBack, end)
        content()
    }
}

/** A page of tiles, [columns] to a row or fewer where a label needs more room; [stacked]: the icon may stand over the label where the tiles are high. */
@Composable
private fun TileSheet(title: Int, icon: String, onBack: () -> Unit, tiles: List<Choice>, columns: Int, stacked: Boolean = true, empty: (@Composable ColumnScope.() -> Unit)? = null) {
    val labels = tiles.map { it.label }
    PagedSheet(stringResource(title), icon, onBack, tiles.size, { rememberTileColumns(labels, it, columns) }, TILE_ROW, empty = empty) { plan, range ->
        GridCells(plan, range) { index, modifier -> tiles.getOrNull(index)?.let { ChoiceTile(it, modifier, stacked) } }
    }
}

/** The least height of a tile with two lines of text beside its icon. */
private const val TILE_ROW = 112

// ---- The tiles' pages ----

@Composable
private fun OverlaySheet(model: ControlsModel, stats: State<StreamStats?>, onBack: () -> Unit) {
    val s = model.state
    val size = remember { HeldValue() }
    Sheet(R.string.stream_menu_tile_overlay, Symbols.OVERLAY, onBack) {
        ChoiceRow(OverlayMode.entries.map { mode ->
            val (icon, note) = when (mode) {
                OverlayMode.OFF -> Symbols.CLOSE to R.string.companion_controls_overlay_off_note
                OverlayMode.COMPACT -> Symbols.OVERLAY_COMPACT to R.string.companion_controls_overlay_compact_note
                OverlayMode.FULL -> Symbols.OVERLAY to R.string.companion_controls_overlay_full_note
            }
            Choice(stringResource(mode.label), icon, s.overlay == mode, note = stringResource(note)) {
                model.run { model.menu.setOverlay(mode != OverlayMode.OFF, mode == OverlayMode.COMPACT) }
            }
        }, Modifier.weight(1f))
        OverlayExample(s, stats, { size.value ?: s.overlaySize }, Modifier.height((if (tallPanel) 170 else 130).px))
        PageSlider(stringResource(R.string.stream_menu_row_size), s.overlaySize, StatsSize.MIN, StatsSize.MAX, StatsSize.STEP, percent, model.run, model.menu::setOverlaySize,
            enabled = s.overlay != OverlayMode.OFF, live = true, held = size)
    }
}

/** What the statistics say now and how large, on a piece of the black picture. */
@Composable
private fun OverlayExample(s: ControlsState, stats: State<StreamStats?>, size: () -> Int, modifier: Modifier) {
    val colors = LocalDelosColors.current
    CompanionBox(modifier.fillMaxWidth(), corner = 22, fill = Color.Black) {
        val place = Modifier.align(Alignment.CenterStart).padding(horizontal = 26.px)
        if (s.overlay == OverlayMode.OFF) {
            CompanionText(stringResource(R.string.companion_controls_overlay_example), 30, place, color = colors.text3, maxLines = 2)
            return@CompanionBox
        }
        val now = stats.value
        val readout = StatsReadout.of(now)
        val bitrate = "${s.bitrateMbps} Mbps" // l10n-ignore
        val text = if (s.overlay == OverlayMode.COMPACT) {
            val latency = now?.totalLatencyMs?.let { "${it.roundToInt()} ms" } ?: readout.network // l10n-ignore
            "${now?.let { String.format(Locale.US, "%.0f", it.fps) } ?: readout.fps} FPS \u00b7 $latency \u00b7 $bitrate" // l10n-ignore
        } else {
            "${readout.picture ?: "\u2013 FPS"}\n${stringResource(R.string.stream_stats_network)} ${readout.network} \u00b7 ${stringResource(R.string.stream_stats_decoding)} ${readout.decode} \u00b7 $bitrate" // l10n-ignore
        }
        Box(place.clip(RoundedCornerShape(10.px)).background(LocalCompanionFills.current.tile).padding(horizontal = 14.px, vertical = 6.px)) {
            CompanionText(text, 34 * size() / 100f, maxLines = 2, lineHeight = 1.35f)
        }
    }
}

@Composable
private fun BitrateSheet(model: ControlsModel, toaster: CompanionToaster, onBack: () -> Unit) {
    val s = model.state
    val menu = model.menu
    val res = textResources()
    val tall = tallPanel
    var requested by remember { mutableIntStateOf(s.bitrateMbps) }
    var max by remember { mutableIntStateOf(BitrateScale.start(s.bitrateMbps, s.recommendedMbps)) }
    // The host's answer comes later: both are observable in the menu
    val busy = menu.bitrateBusy
    val result = menu.bitrateResult
    val seen = remember { arrayOf(result) }
    LaunchedEffect(result) {
        if (result !== seen[0]) {
            if (result is BitrateResult.Failed) toaster.show(result.reason.text(res))
            model.refresh()
        }
        seen[0] = result
    }
    fun pick(mbps: Int) {
        requested = mbps
        max = maxOf(max, BitrateScale.start(mbps, null))
    }
    Sheet(R.string.stream_menu_tile_bitrate, Symbols.NETWORK_CHECK, onBack) {
        val presets: @Composable (Modifier) -> Unit = { m -> OptionRow(BitrateScale.PRESETS, requested, { "$it" }, ::pick, m, !busy, 37) }
        if (tall) Hero(Symbols.NETWORK_CHECK, { requested }, "Mbps", Modifier.weight(1f).fillMaxWidth()) // l10n-ignore
        else Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CompanionCanvas.GAP.px)) {
            Hero(null, { requested }, "Mbps", Modifier.width(470.px).fillMaxHeight(), small = true) // l10n-ignore
            presets(Modifier.weight(1f).fillMaxHeight())
        }
        CompanionSlider(requested.coerceAtLeast(BitrateScale.MIN), BitrateScale.MIN, max, BitrateScale.STEP, { requested = it }, enabled = !busy, onCommit = { max = BitrateScale.after(max, it) })
        if (tall) presets(Modifier.height(150.px))
        Row(Modifier.fillMaxWidth().height((if (tall) 140 else 126).px), horizontalArrangement = Arrangement.spacedBy(CompanionCanvas.GAP.px)) {
            s.recommendedMbps?.let { mbps ->
                RecommendedTile(mbps, s.recommendedWhy, !busy, Modifier.weight(1.3f).fillMaxHeight()) { pick(mbps) }
            }
            ApplyTile(bitrateStatusText(res, busy, result), !busy, Modifier.weight(1f).fillMaxHeight()) {
                model.run { menu.applyBitrate(requested * 1000) { pick((it / 1000).coerceAtLeast(1)) } }
            }
        }
    }
}

/** The bitrate the link can carry and why; a tap takes it over into the slider. */
@Composable
private fun RecommendedTile(mbps: Int, why: String?, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalDelosColors.current
    Row(
        modifier.companionPress(enabled, onClick = onClick).graphicsLayer { alpha = if (enabled) 1f else .4f }.clip(RoundedCornerShape(44.px))
            .background(LocalCompanionFills.current.tile).padding(horizontal = 28.px),
        horizontalArrangement = Arrangement.spacedBy(22.px), verticalAlignment = Alignment.CenterVertically,
    ) {
        Symbol(Symbols.RECOMMEND, 56.tpx, colors.accent2Text)
        Column(Modifier.weight(1f)) {
            CompanionText(stringResource(R.string.link_recommended_plain, mbps), 34, maxLines = 1)
            if (why != null) CompanionText(why, 26, color = colors.text2, weight = FontWeight.Normal, maxLines = 2, lineHeight = 1.15f)
        }
    }
}

/** Apply, with what the host answered under it. */
@Composable
private fun ApplyTile(status: String?, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalDelosColors.current
    Column(
        modifier.companionPress(enabled, onClick = onClick).clip(RoundedCornerShape(44.px)).background(colors.accent).padding(horizontal = 24.px),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CompanionText(stringResource(R.string.stream_menu_row_apply), 37, color = colors.onAccent)
        if (status != null) CompanionText(status, 26, color = colors.onAccent, maxLines = 2, align = TextAlign.Center, lineHeight = 1.12f)
    }
}

@Composable
private fun UpscalerSheet(model: ControlsModel, onBack: () -> Unit) {
    val s = model.state
    val menu = model.menu
    val pearl = s.upscalerMode == UpscalerMode.PEARL.index()
    // As on the stream menu: a DELOS Pearl this device is too slow for is not turned on here, but what runs can be turned off
    val blocked = !s.pearlFits
    Sheet(upscalerTitle(s), Symbols.DELOS_PEARL, onBack, end = {
        CompanionSwitch(s.upscalerOn, { model.run { menu.setUpscalingEnabled(it) } }, enabled = !s.upscalerStatus.isChanging && !(blocked && pearl && !s.upscalerOn))
    }) {
        ChoiceRow(listOf(
            Choice(stringResource(R.string.stream_menu_title_upscaler), Symbols.DELOS_PEARL, pearl, !(blocked && (pearl && !s.upscalerOn || !pearl && s.upscalerOn)),
                stringResource(R.string.companion_controls_pearl_note)) { model.run { menu.setUpscalingMode(UpscalerMode.PEARL.index()) } },
            Choice(stringResource(R.string.sgsr_quality_sharpen), Symbols.SHARPNESS, !pearl, note = stringResource(R.string.companion_controls_sharpen_note)) {
                model.run { menu.setUpscalingMode(UpscalerMode.SHARPEN_ONLY.index()) }
            },
        ), Modifier.weight(1f))
        Column {
            PageSlider(stringResource(R.string.stream_menu_row_sharpness), s.sharpness, 0, 100, 5, percent, model.run, menu::setUpscalingSharpness, live = true)
            s.upscalerNote?.let { PageNote(it, Modifier.padding(top = 24.px)) }
            // DELOS Pearl's own settings, in the note's place, come and go with its mode
            val reduced = LocalReducedMotion.current
            AnimatedVisibility(
                pearl && s.upscalerNote == null,
                enter = if (reduced) EnterTransition.None else expandVertically(tween(320, easing = CompanionEase)) + fadeIn(tween(320, easing = CompanionEase)),
                exit = if (reduced) ExitTransition.None else shrinkVertically(tween(240, easing = CompanionEase)) + fadeOut(tween(160, easing = CompanionEase)),
            ) { PearlOptions(model, Modifier.padding(top = 24.px).height((if (tallPanel) 140 else 120).px)) }
        }
    }
}

/** The supersampling quality where the stream can be supersampled, and the neural model; with one model there is nothing to choose, the tile only names it. */
@Composable
private fun PearlOptions(model: ControlsModel, modifier: Modifier) {
    val s = model.state
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CompanionCanvas.GAP.px)) {
        if (showsSupersamplingQuality(s.supersamplingPossible, UpscalerMode.PEARL.index())) {
            listOf("1.33\u00d7" to "1440p", "2\u00d7" to "2160p").forEachIndexed { i, (scale, size) -> // l10n-ignore
                OptionTile(scale, s.supersamplingLevel.coerceIn(1, 2) == i + 1, { model.run { model.menu.setSupersamplingLevel(i + 1) } }, Modifier.weight(1f).fillMaxHeight(), size = 37, detail = size)
            }
        }
        val nets = PearlNet.values()
        val net = PearlNet.fromIndex(s.pearlNet)
        OptionTile(net.label(), nets.size > 1, { if (nets.size > 1) model.run { model.menu.setPearlNet((net.index() + 1) % nets.size) } }, Modifier.weight(1f).fillMaxHeight(),
            size = 37, detail = stringResource(R.string.stream_menu_row_neural_model))
    }
}

@Composable
private fun FrameGenSheet(model: ControlsModel, onBack: () -> Unit) {
    val s = model.state
    val menu = model.menu
    val on = s.frameGen > 1
    val usable = s.tideBlocked == null || on
    val choice = (if (on) s.frameGen else s.frameGenChoice).coerceIn(2, 4)
    Sheet(R.string.stream_menu_tile_frame_gen, Symbols.DELOS_TIDE, onBack, end = {
        CompanionSwitch(on, { model.run { menu.setFrameGenMultiplier(if (it) menu.frameGenChoice else 1) } }, usable)
    }) {
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CompanionCanvas.GAP.px)) {
            for (n in 2..4) {
                val note = if (s.streamFps > 0) tideFps(s.streamFps, s.refreshHz, n).let { (from, to) -> stringResource(R.string.companion_controls_fps_note, from, to) } else null
                // While it is off the multiplier only picks what the switch turns on, as on the menu's page
                NumberTile("$n\u00d7", note, n == choice, usable, Modifier.weight(1f).fillMaxHeight()) { // l10n-ignore
                    model.run { if (on) menu.setFrameGenMultiplier(n) else menu.setFrameGenChoice(n) }
                }
            }
        }
        PageNote(s.tideBlocked ?: stringResource(R.string.companion_controls_tide_note))
    }
}

/** A multiplier as a tile (`.num`): the mark at the top, the large number and what it makes of the stream at the bottom. */
@Composable
private fun NumberTile(number: String, note: String?, on: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalDelosColors.current
    val fills = LocalCompanionFills.current
    val tall = tallPanel
    Box(
        modifier.companionPress(enabled, onClick = onClick).graphicsLayer { alpha = if (enabled) 1f else .4f }.clip(RoundedCornerShape(44.px)).background(if (on) fills.on else fills.tile)
            .padding(horizontal = 30.px, vertical = (if (tall) 28 else 20).px),
    ) {
        Symbol(Symbols.DELOS_TIDE, (if (tall) 68 else 56).tpx, if (on) colors.accentText else colors.accent2Text, Modifier.align(Alignment.TopStart), filled = on)
        Column(Modifier.align(Alignment.BottomStart), verticalArrangement = Arrangement.spacedBy((if (tall) 22 else 10).px)) {
            CompanionText(number, if (tall) 104 else 84, lineHeight = 1f, display = true)
            if (note != null) CompanionText(note, 29, color = if (on) fills.onText else colors.text2, weight = FontWeight.Normal, maxLines = if (tall) 2 else 1)
        }
    }
}

@Composable
private fun BrightnessSheet(model: ControlsModel, onBack: () -> Unit) {
    val value = model.state.brightness
    val held = remember { HeldValue() }
    val tall = tallPanel
    Sheet(R.string.stream_menu_tile_brightness, Symbols.BRIGHTNESS_MEDIUM, onBack) {
        Hero(Symbols.BRIGHTNESS_MEDIUM, { held.value ?: value }, "%", Modifier.weight(1f).fillMaxWidth(), small = !tall)
        PageSlider(null, value, 5, 100, 5, percent, model.run, model.menu::setBrightness, live = true, held = held)
        OptionRow(listOf(25, 50, 75, 100), value, percent, { model.run { model.menu.setBrightness(it) } }, Modifier.height((if (tall) 170 else 150).px), size = 37)
    }
}

// ---- More and its pages ----

@Composable
private fun MoreSheet(model: ControlsModel, toaster: CompanionToaster, onBack: () -> Unit, onOpen: (ControlSheet) -> Unit) {
    val s = model.state
    val menu = model.menu
    val tiles = s.more.map { item ->
        val label = stringResource(if (item == MoreItem.SYSTEM_KEYBOARD) menu.systemKeyboard.label else item.label)
        val on = when (item) {
            MoreItem.ZOOM -> s.zoom
            MoreItem.TOUCH_SENSITIVITY -> s.touchSensitivity
            MoreItem.ONSCREEN -> s.onscreen && !s.touchControlsOn
            MoreItem.TOUCH_CONTROLS -> s.touchControlsOn
            MoreItem.MICROPHONE -> s.microphone
            MoreItem.GYRO_AIM -> s.gyroAimAvailable
            MoreItem.AMBIENT -> s.ambient.enabled
            else -> false
        }
        Choice(label, item.icon, on) {
            fun send(command: () -> Unit) { model.run(command); toaster.show(label) }
            when (item) {
                MoreItem.TASK_MANAGER -> send(menu::sendTaskManager)
                MoreItem.SEND_CLIPBOARD -> send(menu::sendClipboard)
                MoreItem.GET_CLIPBOARD -> send(menu::getClipboard)
                MoreItem.SYSTEM_KEYBOARD -> model.run(menu::toggleSystemKeyboard)
                MoreItem.ZOOM -> model.run(menu::toggleZoom)
                MoreItem.TOUCH_SENSITIVITY -> model.run(menu::toggleTouchSensitivity)
                MoreItem.MICROPHONE -> model.run { menu.setMicrophoneMuted(!menu.microphoneMuted) }
                else -> item.sheet?.let(onOpen)
            }
        }
    }
    TileSheet(R.string.stream_menu_title_more, Symbols.MORE_HORIZ, onBack, tiles, columns = if (tiles.size <= 6) 2 else 3, stacked = false)
}

@Composable
private fun KeysSheet(model: ControlsModel, onBack: () -> Unit) {
    val keys = remember(model) { model.menu.specialKeys }
    TileSheet(R.string.stream_menu_title_keys, Symbols.KEYBOARD_COMMAND_KEY, onBack, keys.mapIndexed { i, label -> Choice(label, keyIcon(label), false) { model.run { model.menu.sendSpecialKey(i) } } }, columns = 3)
}

/** The picture of a well-known key combination; the others get the key. */
private fun keyIcon(label: String): String = when (label.replace(" ", "").lowercase(Locale.ROOT)) {
    "esc" -> Symbols.CLOSE
    "alt+tab" -> Symbols.REFRESH
    "alt+f4" -> Symbols.POWER_SETTINGS_NEW
    "win" -> Symbols.DESKTOP_WINDOWS
    "win+d" -> Symbols.DESKTOP_APP
    "win+g" -> Symbols.SETTINGS
    "f11" -> Symbols.FULLSCREEN
    "alt+enter" -> Symbols.ZOOM_IN
    "printscreen" -> Symbols.STREAM_SCREENSHOT
    else -> Symbols.KEYBOARD_COMMAND_KEY
}

@Composable
private fun CommandsSheet(model: ControlsModel, toaster: CompanionToaster, onBack: () -> Unit) {
    val tiles = model.state.commands.mapIndexed { i, label -> Choice(label, Symbols.TERMINAL, false) { model.run { model.menu.runServerCommand(i) }; toaster.show(label) } }
    TileSheet(R.string.stream_menu_row_commands, Symbols.TERMINAL, onBack, tiles, columns = 2, empty = {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            CompanionText(stringResource(R.string.stream_menu_no_commands), 38, Modifier.padding(horizontal = 60.px), color = LocalDelosColors.current.text2, weight = FontWeight.Normal, maxLines = 5, align = TextAlign.Center, lineHeight = 1.42f)
        }
    })
}

/** The companion's own touchpad ([CompanionTouchSettings]) and the way to what a touch of the main display does. */
@Composable
private fun MouseSheet(model: ControlsModel, onBack: () -> Unit, onMainTouch: () -> Unit) {
    val (touch, save) = rememberCompanionTouchSettings()
    val tall = tallPanel
    Sheet(R.string.companion_controls_mouse, Symbols.MOUSE, onBack) {
        PageSlider(stringResource(R.string.companion_controls_pointer_speed), touch.speed, CompanionTouchSettings.SPEED_MIN, CompanionTouchSettings.SPEED_MAX, 10, percent, { it() }, { save(touch.copy(speed = it)) })
        val glide = stringResource(R.string.companion_controls_glide)
        val labels = listOf(R.string.common_off, R.string.companion_controls_glide_short, R.string.companion_controls_glide_medium, R.string.companion_controls_glide_long).map { stringResource(it) }
        val options: @Composable (Modifier) -> Unit = { m -> OptionRow(TouchGlide.entries, touch.glide, { labels[it.ordinal] }, { save(touch.copy(glide = it)) }, m) }
        if (tall) Column(verticalArrangement = Arrangement.spacedBy(14.px)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.px), verticalAlignment = Alignment.CenterVertically) {
                CompanionText(glide, 36)
                CompanionText(stringResource(R.string.companion_controls_glide_note), 28, Modifier.weight(1f), color = LocalDelosColors.current.text3, align = TextAlign.End)
            }
            options(Modifier.height(112.px))
        } else ControlLine(glide, Modifier.height(112.px)) { options(Modifier.weight(1f).fillMaxHeight()) }
        val tiles = buildList {
            add(Choice(stringResource(R.string.companion_controls_haptics), Symbols.VIBRATION, touch.haptics) { save(touch.copy(haptics = !touch.haptics)) })
            add(Choice(stringResource(R.string.companion_controls_tap), Symbols.TOUCH_APP, touch.tapClicks) { save(touch.copy(tapClicks = !touch.tapClicks)) })
            add(Choice(stringResource(R.string.companion_controls_natural), Symbols.ANALOG_SCROLL, touch.naturalScroll) { save(touch.copy(naturalScroll = !touch.naturalScroll)) })
            if (model.state.mouseModeAllowed) add(Choice(stringResource(R.string.companion_controls_main_touch), Symbols.CURSOR, false, onClick = onMainTouch))
        }
        CompanionGrid(tiles, 2, Modifier.weight(1f)) { choice, _ -> ChoiceTile(choice, Modifier.weight(1f).fillMaxHeight(), stacked = false) }
    }
}

/** The stream menu's Mouse mode page: what a touch of the main display does, and the local cursor. */
@Composable
private fun MainTouchSheet(model: ControlsModel, onBack: () -> Unit) {
    val s = model.state
    val modes = remember(model) { model.menu.mouseModes() }
    val tiles = modes.map { mode -> Choice(mode.label, Symbols.TOUCH_APP, mode.value == s.mouseMode.toString()) { model.run { model.menu.setMouseMode(mode.value.toInt()) } } } +
        Choice(stringResource(R.string.stream_menu_row_local_cursor), Symbols.CURSOR, s.localCursor, state = stringResource(if (s.localCursor) R.string.common_on else R.string.common_off)) {
            model.run(model.menu::toggleLocalMouseCursor)
        }
    TileSheet(R.string.companion_controls_main_touch, Symbols.TOUCH_APP, onBack, tiles, columns = 2, stacked = false)
}

@Composable
private fun OnscreenSheet(model: ControlsModel, onBack: () -> Unit) {
    val s = model.state
    Sheet(R.string.stream_menu_row_onscreen_controls, Symbols.JOYSTICK, onBack) {
        ChoiceRow(listOf(false, true).map { on ->
            Choice(stringResource(if (on) R.string.common_on else R.string.common_off), if (on) Symbols.JOYSTICK else Symbols.CLOSE, s.onscreen == on) {
                if (model.menu.onscreenControlsOn != on) model.run(model.menu::toggleOnscreenControls)
            }
        }, Modifier.weight(1f))
        PageSlider(stringResource(R.string.title_seekbar_geranos_opacity), s.onscreenOpacity, OscOpacity.MIN, OscOpacity.MAX, OscOpacity.STEP, percent, model.run, model.menu::setOscOpacity)
    }
}

/** DELOS Geranos: the rows of its page in the stream menu, one control to a line, its switches last. */
@Composable
private fun TouchControlsSheet(model: ControlsModel, onBack: () -> Unit) {
    val res = textResources()
    val context = LocalContext.current
    val specs = remember(res) { SettingsCatalog(context).all.filter { it.key in GeranosPrefs.KEYS }.associateBy { it.key } }
    val values = model.state.touchControls
    val lines = touchControlLines(GeranosPrefs.rows(values), specs)
    fun set(key: String, value: Any) = model.run { model.menu.setTouchControl(key, value) }
    PagedSheet(
        stringResource(R.string.stream_menu_tile_touch), Symbols.DELOS_GERANOS, onBack, lines.size, { 1 }, LINE_HEIGHT, gap = 24, fixed = true,
        end = { CompanionSwitch(model.state.touchControlsOn, { set(GeranosPrefs.ENABLED, it) }) },
        empty = {
            Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 60.px), verticalArrangement = Arrangement.spacedBy(30.px, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
                Symbol(Symbols.DELOS_GERANOS, 150.tpx, LocalDelosColors.current.accentText)
                CompanionText(StreamMenuHelp.description(res, MenuKey.TOUCH), 38, color = LocalDelosColors.current.text2, weight = FontWeight.Normal, maxLines = 5, align = TextAlign.Center, lineHeight = 1.42f)
            }
        },
    ) { _, range ->
        for (index in range) {
            val line = lines.getOrNull(index) ?: continue
            val spec = line.first()
            val current = values.getValue(spec.key)
            when (spec.kind) {
                SettingKind.TOGGLE -> ChoiceRow(line.map { toggle -> Choice(toggle.label, toggle.icon, values[toggle.key] == true) { set(toggle.key, values[toggle.key] != true) } }, Modifier.height(LINE_HEIGHT.px))
                SettingKind.SLIDER -> PageSlider(spec.label, current as Int, spec.min, spec.max, spec.step, { if (spec.unit == "%") percent(it) else "$it${spec.unit}" }, { it() }, { set(spec.key, it) }, beside = true)
                else -> ControlLine(spec.label) {
                    OptionRow(spec.choices, spec.choices.firstOrNull { it.value == current }, { it?.label.orEmpty() }, { choice -> choice?.let { set(spec.key, it.value) } }, Modifier.weight(1f).fillMaxHeight(), size = 28)
                }
            }
        }
    }
}

/** The [rows] (setting keys) as lines of the page: the main switch is in the heading, the other switches come last, two to a line. */
private fun touchControlLines(rows: List<String>, specs: Map<String, SettingSpec>): List<List<SettingSpec>> {
    val (toggles, controls) = rows.filter { it != GeranosPrefs.ENABLED }.map { specs.getValue(it) }.partition { it.kind == SettingKind.TOGGLE }
    return controls.map { listOf(it) } + toggles.chunked(2)
}

@Composable
private fun PictureFitSheet(model: ControlsModel, onBack: () -> Unit) {
    val fit = model.state.pictureFit
    val res = textResources()
    Sheet(R.string.title_video_scale_mode, Symbols.SCALE_MODE, onBack) {
        ChoiceRow(PreferenceConfiguration.ScaleMode.values().map { mode ->
            val (label, icon) = when (mode) {
                PreferenceConfiguration.ScaleMode.FIT -> R.string.video_scale_mode_fit to Symbols.FIT_SCREEN
                PreferenceConfiguration.ScaleMode.FILL -> R.string.video_scale_mode_fill to Symbols.FULLSCREEN
                PreferenceConfiguration.ScaleMode.STRETCH -> R.string.video_scale_mode_stretch to Symbols.WIDTH
            }
            Choice(stringResource(label), icon, fit == mode) { model.run { model.menu.setVideoScaleMode(mode) } }
        }, Modifier.weight(1f))
        PageNote(SettingsHelp.choice(res, MoreRow.VIDEO_SCALE_MODE, fit.name.lowercase(Locale.ROOT)))
    }
}

@Composable
private fun RumbleSheet(model: ControlsModel, toaster: CompanionToaster, onBack: () -> Unit) {
    val s = model.state
    val menu = model.menu
    val res = textResources()
    val strength = remember { HeldValue() }
    Sheet(R.string.companion_controls_rumble, Symbols.VIBRATION, onBack) {
        if (s.rumblePresets) SharedRows(RumblePresets.values().toList(), Modifier.weight(1f)) { preset, modifier ->
            val problem = menu.rumbleHasProblem(preset)
            ChoiceTile(Choice(preset.label(res), preset.icon(), preset == s.rumble, state = if (problem) stringResource(R.string.stream_menu_rumble_problem_word) else null) {
                model.run { menu.selectRumblePreset(preset) }
                menu.rumbleProblemText(res, preset)?.let(toaster::show)
            }, modifier)
        } else Hero(Symbols.VIBRATION, { strength.value ?: s.rumbleStrength }, "%", Modifier.weight(1f).fillMaxWidth(), small = !tallPanel)
        PageSlider(stringResource(R.string.title_controller_rumble_intensity), s.rumbleStrength, 0, RumblePreferences.INTENSITY_MAX, 5, percent, model.run, menu::setControllerRumbleIntensity, held = strength)
    }
}

@Composable
private fun GyroAimSheet(model: ControlsModel, onBack: () -> Unit) {
    val s = model.state
    val menu = model.menu
    Sheet(R.string.ps_settings_gyro_aim_title, Symbols.GYRO_AIM, onBack) {
        ChoiceRow(listOf(
            Triple("off", R.string.ps_settings_gyro_aim_off, Symbols.CLOSE), Triple("aim", com.limelight.shell.gyroAimHeldLabel(menu.side), Symbols.PAD_DUALSENSE_L2),
            Triple("always", R.string.ps_settings_gyro_aim_always, Symbols.GYRO_AIM),
        ).map { (mode, label, icon) -> Choice(stringResource(label), icon, s.gyroAim == mode) { model.run { menu.setGyroAimMode(mode) } } }, Modifier.weight(1f))
        PageSlider(stringResource(R.string.companion_controls_gyro_sideways), s.gyroAimH, PsPrefs.GYRO_AIM_MIN, PsPrefs.GYRO_AIM_MAX, PsPrefs.GYRO_AIM_STEP, percent, model.run,
            { menu.setGyroAimSensitivity(true, it) }, enabled = s.gyroAimAvailable)
        PageSlider(stringResource(R.string.companion_controls_gyro_up_down), s.gyroAimV, PsPrefs.GYRO_AIM_MIN, PsPrefs.GYRO_AIM_MAX, PsPrefs.GYRO_AIM_STEP, percent, model.run,
            { menu.setGyroAimSensitivity(false, it) }, enabled = s.gyroAimAvailable)
    }
}

@Composable
private fun GyroSmoothingSheet(model: ControlsModel, onBack: () -> Unit) {
    val s = model.state
    val held = remember { HeldValue() }
    Sheet(R.string.stream_menu_row_gyro_smoothing, Symbols.SMOOTHING, onBack) {
        Hero(Symbols.SMOOTHING, { held.value ?: s.gyroSmoothing }, "%", Modifier.weight(1f).fillMaxWidth().graphicsLayer { alpha = if (s.gyroSmoothingEnabled) 1f else .4f }, small = !tallPanel)
        PageSlider(null, s.gyroSmoothing, 0, 100, 5, percent, model.run, model.menu::setGyroSmoothing, enabled = s.gyroSmoothingEnabled, held = held)
        PageNote(s.gyroSmoothingHelp)
    }
}

@Composable
private fun AmbientSheet(model: ControlsModel, onBack: () -> Unit) {
    val ambient = model.state.ambient
    val menu = model.menu
    fun change(edit: (AmbientSettings) -> AmbientSettings) = model.run { menu.setAmbient(edit(menu.ambient)) }
    Sheet(R.string.title_ambient_mode, Symbols.SCREEN_SHARE, onBack, end = { CompanionSwitch(ambient.enabled, { on -> change { it.copy(enabled = on) } }) }) {
        ChoiceRow(listOf(
            Choice(stringResource(R.string.ambient_style_blur), Symbols.BLUR_ON, ambient.style == AmbientSettings.Style.BLUR, ambient.enabled) { change { it.copy(style = AmbientSettings.Style.BLUR) } },
            Choice(stringResource(R.string.ambient_style_glow), Symbols.SPARKLE, ambient.style == AmbientSettings.Style.GLOW, ambient.enabled) { change { it.copy(style = AmbientSettings.Style.GLOW) } },
            Choice(stringResource(R.string.title_ambient_remove_letterbox), Symbols.ASPECT_RATIO, ambient.removeLetterbox, ambient.enabled) { change { it.copy(removeLetterbox = !it.removeLetterbox) } },
        ), Modifier.weight(1f))
        PageSlider(stringResource(R.string.title_ambient_opacity), ambient.opacity, AmbientSettings.OPACITY_MIN, AmbientSettings.OPACITY_MAX, AmbientSettings.STEP, percent, model.run,
            { menu.setAmbient(menu.ambient.copy(opacity = it)) }, enabled = ambient.enabled, live = true)
        PageSlider(stringResource(R.string.title_ambient_blur), ambient.blur, AmbientSettings.BLUR_MIN, AmbientSettings.BLUR_MAX, AmbientSettings.STEP, { "$it px" }, model.run, // l10n-ignore
            { menu.setAmbient(menu.ambient.copy(blur = it)) }, enabled = ambient.enabled, live = true)
    }
}
