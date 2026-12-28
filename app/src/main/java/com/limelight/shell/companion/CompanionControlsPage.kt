package com.limelight.shell.companion

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.limelight.shell.BarItem
import com.limelight.shell.icon
import com.limelight.shell.quitLabel
import com.limelight.R
import com.limelight.shell.StreamMenuHost
import com.limelight.shell.StreamStats
import com.limelight.shell.pillText
import com.limelight.shell.platform.ShellText
import com.limelight.shell.platform.stringResource
import com.limelight.shell.turnOffWhatDoesNotFit
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.textResources
import kotlinx.coroutines.delay

/** The stream menu's tiles and their pages ([startSheet]: a debug preview's); [again] counts the taps on the open tab, which lead back to the tiles. */
@Composable
internal fun ControlsPage(state: CompanionState.Stream, startSheet: String?, again: Int) {
    val menu = state.commands?.menu
    if (menu == null) {
        CompanionMessage(stringResource(R.string.companion_menu_unavailable), null, Modifier.fillMaxSize(), icon = Symbols.GRID_VIEW)
        return
    }
    // The statistics come twice a second: only the Overlay page's example reads them
    ControlsPages(menu, rememberUpdatedState(state.stats), startSheet, again)
}

/** What the pages read of the menu ([state]) and how they command it ([run]: the menu's own handler, then a new reading). */
@Stable
internal class ControlsModel(val menu: StreamMenuHost, private val res: ShellText) {
    var state by mutableStateOf(ControlsState.read(menu, res))
        private set

    fun refresh() {
        menu.turnOffWhatDoesNotFit(menu.gpuVerdict)
        state = ControlsState.read(menu, res)
    }

    val run: (() -> Unit) -> Unit = { command -> command(); refresh() }
}

@Composable
private fun ControlsPages(menu: StreamMenuHost, stats: State<StreamStats?>, startSheet: String?, again: Int) {
    val res = textResources()
    val model = remember(menu, res) { ControlsModel(menu, res) }
    LaunchedEffect(model) {
        while (true) {
            // The upscaler's stage is rebuilt in a moment, and its switch waits for it
            delay(if (model.state.upscalerStatus.isChanging) 250 else 1000)
            model.refresh()
        }
    }
    var sheet by remember { mutableStateOf(ControlSheet.named(startSheet)) }
    val seenTaps = remember { intArrayOf(again) }
    LaunchedEffect(again) {
        if (again != seenTaps[0]) sheet = null
        seenTaps[0] = again
    }
    val toaster = remember { CompanionToaster() }
    Box(Modifier.fillMaxSize()) {
        CompanionPages(sheet, Modifier.fillMaxSize()) { page ->
            if (page == null) ControlTiles(model, toaster) { sheet = it }
            else ControlSheetPage(page, model, stats, toaster, onBack = { sheet = page.parent }, onOpen = { sheet = it })
        }
        CompanionToast(toaster)
    }
}

@Composable
private fun ControlTiles(model: ControlsModel, toaster: CompanionToaster, onOpen: (ControlSheet) -> Unit) {
    SharedRows(model.state.tiles, Modifier.fillMaxSize()) { tile, modifier -> ControlTileButton(tile, model, toaster, onOpen, modifier) }
}

@Composable
private fun ControlTileButton(tile: ControlTile, model: ControlsModel, toaster: CompanionToaster, onOpen: (ControlSheet) -> Unit, modifier: Modifier) {
    val s = model.state
    val menu = model.menu
    val res = textResources()
    val off = stringResource(R.string.common_off)

    @Composable
    fun Tile(label: Int, icon: String, state: String? = null, on: Boolean = false, onClick: () -> Unit) =
        CompanionTileButton(stringResource(label), icon, onClick, modifier, state = state, on = on)
    when (tile) {
        ControlTile.OVERLAY -> Tile(R.string.stream_menu_tile_overlay, Symbols.OVERLAY, stringResource(s.overlay.label), s.overlay != OverlayMode.OFF) { onOpen(ControlSheet.OVERLAY) }
        ControlTile.BITRATE -> Tile(R.string.stream_menu_tile_bitrate, Symbols.NETWORK_CHECK, "${s.bitrateMbps} Mbps") { onOpen(ControlSheet.BITRATE) } // l10n-ignore
        ControlTile.UPSCALER -> Tile(upscalerTitle(s), Symbols.DELOS_PEARL, s.upscalerStatus.pillText(res), s.upscalerOn) { onOpen(ControlSheet.UPSCALER) }
        ControlTile.FRAME_GEN -> Tile(R.string.stream_menu_tile_frame_gen, Symbols.DELOS_TIDE, if (s.frameGen > 1) "${s.frameGen}\u00d7" else off, s.frameGen > 1) { onOpen(ControlSheet.FRAME_GEN) } // l10n-ignore
        ControlTile.BRIGHTNESS -> Tile(R.string.stream_menu_tile_brightness, Symbols.BRIGHTNESS_MEDIUM, "${s.brightness} %") { onOpen(ControlSheet.BRIGHTNESS) } // l10n-ignore
        ControlTile.SCREENSHOT -> {
            val saved = stringResource(R.string.companion_controls_shot_saved)
            val failed = stringResource(R.string.stream_screenshot_failed)
            Tile(R.string.stream_menu_screenshot, Symbols.STREAM_SCREENSHOT) { menu.takeScreenshot({ _, _ -> }) { toaster.show(if (it) saved else failed) } }
        }
        ControlTile.MORE -> Tile(R.string.stream_menu_tile_more, Symbols.MORE_HORIZ) { onOpen(ControlSheet.MORE) }
        ControlTile.CREATE -> Tile(R.string.companion_touch_create, Symbols.PAD_DUALSENSE_CREATE) { menu.pressCreateButton() }
        ControlTile.XBOX_BUTTON -> Tile(R.string.xbox_button, Symbols.XBOX_MARK) { menu.pressXboxButton() }
        ControlTile.DISCONNECT -> Tile(R.string.stream_menu_tile_disconnect, Symbols.LOGOUT) { menu.leave(quit = false) }
        ControlTile.QUIT ->
            Tile(quitLabel(menu.side, menu.leavingQuits), BarItem.QUIT.icon(menu.console && !menu.leavingQuits)) { menu.leave(quit = true) }
    }
}

/** The upscaler is named after what it does with this stream, as on the stream menu. */
internal fun upscalerTitle(s: ControlsState): Int = if (s.supersampling) R.string.stream_menu_tile_supersampling else R.string.stream_menu_tile_upscaler

internal val OverlayMode.label: Int
    get() = when (this) {
        OverlayMode.OFF -> R.string.common_off
        OverlayMode.COMPACT -> R.string.stream_menu_overlay_compact
        OverlayMode.FULL -> R.string.stream_menu_overlay_full
    }
