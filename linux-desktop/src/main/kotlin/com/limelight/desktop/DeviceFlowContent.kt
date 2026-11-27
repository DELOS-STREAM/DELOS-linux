// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import com.limelight.desktop.discovery.LinuxDiscoveredHost
import com.limelight.shell.ui.*

/** DELOS shell-style desktop adapter for the original device → pairing → library flow. */
@Composable
fun DevicesDesktopContent(
    hosts: List<LinuxDiscoveredHost>, error: String?, onRefresh: () -> Unit,
    onSelect: (LinuxDiscoveredHost) -> Unit, onBack: () -> Unit,
) {
    val colors = LocalDelosColors.current
    CenterColumn(gap = 14f) {
        FlowHeading("FIND A PC", "GameStream hosts discovered on this network")
        when {
            error != null -> FlowMessage("Discovery could not start: $error")
            hosts.isEmpty() -> FlowMessage("Searching for GameStream PCs…\n\nNo host is currently visible. This screen uses the live local-network discovery adapter.")
        }
        hosts.forEachIndexed { index, host ->
            Column(Modifier.fillMaxWidth(.76f), horizontalAlignment = Alignment.CenterHorizontally) {
                PillButton(host.name, Symbols.DESKTOP_WINDOWS, { onSelect(host) }, Modifier.fillMaxWidth(), primary = false, initialFocus = index == 0)
                BasicText("${host.addresses.joinToString(" · ")}  ·  ${host.port}", Modifier.padding(top = 3.px), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 14.tpx))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.px)) {
            PillButton("Search again", Symbols.REFRESH, onRefresh, primary = true, initialFocus = hosts.isEmpty())
            PillButton("Back", Symbols.ARROW_BACK, onBack)
        }
        FlowFootnote("A discovered host is not yet paired. No host credentials or connection are assumed.")
    }
}

@Composable
fun HostDesktopContent(host: LinuxDiscoveredHost, onPair: () -> Unit, onApps: () -> Unit, onBack: () -> Unit) {
    val colors = LocalDelosColors.current
    CenterColumn(gap = 18f) {
        FlowHeading("PC SELECTED", host.name)
        FlowMessage("${host.addresses.joinToString(" · ")}  ·  GameStream port ${host.port}")
        Row(horizontalArrangement = Arrangement.spacedBy(16.px)) {
            PillButton("Pair with PIN", Symbols.DIALPAD, onPair, primary = true, initialFocus = true)
            PillButton("View apps", Symbols.DESKTOP_APP, onApps)
            PillButton("Back", Symbols.ARROW_BACK, onBack)
        }
        FlowFootnote("Pairing and app-list protocol requests are not connected yet.")
    }
}

@Composable
fun PairDesktopContent(host: LinuxDiscoveredHost, pin: String, onPinChange: (String) -> Unit, onBack: () -> Unit) {
    val colors = LocalDelosColors.current
    val pinFocus = remember { FocusRequester() }
    LaunchedEffect(host.key) { androidx.compose.runtime.withFrameNanos { }; pinFocus.requestFocus() }
    CenterColumn(gap = 18f) {
        FlowHeading("PAIR WITH PC", host.name)
        FlowMessage("Enter the PIN shown by the host when pairing is implemented.")
        BasicTextField(
            value = pin, onValueChange = { onPinChange(it.filter(Char::isDigit).take(4)) },
            singleLine = true, modifier = Modifier.focusRequester(pinFocus).width(260.px).clip(RoundedCornerShape(18.px))
                .background(colors.surface.copy(alpha = .86f)).border(1.px, colors.line, RoundedCornerShape(18.px)).padding(20.px),
            textStyle = TextStyle(color = colors.text, fontFamily = Unbounded, fontSize = 30.tpx, fontWeight = FontWeight.SemiBold),
            decorationBox = { inner -> Box(contentAlignment = Alignment.Center) { if (pin.isEmpty()) BasicText("— — — —", style = TextStyle(color = colors.text2, fontFamily = Unbounded, fontSize = 30.tpx)); inner() } },
        )
        FlowMessage("Pairing transport is not connected. The PIN is kept only in this screen and is not sent or stored.")
        PillButton("Back to PC", Symbols.ARROW_BACK, onBack, primary = true)
    }
}

@Composable
fun AppsDesktopContent(host: LinuxDiscoveredHost, onBack: () -> Unit) {
    CenterColumn(gap = 18f) {
        FlowHeading("GAME LIBRARY", host.name)
        FlowMessage("No app list is available yet. DELOS host app enumeration and authenticated session state are not connected.")
        PillButton("Back to PC", Symbols.ARROW_BACK, onBack, primary = true)
    }
}

@Composable
private fun FlowHeading(kicker: String, title: String) {
    val colors = LocalDelosColors.current
    BasicText(kicker, style = TextStyle(color = colors.accent2, fontFamily = Figtree, fontSize = 15.tpx, fontWeight = FontWeight.Bold, letterSpacing = .14.em))
    BasicText(title, style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 32.tpx))
}

@Composable
private fun FlowMessage(text: String) {
    val colors = LocalDelosColors.current
    BasicText(text, Modifier.widthIn(max = 820.px).padding(vertical = 10.px), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 18.tpx))
}

@Composable
private fun FlowFootnote(text: String) {
    val colors = LocalDelosColors.current
    BasicText(text, Modifier.padding(top = 12.px), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 14.tpx))
}
