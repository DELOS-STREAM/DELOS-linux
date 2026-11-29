// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.foundation.background
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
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
    Column(Modifier.fillMaxSize().padding(horizontal = Compact.MARGIN.px, vertical = 36.px), horizontalAlignment = Alignment.CenterHorizontally) {
        FlowHeading("DEVICES", "Choose a PC")
        BasicText("Paired and nearby GameStream hosts", Modifier.padding(top = 8.px), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 20.tpx))
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(48.px, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            hosts.forEachIndexed { index, host ->
                val state = when {
                    host.online && host.paired -> "PAIRED · ONLINE"
                    host.online -> "ONLINE · NOT PAIRED"
                    host.paired -> "OFFLINE · PAIRED"
                    else -> "OFFLINE"
                }
                DeviceCircle(host.displayName, state, Symbols.DESKTOP_WINDOWS, host.online, index == 0) { onSelect(host) }
            }
        }
        if (error != null || hosts.isEmpty()) FlowMessage(error ?: "Searching for compatible GameStream hosts…")
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth(.82f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.px)) {
            BasicTextField(
                value = manualAddress, onValueChange = { manualAddress = it.take(300); manualError = null },
                singleLine = true, modifier = Modifier.weight(1f).clip(RoundedCornerShape(999.px))
                    .glass(colors.surface).border(1.px, colors.line, RoundedCornerShape(999.px)).padding(horizontal = 24.px, vertical = 17.px),
                textStyle = TextStyle(color = colors.text, fontFamily = Figtree, fontSize = 17.tpx),
                decorationBox = { inner -> Box { if (manualAddress.isEmpty()) BasicText("PC name or IP address[:port]", style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 17.tpx)); inner() } },
            )
            PillButton("Add PC", Symbols.ADD_LINK, {
                runCatching { parseManualGameStreamHost(manualAddress) }
                    .onSuccess { manualError = null; onAddHost(it) }
                    .onFailure { manualError = it.message ?: "Invalid host address" }
            }, primary = true)
        }
        if (manualError != null) FlowMessage(manualError!!)
        Row(Modifier.padding(top = 15.px), horizontalArrangement = Arrangement.spacedBy(16.px)) {
            PillButton("Refresh", Symbols.REFRESH, onRefresh, primary = false, initialFocus = hosts.isEmpty())
            PillButton("Settings", Symbols.SETTINGS, onSettings)
            PillButton("Back", Symbols.ARROW_BACK, onBack)
            PillButton("Exit DELOS", Symbols.CLOSE, onExit)
        }
        FlowFootnote("A / Enter Select     ·     D-pad Browse     ·     Hosts are verified with GameStream serverinfo")
    }
}

/** Android CircleItem visual language adapted to desktop focus and activation. */
@Composable
private fun DeviceCircle(label: String, meta: String, icon: String, online: Boolean, initialFocus: Boolean, onClick: () -> Unit) {
    val colors = LocalDelosColors.current
    val requester = remember { FocusRequester() }
    val k = stageUnit()
    var focused by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    SideEffect { LocalPillFocusOrder.register(requester, onClick) }
    androidx.compose.runtime.DisposableEffect(requester) { onDispose { LocalPillFocusOrder.unregister(requester) } }
    if (initialFocus) InitialFocus(requester)
    Column(Modifier.width(236.px), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.px)) {
        Box(
            Modifier.size(220.px).focusRequester(requester)
                .onFocusChanged { focused = it.isFocused; LocalPillFocusOrder.focus(requester, it.isFocused) }
                .onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown) when (e.key) {
                    Key.DirectionRight, Key.DirectionDown -> LocalPillFocusOrder.move(1)
                    Key.DirectionLeft, Key.DirectionUp -> LocalPillFocusOrder.move(-1)
                    else -> false
                } else false }
                .clickable(onClick = onClick)
                .drawBehind { if (focused) {
                    val outset = 8f * k
                    drawCircle(colors.glow.copy(alpha = .42f), radius = size.minDimension * .68f)
                    drawCircle(colors.accent, radius = size.minDimension / 2f + outset, style = androidx.compose.ui.graphics.drawscope.Stroke(5f * k))
                } }
                .clip(androidx.compose.foundation.shape.CircleShape)
                .glass(colors.surface2)
                .border(if (focused) 3.px else 1.px, if (focused) colors.accent else colors.line, androidx.compose.foundation.shape.CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Symbol(icon, 96.tpx, if (focused) colors.accent else colors.text, filled = focused)
            if (online) Box(Modifier.align(Alignment.BottomEnd).padding(20.px).size(16.px).clip(androidx.compose.foundation.shape.CircleShape).background(Color(0xFF50D890)))
        }
        BasicText(label, style = TextStyle(color = colors.text, fontFamily = Figtree, fontSize = 23.tpx, fontWeight = FontWeight.SemiBold), maxLines = 1)
        BasicText(meta, style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 15.tpx), maxLines = 1)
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
    val tabs = listOf("Stream", "Display", "Audio", "Controls", "Appearance", "Covers", "Devices", "About")
    var activeTab by remember { androidx.compose.runtime.mutableStateOf("Stream") }
    val activeProfile = profiles.firstOrNull { it.id == currentProfileId } ?: profiles.firstOrNull()
    Column(
        Modifier.fillMaxSize().padding(horizontal = 72.px, vertical = 34.px),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column {
                BasicText("DELOS  /  SETTINGS", style = TextStyle(color = colors.accent2, fontFamily = Figtree, fontSize = 15.tpx, fontWeight = FontWeight.Bold, letterSpacing = .12.em))
                BasicText(activeTab, style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 30.tpx))
            }
            Spacer(Modifier.weight(1f))
            if (activeProfile != null) BasicText(activeProfile.name, style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 17.tpx))
        }
        Row(Modifier.fillMaxWidth().padding(top = 24.px).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.px)) {
            tabs.forEach { tab -> PillButton(tab, null, { activeTab = tab }, primary = activeTab == tab) }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 28.px),
            verticalArrangement = Arrangement.spacedBy(12.px), horizontalAlignment = Alignment.CenterHorizontally) {
            val rows: @Composable () -> Unit = {
                when (activeTab) {
                    "Stream" -> {
                        SettingsSection("VIDEO QUALITY", "Applied to the next GameStream session")
                        SettingRow("Resolution", "${settings.width} × ${settings.height}") {
                            val next = when (settings.width to settings.height) { 1280 to 720 -> 1920 to 1080; 1920 to 1080 -> 2560 to 1440; 2560 to 1440 -> 3840 to 2160; else -> 1280 to 720 }
                            onChange(settings.copy(width = next.first, height = next.second))
                        }
                        SettingRow("Frame rate", "${settings.framesPerSecond} FPS") { onChange(settings.copy(framesPerSecond = when (settings.framesPerSecond) { 30 -> 60; 60 -> 90; 90 -> 120; else -> 30 })) }
                        SettingRow("Bitrate", "${settings.bitrateKbps / 1000} Mbps") { onChange(settings.copy(bitrateKbps = when (settings.bitrateKbps) { 10_000 -> 20_000; 20_000 -> 35_000; 35_000 -> 50_000; else -> 10_000 })) }
                        SettingRow("Codec", settings.codec.name) { onChange(settings.copy(codec = if (settings.codec == com.limelight.desktop.storage.LinuxVideoCodec.H264) com.limelight.desktop.storage.LinuxVideoCodec.HEVC else com.limelight.desktop.storage.LinuxVideoCodec.H264)) }
                        SettingRow("Decoder", if (settings.decoder == com.limelight.desktop.storage.LinuxDecoderPreference.AUTO) "Automatic" else "Software") { onChange(settings.copy(decoder = if (settings.decoder == com.limelight.desktop.storage.LinuxDecoderPreference.AUTO) com.limelight.desktop.storage.LinuxDecoderPreference.SOFTWARE else com.limelight.desktop.storage.LinuxDecoderPreference.AUTO)) }
                        BasicText("Automatic decoding prefers a compatible hardware path and falls back to software when initialization fails.", style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 15.tpx))
                    }
                    "Display" -> {
                        SettingsSection("WINDOW", "Display behavior")
                        SettingRow("Fullscreen on launch", if (settings.fullscreen) "On" else "Off") { onChange(settings.copy(fullscreen = !settings.fullscreen)) }
                        BasicText("F11 toggles fullscreen while DELOS is open.", style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 15.tpx))
                    }
                    "Audio" -> {
                        SettingsSection("STREAM AUDIO", "Stereo is the initial supported output configuration")
                        SettingRow("Audio channels", when (settings.audioChannels) { 2 -> "Stereo"; 6 -> "5.1"; else -> "7.1" }) { onChange(settings.copy(audioChannels = when (settings.audioChannels) { 2 -> 6; 6 -> 8; else -> 2 })) }
                    }
                    "Controls" -> {
                        SettingsSection("INPUT", "Controller-first navigation")
                        BasicText("SDL-compatible controllers navigate DELOS locally. During a stream, registered gamepads are forwarded to the host.", Modifier.widthIn(max = 850.px), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 19.tpx))
                    }
                    "Appearance" -> {
                        SettingsSection("THEME AND COLORS", "Original DELOS palettes, typography and animated backgrounds")
                        SettingRow("Palette", appearance.palette.name) {
                            val palettes = com.limelight.shell.settings.Palette.entries
                            val index = palettes.indexOf(appearance.palette)
                            onAppearanceChange(appearance.copy(palette = palettes[(index + 1) % palettes.size]))
                        }
                        SettingRow("Theme", if (appearance.dark) "Dark" else "Light") { onAppearanceChange(appearance.copy(dark = !appearance.dark)) }
                        SettingRow("Animated background", appearance.background.name) {
                            val backgrounds = listOf(BackgroundKind.CONTOUR, BackgroundKind.NEBULA, BackgroundKind.PLASMA, BackgroundKind.LAVA, BackgroundKind.CAUSTICS, BackgroundKind.BOKEH, BackgroundKind.ORBIT, BackgroundKind.STILL)
                            val index = backgrounds.indexOf(appearance.background).coerceAtLeast(0)
                            onAppearanceChange(appearance.copy(background = backgrounds[(index + 1) % backgrounds.size]))
                        }
                        SettingRow("Reduced motion", if (appearance.reducedMotion) "On" else "Off") { onAppearanceChange(appearance.copy(reducedMotion = !appearance.reducedMotion)) }
                        SettingRow("Interface scale", "${appearance.uiScale}%") { onAppearanceChange(appearance.copy(uiScale = if (appearance.uiScale >= 130) 100 else appearance.uiScale + 10)) }
                    }
                    "Covers" -> {
                        SettingsSection("GAME ARTWORK", "Sunshine library artwork")
                        BasicText("DELOS loads artwork supplied by the paired host and caches it in the XDG cache directory. SteamGridDB and IGDB metadata providers are not yet integrated on Linux.", Modifier.widthIn(max = 850.px), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 19.tpx))
                    }
                    "Devices" -> {
                        SettingsSection("PROFILES", "Appearance and stream preferences are stored in your Linux user data")
                        if (activeProfile != null) SettingRow("Active profile", activeProfile.name) {
                            val index = profiles.indexOfFirst { it.id == activeProfile.id }
                            onSelectProfile(profiles[(index + 1) % profiles.size])
                        }
                        PillButton("Create profile", Symbols.PERSON_ADD, onCreateProfile)
                    }
                    "About" -> {
                        SettingsSection("DELOS LINUX", "Native Linux client")
                        BasicText("DELOS Android interface and GameStream client. Linux support is under active development.", Modifier.widthIn(max = 850.px), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 19.tpx))
                    }
                }
            }
            androidx.compose.runtime.key(activeTab) { rows() }
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.px), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            BasicText("A  Select     ·     ← →  Change value     ·     Esc  Back", style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 15.tpx))
            PillButton("Back", Symbols.ARROW_BACK, onBack, primary = false, initialFocus = true)
        }
    }
}

@Composable
private fun SettingsSection(title: String, subtitle: String) {
    val colors = LocalDelosColors.current
    Column(Modifier.fillMaxWidth(.82f).padding(bottom = 6.px), verticalArrangement = Arrangement.spacedBy(5.px)) {
        BasicText(title, style = TextStyle(color = colors.accent2, fontFamily = Figtree, fontSize = 14.tpx, fontWeight = FontWeight.Bold, letterSpacing = .12.em))
        BasicText(subtitle, style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 16.tpx))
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
    selectedAppId: Int?, artworkByAppId: Map<Int, ImageBitmap>, loading: Boolean, streamStopping: Boolean = false,
    runningAppId: Int? = null, runningAppUuid: String = "",
    pendingSwitch: Pair<Int, LinuxGameStreamTransport.ExistingGameConflictException>? = null,
    onSettings: () -> Unit = {}, onDevices: () -> Unit = {},
    profiles: List<com.limelight.desktop.storage.LinuxProfile> = emptyList(), currentProfileId: String? = null,
    onSelectProfile: (com.limelight.desktop.storage.LinuxProfile) -> Unit = {},
    onSelectApp: (Int) -> Unit, onLaunch: (LinuxGameStreamTransport.GameStreamApp, LinuxGameStreamTransport.ExistingGameAction) -> Unit,
    onDismissSwitch: () -> Unit = {},
    onRetry: () -> Unit, onBack: () -> Unit,
) {
    val colors = LocalDelosColors.current
    val selected = apps.firstOrNull { it.id == selectedAppId }
    var showProfiles by remember { androidx.compose.runtime.mutableStateOf(false) }
    val reducedMotion = LocalReducedMotion.current
    val selectedImage = selected?.let { artworkByAppId[it.id] }
    val hue = selected?.let { ((it.name.hashCode() and 0x7fffffff) % 360).toFloat() } ?: colors.accentHue
    Box(Modifier.fillMaxSize().background(colors.bg)) {
        if (selectedImage != null) {
            Crossfade(selectedImage, animationSpec = tween(if (reducedMotion) 0 else 480), label = "selectedGameHero") { image ->
                Image(image, "${selected.name} selected game background", Modifier.fillMaxSize().blur(30.px).graphicsLayer { alpha = .25f }, contentScale = ContentScale.Crop)
            }
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = .28f), .42f to colors.bg.copy(alpha = .74f), 1f to colors.bg)))
        Box(Modifier.fillMaxSize().drawBehind {
            drawRect(Brush.radialGradient(0f to hsl(hue, 78f, 32f, .24f), 1f to Color.Transparent,
                center = androidx.compose.ui.geometry.Offset(size.width * .34f, size.height * .28f), radius = size.width * .72f))
        })
        Column(Modifier.fillMaxSize().padding(horizontal = 72.px, vertical = 34.px)) {
            Row(Modifier.fillMaxWidth().height(58.px), verticalAlignment = Alignment.CenterVertically) {
                BasicText("DELOS", style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 25.tpx, letterSpacing = .1.em))
                BasicText("  /  ${host.name.uppercase()}", Modifier.padding(start = 14.px), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 16.tpx, letterSpacing = .08.em))
                Spacer(Modifier.weight(1f))
                BasicText("${apps.size} GAMES", style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 15.tpx, fontWeight = FontWeight.SemiBold))
            }
            Spacer(Modifier.height(76.px))
            if (selected != null) {
                Column(Modifier.fillMaxWidth(.74f).padding(start = 24.px), verticalArrangement = Arrangement.spacedBy(10.px)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.px)) {
                        if (selected.id == runningAppId || (runningAppUuid.isNotBlank() && selected.uuid == runningAppUuid)) HomeBadge("RUNNING", colors.accent2)
                        if (selected.hdr) HomeBadge("HDR", colors.accent3)
                    }
                    BasicText(selected.name, style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 46.tpx, lineHeight = 1.1.em), maxLines = 2)
                    BasicText("${host.displayName}  ·  GameStream app ${selected.id}${if (selected.hdr) "  ·  HDR" else ""}",
                        style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 20.tpx))
                }
            } else if (loading) FlowMessage("Verifying the paired PC and loading its library…")
            else if (apps.isEmpty()) FlowHeading("GAME LIBRARY", host.name)
            if (status != null) FlowMessage(status)
            if (streamStopping) FlowMessage("Disconnecting from the stream; keeping the host application running…")
            Spacer(Modifier.weight(1f))
            if (apps.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().height(com.limelight.shell.screens.HomeCompact.COVER_HEIGHT.px).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(com.limelight.shell.screens.HomeCompact.COVER.gap.px), verticalAlignment = Alignment.Bottom) {
                    apps.forEachIndexed { index, app ->
                        GameLibraryTile(
                            host, app, selected = app.id == selectedAppId,
                            running = app.id == runningAppId || (runningAppUuid.isNotBlank() && app.uuid == runningAppUuid),
                            artwork = artworkByAppId[app.id], initialFocus = index == (apps.indexOfFirst { it.id == selectedAppId }.takeIf { it >= 0 } ?: 0), index = index,
                            onFocus = { onSelectApp(app.id) },
                            onActivate = { onLaunch(app, LinuxGameStreamTransport.ExistingGameAction.ASK) },
                        )
                    }
                }
            } else if (!loading) PillButton("Retry loading apps", Symbols.REFRESH, onRetry, primary = true, initialFocus = true)
            Row(Modifier.fillMaxWidth().padding(top = 12.px), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.px)) {
                    Symbol(Symbols.PAD_XBOX_A, 22.tpx, colors.accent2)
                    BasicText("Launch", style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 15.tpx))
                    BasicText("  ·  ← → Browse  ·  ↑ ↓ Navigate  ·  Esc Back", style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 15.tpx))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.px)) {
                    if (apps.isNotEmpty() && !loading) PillButton("Refresh", Symbols.REFRESH, onRetry, primary = false)
                    PillButton("Back", Symbols.ARROW_BACK, onBack, primary = false)
                }
            }
        }
        // Compose the top-bar actions after the game shelf so controller focus traverses games first, like Android's home row.
        Row(Modifier.align(Alignment.TopCenter).padding(top = 38.px), horizontalArrangement = Arrangement.spacedBy(18.px), verticalAlignment = Alignment.CenterVertically) {
            HomeNavAction(Symbols.SETTINGS, "Settings", onSettings)
            HomeNavAction(Symbols.ACCOUNT_CIRCLE, profiles.firstOrNull { it.id == currentProfileId }?.name ?: "Profile") { showProfiles = true }
            HomeNavAction(Symbols.DESKTOP_WINDOWS, "Devices", onDevices)
        }
    }
    if (showProfiles) androidx.compose.ui.window.Dialog(onDismissRequest = { showProfiles = false }) {
        Column(Modifier.width(560.px).clip(RoundedCornerShape(24.dp)).background(colors.surface2).padding(32.px),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.px)) {
            FlowHeading("PROFILES", "Choose a player")
            profiles.forEach { profile ->
                PillButton(profile.name, if (profile.id == currentProfileId) Symbols.CHECK else Symbols.ACCOUNT_CIRCLE, {
                    onSelectProfile(profile)
                    showProfiles = false
                }, primary = profile.id == currentProfileId, initialFocus = profile.id == currentProfileId || profiles.firstOrNull()?.id == profile.id)
            }
            PillButton("Close", Symbols.CLOSE, { showProfiles = false })
        }
    }
    if (pendingSwitch != null) {
        val (targetAppId, conflict) = pendingSwitch
        val target = apps.firstOrNull { it.id == targetAppId }
        val running = apps.firstOrNull {
            (conflict.currentGameId != 0 && it.id == conflict.currentGameId) ||
                (conflict.currentGameUuid.isNotBlank() && it.uuid == conflict.currentGameUuid)
        } ?: conflict.currentGameId.takeIf { it != 0 }?.let {
            LinuxGameStreamTransport.GameStreamApp(it, -1, "Host app $it", conflict.currentGameUuid, false)
        }
        androidx.compose.ui.window.Dialog(onDismissRequest = onDismissSwitch) {
            Column(Modifier.width(620.px).clip(RoundedCornerShape(24.dp)).background(colors.surface2).padding(32.px),
                verticalArrangement = Arrangement.spacedBy(16.px), horizontalAlignment = Alignment.CenterHorizontally) {
                FlowHeading("GAME ALREADY RUNNING", running?.name ?: "Another host app is active")
                FlowMessage("${host.displayName} reports state ${conflict.serverState} and currentgame ${conflict.currentGameId}. Choose whether to resume that game or quit it before launching ${target?.name ?: "the selected app"}.")
                if (running != null) PillButton("Resume ${running.name}", Symbols.PLAY_ARROW, {
                    onDismissSwitch()
                    onLaunch(running, LinuxGameStreamTransport.ExistingGameAction.ASK)
                }, primary = true, initialFocus = true)
                else FlowMessage("The active app is not present in this library, so DELOS cannot safely resume it by app ID.")
                if (target != null) PillButton("Quit Game and Launch ${target.name}", Symbols.POWER_SETTINGS_NEW, {
                    onDismissSwitch()
                    onLaunch(target, LinuxGameStreamTransport.ExistingGameAction.QUIT_AND_LAUNCH)
                }, primary = false)
                PillButton("Cancel", Symbols.CLOSE, onDismissSwitch, primary = false)
            }
        }
    }
}

@Composable
private fun HomeNavAction(icon: String, label: String, onClick: () -> Unit) {
    val colors = LocalDelosColors.current
    val requester = remember { FocusRequester() }
    var focused by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    SideEffect { LocalPillFocusOrder.register(requester, onClick) }
    androidx.compose.runtime.DisposableEffect(requester) { onDispose { LocalPillFocusOrder.unregister(requester) } }
    Row(
        Modifier.focusRequester(requester).onFocusChanged { focused = it.isFocused; LocalPillFocusOrder.focus(requester, it.isFocused) }
            .onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown) when (e.key) {
                Key.DirectionRight, Key.DirectionDown -> LocalPillFocusOrder.move(1)
                Key.DirectionLeft, Key.DirectionUp -> LocalPillFocusOrder.move(-1)
                else -> false
            } else false }
            .clickable(onClick = onClick).clip(RoundedCornerShape(999.px)).glass(colors.surface)
            .border(1.px, if (focused) colors.accent else colors.line, RoundedCornerShape(999.px))
            .padding(horizontal = 15.px, vertical = 9.px),
        horizontalArrangement = Arrangement.spacedBy(8.px), verticalAlignment = Alignment.CenterVertically,
    ) {
        Symbol(icon, 21.tpx, if (focused) colors.accent else colors.text2, filled = focused)
        BasicText(label, style = TextStyle(color = if (focused) colors.text else colors.text2, fontFamily = Figtree, fontSize = 15.tpx, fontWeight = FontWeight.SemiBold), maxLines = 1)
    }
}

@Composable
private fun GameLibraryTile(
    host: LinuxDiscoveredHost,
    app: LinuxGameStreamTransport.GameStreamApp,
    selected: Boolean,
    running: Boolean,
    artwork: ImageBitmap?,
    initialFocus: Boolean,
    index: Int,
    onFocus: () -> Unit,
    onActivate: () -> Unit,
) {
    val colors = LocalDelosColors.current
    val requester = androidx.compose.runtime.remember { FocusRequester() }
    val hue = ((app.name.hashCode() and 0x7fffffff) % 360).toFloat()
    val k = stageUnit()
    val focusScale by animateFloatAsState(if (selected && !LocalReducedMotion.current) 1.055f else 1f, tween(Motion.FOCUS, easing = EaseSpring), label = "gameCoverFocus")
    androidx.compose.runtime.SideEffect { LocalPillFocusOrder.register(requester, onActivate) }
    if (initialFocus) InitialFocus(requester, key = host.key)
    androidx.compose.runtime.DisposableEffect(requester) { onDispose { LocalPillFocusOrder.unregister(requester) } }
    Box(
        Modifier.width((if (index == 0) com.limelight.shell.screens.HomeCompact.WIDE else com.limelight.shell.screens.HomeCompact.TILE).px)
            .height(com.limelight.shell.screens.HomeCompact.COVER_HEIGHT.px)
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
            .graphicsLayer { scaleX = focusScale; scaleY = focusScale }
            .drawBehind {
                if (selected) {
                    val outset = 7f * k
                    drawRoundRect(colors.accent, topLeft = androidx.compose.ui.geometry.Offset(-outset, -outset),
                        size = androidx.compose.ui.geometry.Size(size.width + outset * 2, size.height + outset * 2),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(24f * k))
                }
            }
            .clip(RoundedCornerShape(22.dp))
            .then(if (selected) Modifier else Modifier.border(1.dp, colors.line, RoundedCornerShape(22.dp))),
    ) {
        if (artwork == null) {
            PlaceholderArt(
                hue = hue, hue2 = (hue + 35f) % 360f, icon = Symbols.SPORTS_ESPORTS,
                modifier = Modifier.fillMaxSize(), glyphSize = 180f, glyphAlpha = .22f,
                title = app.name, titleSize = if (index == 0) 31f else 23f, titleInset = 22f, titleBottom = 28f, titleFit = true,
            )
        } else {
            Image(artwork, contentDescription = "${app.name} box art from ${host.name}", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        if (running) {
            Box(Modifier.align(Alignment.TopStart).padding(12.px).clip(RoundedCornerShape(8.dp)).background(colors.accent).padding(horizontal = 10.px, vertical = 5.px)) {
                BasicText("RUNNING", style = TextStyle(color = colors.bg, fontFamily = Figtree, fontSize = 12.tpx, fontWeight = FontWeight.Bold))
            }
        }
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color.Black.copy(alpha = .72f)).padding(horizontal = 14.px, vertical = 8.px)) {
            BasicText("APP ${app.id}${if (app.hdr) "  ·  HDR" else ""}", style = TextStyle(color = Color.White.copy(alpha = .9f), fontFamily = Figtree, fontSize = 13.tpx, fontWeight = FontWeight.SemiBold))
        }
    }
}

@Composable
private fun HomeBadge(text: String, tint: Color) {
    Box(Modifier.clip(RoundedCornerShape(8.px)).background(tint.copy(alpha = .92f)).padding(horizontal = 10.px, vertical = 5.px)) {
        BasicText(text, style = TextStyle(color = Color.Black, fontFamily = Figtree, fontSize = 13.tpx, fontWeight = FontWeight.Bold, letterSpacing = .06.em))
    }
}

@Composable
fun StreamDesktopContent(
    renderer: FfmpegVideoRenderer?, status: String, onDisconnect: () -> Unit, onQuitGame: () -> Unit,
    onMousePosition: (Int, Int, Int, Int) -> Unit = { _, _, _, _ -> },
    onMouseButton: (Int, Boolean) -> Unit = { _, _ -> },
    onMouseScroll: (Int) -> Unit = {},
) {
    var showQuitConfirmation by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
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
            Row(horizontalArrangement = Arrangement.spacedBy(12.px)) {
                PillButton("Disconnect", Symbols.POWER_SETTINGS_NEW, onDisconnect, primary = true)
                PillButton("Quit Game", Symbols.CLOSE, { showQuitConfirmation = true }, primary = false)
            }
        }
    }
    if (showQuitConfirmation) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { showQuitConfirmation = false }) {
            Column(Modifier.width(560.px).clip(RoundedCornerShape(24.dp)).background(LocalDelosColors.current.surface2).padding(32.px),
                verticalArrangement = Arrangement.spacedBy(16.px), horizontalAlignment = Alignment.CenterHorizontally) {
                FlowHeading("QUIT GAME", "Close the running host application?")
                FlowMessage("This sends an authenticated GameStream quit request and ends the current stream.")
                PillButton("Confirm Quit Game", Symbols.CLOSE, { showQuitConfirmation = false; onQuitGame() }, primary = true, initialFocus = true)
                PillButton("Keep Playing", Symbols.ARROW_BACK, { showQuitConfirmation = false }, primary = false)
            }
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
