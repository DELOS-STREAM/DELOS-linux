package com.limelight.shell.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.em
import com.limelight.R
import com.limelight.shell.LocalShell
import com.limelight.shell.Screen
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.ShellText
import com.limelight.shell.platform.platformDeviceDetails
import com.limelight.shell.settings.DeviceDetails
import com.limelight.shell.ui.Compact
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.InitialFocus
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.PillButton
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.Unbounded
import com.limelight.shell.ui.glass
import com.limelight.shell.ui.px
import com.limelight.shell.ui.popEntrance
import com.limelight.shell.ui.staggerEntrance
import com.limelight.shell.ui.textResources
import com.limelight.shell.ui.tpx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.PILL_HEIGHT
import com.limelight.shell.ui.contentAreaPadding

/** The device's facts ([platformDeviceDetails]), read once off the main thread (a GL context the first time and a few files); null while reading. */
@Composable
internal fun rememberDeviceDetails(): DeviceDetails? {
    val context = LocalContext.current
    val details by produceState<DeviceDetails?>(null, context) {
        value = withContext(Dispatchers.Default) { runCatching { platformDeviceDetails(context) }.getOrNull() }
    }
    return details
}

/** The words of the values in the player's language. */
private fun units(res: ShellText) = DeviceDetails.Units(
    cores = { res.getQuantityString(R.plurals.device_details_cores, it, it) },
    gigabytes = { res.getString(R.string.device_details_gigabytes, it) },
    hertz = { res.getString(R.string.device_details_hertz, it) },
    hdr = res.getString(R.string.device_benchmark_hdr_short),
)

private fun DeviceDetails.Row.label(): Int = when (this) {
    DeviceDetails.Row.DEVICE -> R.string.device_details_device
    DeviceDetails.Row.PLATFORM -> R.string.device_details_platform
    DeviceDetails.Row.PROCESSOR -> R.string.device_details_processor
    DeviceDetails.Row.GRAPHICS_CHIP -> R.string.device_details_graphics_chip
    DeviceDetails.Row.GRAPHICS_DRIVER -> R.string.device_details_graphics_driver
    DeviceDetails.Row.DISPLAY -> R.string.device_details_display
    DeviceDetails.Row.MEMORY -> R.string.device_details_memory
}

/** The prototype's icons: a device, a stack, a chip, an image, a terminal, a monitor and a database (the existing glyphs of these code points). */
private fun DeviceDetails.Row.icon(): String = when (this) {
    DeviceDetails.Row.DEVICE -> Symbols.DEVICE_MODEL
    DeviceDetails.Row.PLATFORM -> Symbols.UPSCALER_MODE
    DeviceDetails.Row.PROCESSOR -> Symbols.MEMORY
    DeviceDetails.Row.GRAPHICS_CHIP -> Symbols.IMAGE
    DeviceDetails.Row.GRAPHICS_DRIVER -> Symbols.TERMINAL
    DeviceDetails.Row.DISPLAY -> Symbols.MONITOR
    DeviceDetails.Row.MEMORY -> Symbols.PROVIDER_IGDB
}

/** The label column and the value column of the table, as in the prototype; the values narrower on a compact stage. */
private const val LABEL_COLUMN = 320f
private const val VALUE_COLUMN = 620f

/** The rows of [details] in the benchmark result's glass table: icon and label in text2, the value beside them. */
@Composable
internal fun DeviceDetailsTable(details: DeviceDetails, modifier: Modifier = Modifier) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val res = textResources()
    val rows = remember(details, res) { details.rows(units(res)) }
    val value = minOf(VALUE_COLUMN, stage.stageWidth - 2f * Compact.SIDE - 80f - LABEL_COLUMN)
    val shape = RoundedCornerShape(34.px)
    Column(modifier.clip(shape).glass(colors.surface).border(1.px, colors.line, shape).padding(horizontal = 40.px, vertical = 8.px)) {
        rows.forEachIndexed { index, (row, text) ->
            if (index > 0) Box(Modifier.width((LABEL_COLUMN + value).px).height(1.px).background(colors.line))
            Row(Modifier.heightIn(min = 74.px).padding(vertical = 8.px), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.width(LABEL_COLUMN.px), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.px)) {
                    Symbol(row.icon(), 28.tpx, colors.accent2)
                    BasicText(res.getString(row.label()), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 22.tpx))
                }
                BasicText(text, Modifier.width(value.px), style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.Medium, fontSize = 25.tpx),
                    maxLines = 2)
            }
        }
    }
}

/** The parts rise in one after another, 80 ms apart, like the benchmark result. */
private const val ENTRANCE_STEP = 80

/**
 * The device page (owner, 2026-12-14, prototype F2): [title], [note], the table of [details] (it appears once read) and OK, centred. The
 * device benchmark's second slide and Settings → About → Device details show it alike; [first] is the entrance index of the title.
 */
@Composable
internal fun DeviceDetailsPage(title: String, note: String, details: DeviceDetails?, onOk: () -> Unit, first: Int = 0, fill: Boolean = false) {
    val colors = LocalDelosColors.current
    val res = textResources()
    val focus = remember { FocusRequester() }
    InitialFocus(focus)
    // [fill]: the heading, the table and OK spread over the whole height (the benchmark's device slide, as tall as its result slide)
    Column(if (fill) Modifier.fillMaxSize() else Modifier, horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = if (fill) Arrangement.SpaceBetween else Arrangement.Top) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            BasicText(title, Modifier.staggerEntrance(first, baseDelay = 0, step = ENTRANCE_STEP),
                style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 56.tpx, letterSpacing = (-.01).em, textAlign = TextAlign.Center))
            BasicText(note, Modifier.padding(top = 10.px).staggerEntrance(first + 1, baseDelay = 0, step = ENTRANCE_STEP),
                style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 24.tpx, textAlign = TextAlign.Center))
        }
        if (details != null) DeviceDetailsTable(details, Modifier.padding(top = 30.px).staggerEntrance(first + 2, baseDelay = 0, step = ENTRANCE_STEP))
        PillButton(res.getString(R.string.device_details_ok), Symbols.CHECK, onOk,
            Modifier.padding(top = 36.px).popEntrance(first + 3, baseDelay = 0, step = ENTRANCE_STEP).focusRequester(focus), primary = true)
    }
}

/** Settings → About → Device details: the device page alone; OK and B go back to its row in Settings. */
@Composable
fun DeviceDetailsScreen() {
    val shell = LocalShell.current
    val res = textResources()
    val details = rememberDeviceDetails()
    // Centred in the content area (L1–L3), the OK button's focus ring counted
    Box(Modifier.fillMaxSize().contentAreaPadding(reach = FocusSpacing.PILL.reach(PILL_HEIGHT)), contentAlignment = Alignment.Center) {
        DeviceDetailsPage(res.getString(R.string.device_details_title), res.getString(R.string.device_details_note), details,
            onOk = { shell.navigate(Screen.DeviceDetails.back) })
    }
}
