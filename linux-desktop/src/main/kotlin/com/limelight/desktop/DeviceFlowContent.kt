// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.Image
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import com.limelight.desktop.discovery.LinuxDiscoveredHost
import com.limelight.desktop.discovery.parseManualGameStreamHost
import com.limelight.desktop.protocol.LinuxGameStreamTransport
import com.limelight.desktop.nativeapi.FfmpegVideoRenderer
import com.limelight.shell.settings.BackgroundKind
import com.limelight.shell.ui.*

/** DELOS shell-style desktop adapter for the original device → pairing → library flow. */
@Composable
fun DevicesDesktopContent(
    hosts: List<LinuxDiscoveredHost>, error: String?, onRefresh: () -> Unit,
    onSelect: (LinuxDiscoveredHost) -> Unit, onAddHost: (LinuxDiscoveredHost) -> Unit,
    onSettings: () -> Unit, onBack: () -> Unit, onExit: () -> Unit,
) {
    val colors = LocalDelosColors.current
    var manualAddress by remember { androidx.compose.runtime.mutableStateOf("") }
    var manualError by remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    CenterColumn(gap = 14f) {
        FlowHeading("FIND A PC", "GameStream hosts discovered on this network")
        when {
            error != null -> FlowMessage(error)
            hosts.isEmpty() -> FlowMessage("Searching for GameStream PCs…\n\nNo host is currently visible. This screen uses the live local-network discovery adapter.")
        }
        hosts.forEachIndexed { index, host ->
            Column(Modifier.fillMaxWidth(.76f), horizontalAlignment = Alignment.CenterHorizontally) {
                val state = when {
                    host.online && host.paired -> "PAIRED · ONLINE"
                    host.online -> "ONLINE · NOT PAIRED"
                    host.paired -> "OFFLINE · PAIRED"
                    else -> "OFFLINE"
                }
                PillButton("${host.displayName}  ·  $state", Symbols.DESKTOP_WINDOWS, { onSelect(host) }, Modifier.fillMaxWidth(), primary = false, initialFocus = index == 0)
                BasicText("${host.addresses.joinToString(" · ")}  ·  HTTP ${host.port}", Modifier.padding(top = 3.px), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 14.tpx))
            }
        }
        Row(Modifier.fillMaxWidth(.76f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.px)) {
            BasicTextField(
                value = manualAddress, onValueChange = { manualAddress = it.take(300); manualError = null },
                singleLine = true, modifier = Modifier.weight(1f).clip(RoundedCornerShape(18.px))
                    .background(colors.surface.copy(alpha = .86f)).border(1.px, colors.line, RoundedCornerShape(18.px)).padding(17.px),
                textStyle = TextStyle(color = colors.text, fontFamily = Figtree, fontSize = 16.tpx),
                decorationBox = { inner -> Box { if (manualAddress.isEmpty()) BasicText("Host name or IP address[:port]", style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 16.tpx)); inner() } },
            )
            PillButton("Add host", Symbols.ADD_LINK, {
                runCatching { parseManualGameStreamHost(manualAddress) }
                    .onSuccess { manualError = null; onAddHost(it) }
                    .onFailure { manualError = it.message ?: "Invalid host address" }
            }, primary = true)
        }
        if (manualError != null) FlowMessage(manualError!!)
        Row(horizontalArrangement = Arrangement.spacedBy(16.px)) {
            PillButton("Search again", Symbols.REFRESH, onRefresh, primary = true, initialFocus = hosts.isEmpty())
            PillButton("Settings", Symbols.SETTINGS, onSettings)
            PillButton("Back", Symbols.ARROW_BACK, onBack)
        }
        PillButton("Exit DELOS", Symbols.CLOSE, onExit, primary = false)
        FlowFootnote("Discovered hosts are checked against GameStream serverinfo. Manual hosts are checked before pairing; IPv6 uses [address]:port.")
    }
}

@Composable
fun ExitConfirmationContent(onConfirm: () -> Unit, onCancel: () -> Unit) {
    val colors = LocalDelosColors.current
    Column(
        Modifier.width(680.px).clip(RoundedCornerShape(32.px))
            .background(colors.surface.copy(alpha = .98f))
            .border(1.px, colors.line, RoundedCornerShape(32.px)).padding(38.px),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.px),
    ) {
        FlowHeading("EXIT DELOS?", "Close the client and stop any active session.")
        Row(horizontalArrangement = Arrangement.spacedBy(16.px)) {
            PillButton("Exit DELOS", Symbols.CLOSE, onConfirm, primary = true)
            PillButton("Stay", Symbols.ARROW_BACK, onCancel, primary = false)
        }
    }
}

@Composable
fun SettingsDesktopContent(
    settings: com.limelight.desktop.storage.LinuxDesktopSettings,
    onChange: (com.limelight.desktop.storage.LinuxDesktopSettings) -> Unit,
    appearance: com.limelight.shell.settings.Appearance,
    onAppearanceChange: (com.limelight.shell.settings.Appearance) -> Unit,
    profiles: List<com.limelight.desktop.storage.LinuxProfile>,
    currentProfileId: String?,
    onSelectProfile: (com.limelight.desktop.storage.LinuxProfile) -> Unit,
    onCreateProfile: () -> Unit,
    onBack: () -> Unit,
) {
    val colors = LocalDelosColors.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 42.px),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(9.px),
    ) {
        FlowHeading("SETTINGS", "Stream and display")
        FlowMessage("Changes are saved in your private XDG configuration directory and used for the next session.")
        val activeProfile = profiles.firstOrNull { it.id == currentProfileId } ?: profiles.firstOrNull()
        if (activeProfile != null) SettingRow("Active profile", activeProfile.name) {
            val index = profiles.indexOfFirst { it.id == activeProfile.id }
            onSelectProfile(profiles[(index + 1) % profiles.size])
        }
        PillButton("Create profile", Symbols.PERSON_ADD, onCreateProfile, primary = false)
        SettingRow("Resolution", "${settings.width} × ${settings.height}") {
            val next = when (settings.width to settings.height) {
                1280 to 720 -> 1920 to 1080
                1920 to 1080 -> 2560 to 1440
                2560 to 1440 -> 3840 to 2160
                else -> 1280 to 720
            }
            onChange(settings.copy(width = next.first, height = next.second))
        }
        SettingRow("Frame rate", "${settings.framesPerSecond} FPS") {
            onChange(settings.copy(framesPerSecond = when (settings.framesPerSecond) { 30 -> 60; 60 -> 90; 90 -> 120; else -> 30 }))
        }
        SettingRow("Bitrate", "${settings.bitrateKbps / 1000} Mbps") {
            onChange(settings.copy(bitrateKbps = when (settings.bitrateKbps) { 10_000 -> 20_000; 20_000 -> 35_000; 35_000 -> 50_000; else -> 10_000 }))
        }
        SettingRow("Codec", settings.codec.name) {
            onChange(settings.copy(codec = if (settings.codec == com.limelight.desktop.storage.LinuxVideoCodec.H264) com.limelight.desktop.storage.LinuxVideoCodec.HEVC else com.limelight.desktop.storage.LinuxVideoCodec.H264))
        }
        SettingRow("Decoder", if (settings.decoder == com.limelight.desktop.storage.LinuxDecoderPreference.AUTO) "Automatic VA-API, software fallback" else "Software") {
            onChange(settings.copy(decoder = if (settings.decoder == com.limelight.desktop.storage.LinuxDecoderPreference.AUTO) com.limelight.desktop.storage.LinuxDecoderPreference.SOFTWARE else com.limelight.desktop.storage.LinuxDecoderPreference.AUTO))
        }
        SettingRow("Audio channels", when (settings.audioChannels) { 2 -> "Stereo"; 6 -> "5.1"; else -> "7.1" }) {
            onChange(settings.copy(audioChannels = when (settings.audioChannels) { 2 -> 6; 6 -> 8; else -> 2 }))
        }
        SettingRow("Fullscreen", if (settings.fullscreen) "On" else "Off") {
            onChange(settings.copy(fullscreen = !settings.fullscreen))
        }
        SettingRow("Palette", appearance.palette.name) {
            val palettes = com.limelight.shell.settings.Palette.entries
            val index = palettes.indexOf(appearance.palette)
            onAppearanceChange(appearance.copy(palette = palettes[(index + 1) % palettes.size]))
        }
        SettingRow("Theme", if (appearance.dark) "Dark" else "Light") {
            onAppearanceChange(appearance.copy(dark = !appearance.dark))
        }
        SettingRow("Animated background", appearance.background.name) {
            val backgrounds = listOf(BackgroundKind.CONTOUR, BackgroundKind.NEBULA, BackgroundKind.PLASMA,
                BackgroundKind.LAVA, BackgroundKind.CAUSTICS, BackgroundKind.BOKEH, BackgroundKind.ORBIT, BackgroundKind.STILL)
            val index = backgrounds.indexOf(appearance.background).coerceAtLeast(0)
            onAppearanceChange(appearance.copy(background = backgrounds[(index + 1) % backgrounds.size]))
        }
        SettingRow("Reduced motion", if (appearance.reducedMotion) "On" else "Off") {
            onAppearanceChange(appearance.copy(reducedMotion = !appearance.reducedMotion))
        }
        SettingRow("Interface scale", "${appearance.uiScale}%") {
            onAppearanceChange(appearance.copy(uiScale = if (appearance.uiScale >= 130) 100 else appearance.uiScale + 10))
        }
        PillButton("Back to hosts", Symbols.ARROW_BACK, onBack, primary = true, initialFocus = true)
        BasicText("HEVC support depends on the host and installed decoder. VA-API falls back to software if initialization fails.",
            style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 13.tpx))
    }
}

@Composable
private fun SettingRow(label: String, value: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth(.82f), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        BasicText(label, style = TextStyle(color = LocalDelosColors.current.text, fontFamily = Figtree, fontSize = 17.tpx))
        PillButton(value, Symbols.ARROW_FORWARD, onClick, primary = false)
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
        FlowFootnote("Pairing and app access use DELOS GameStream protocol. Select a paired app to prepare a native session.")
    }
}

@Composable
fun PairDesktopContent(host: LinuxDiscoveredHost, pin: String, status: String?, pairing: Boolean, onRetry: () -> Unit, onCancel: () -> Unit) {
    val colors = LocalDelosColors.current
    CenterColumn(gap = 18f) {
        FlowHeading("PAIR WITH PC", host.displayName)
        FlowMessage("Enter this PIN on ${host.displayName} in Sunshine, Apollo or Vibepollo to pair DELOS.")
        BasicText(pin, Modifier.padding(vertical = 12.px), style = TextStyle(color = colors.accent, fontFamily = Unbounded, fontSize = 76.tpx, fontWeight = FontWeight.Bold))
        FlowMessage(if (pairing) "Certificate-based GameStream pairing is waiting for the host. This PIN stays on this device."
            else "This pairing attempt has ended. Review the result below or generate a new PIN.")
        if (status != null) FlowMessage(status)
        Row(horizontalArrangement = Arrangement.spacedBy(16.px)) {
            if (!pairing) PillButton("Generate new PIN", Symbols.REFRESH, onRetry, primary = true)
            PillButton("Cancel", Symbols.CLOSE, onCancel, primary = false)
        }
    }
}

@Composable
fun AppsDesktopContent(
    host: LinuxDiscoveredHost, apps: List<LinuxGameStreamTransport.GameStreamApp>, status: String?,
    selectedAppId: Int?, artwork: ImageBitmap?, loading: Boolean, onSelectApp: (Int) -> Unit, onLaunch: (Int) -> Unit,
    onRetry: () -> Unit, onBack: () -> Unit,
) {
    val colors = LocalDelosColors.current
    val selected = apps.firstOrNull { it.id == selectedAppId }
    Column(Modifier.fillMaxSize().padding(horizontal = 72.px, vertical = 38.px), verticalArrangement = Arrangement.spacedBy(15.px)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column {
                BasicText("DELOS  /  GAME LIBRARY", style = TextStyle(color = colors.accent2, fontFamily = Figtree, fontSize = 15.tpx, fontWeight = FontWeight.Bold, letterSpacing = .14.em))
                BasicText(host.name, style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 30.tpx))
            }
            Spacer(Modifier.weight(1f))
            BasicText("${apps.size} HOST APPS", style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 15.tpx, fontWeight = FontWeight.SemiBold))
        }
        if (selected != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.px)) {
                BasicText(selected.name, style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 26.tpx))
                BasicText("APP ${selected.id}${if (selected.hdr) "  ·  HDR" else "  ·  SDR/UNVERIFIED"}", style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 15.tpx))
            }
        } else if (apps.isEmpty() && !loading) {
            FlowHeading("GAME LIBRARY", host.name)
        } else if (loading) {
            FlowMessage("Verifying the paired PC and loading its library…")
        }
        if (status != null) FlowMessage(status)
        if (apps.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(18.px), verticalAlignment = Alignment.CenterVertically) {
                apps.forEachIndexed { index, app ->
                    GameLibraryTile(
                        host, app, selected = app.id == selectedAppId,
                        artwork = if (app.id == selectedAppId) artwork else null,
                        initialFocus = index == 0,
                        onFocus = { onSelectApp(app.id) },
                        onActivate = { onLaunch(app.id) },
                    )
                }
            }
        } else if (!loading) {
            PillButton("Retry loading apps", Symbols.REFRESH, onRetry, primary = true, initialFocus = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.px)) {
            if (apps.isNotEmpty() && !loading) PillButton("Reload apps", Symbols.REFRESH, onRetry, primary = false)
            PillButton("Back to PC", Symbols.ARROW_BACK, onBack, primary = true)
        }
    }
}

@Composable
private fun GameLibraryTile(
    host: LinuxDiscoveredHost,
    app: LinuxGameStreamTransport.GameStreamApp,
    selected: Boolean,
    artwork: ImageBitmap?,
    initialFocus: Boolean,
    onFocus: () -> Unit,
    onActivate: () -> Unit,
) {
    val colors = LocalDelosColors.current
    val requester = androidx.compose.runtime.remember { FocusRequester() }
    val hue = ((app.name.hashCode() and 0x7fffffff) % 360).toFloat()
    val ring = if (selected) colors.accent else colors.line
    androidx.compose.runtime.SideEffect { LocalPillFocusOrder.register(requester, onActivate) }
    if (initialFocus) InitialFocus(requester, key = host.key)
    androidx.compose.runtime.DisposableEffect(requester) { onDispose { LocalPillFocusOrder.unregister(requester) } }
    Box(
        Modifier.width(236.px).fillMaxHeight(.88f)
            .focusRequester(requester)
            .onFocusChanged { if (it.isFocused) { LocalPillFocusOrder.focus(requester, true); onFocus() } else LocalPillFocusOrder.focus(requester, false) }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) false
                else when (event.key) {
                    Key.DirectionRight, Key.DirectionDown -> LocalPillFocusOrder.move(1)
                    Key.DirectionLeft, Key.DirectionUp -> LocalPillFocusOrder.move(-1)
                    else -> false
                }
            }
            .clickable(onClick = onActivate)
            .clip(RoundedCornerShape(22.dp))
            .border(if (selected) 3.dp else 1.dp, ring, RoundedCornerShape(22.dp)),
    ) {
        if (artwork == null) {
            PlaceholderArt(
                hue = hue, hue2 = (hue + 35f) % 360f, icon = Symbols.SPORTS_ESPORTS,
                modifier = Modifier.fillMaxSize(), glyphSize = 180f, glyphAlpha = .22f,
                title = app.name, titleSize = 23f, titleInset = 16f, titleBottom = 38f, titleFit = true,
            )
        } else {
            Image(artwork, contentDescription = "${app.name} box art from ${host.name}", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color.Black.copy(alpha = .72f)).padding(horizontal = 14.px, vertical = 8.px)) {
            BasicText("APP ${app.id}${if (app.hdr) "  ·  HDR" else ""}", style = TextStyle(color = Color.White.copy(alpha = .9f), fontFamily = Figtree, fontSize = 13.tpx, fontWeight = FontWeight.SemiBold))
        }
    }
}

@Composable
fun StreamDesktopContent(
    renderer: FfmpegVideoRenderer?, status: String, onDisconnect: () -> Unit,
    onMousePosition: (Int, Int, Int, Int) -> Unit = { _, _, _, _ -> },
    onMouseButton: (Int, Boolean) -> Unit = { _, _ -> },
    onMouseScroll: (Int) -> Unit = {},
) {
    Column(Modifier.fillMaxSize().background(Color.Black), horizontalAlignment = Alignment.CenterHorizontally) {
        if (renderer != null) {
            com.limelight.desktop.GameStreamVideoSurface(renderer, Modifier.weight(1f).fillMaxWidth(), onMousePosition, onMouseButton, onMouseScroll)
        } else {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                BasicText("PREPARING VIDEO OUTPUT", style = TextStyle(color = Color.White, fontFamily = Unbounded, fontSize = 21.tpx))
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.px, vertical = 12.px), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            BasicText(status, style = TextStyle(color = Color.White.copy(alpha = .78f), fontFamily = Figtree, fontSize = 15.tpx))
            PillButton("Disconnect", Symbols.POWER_SETTINGS_NEW, onDisconnect, primary = true)
        }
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
