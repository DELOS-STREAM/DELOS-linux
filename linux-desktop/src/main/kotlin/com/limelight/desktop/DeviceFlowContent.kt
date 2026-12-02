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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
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
    profile: com.limelight.desktop.storage.LinuxProfile? = null,
    onProfile: () -> Unit = onSettings,
    profiles: List<com.limelight.desktop.storage.LinuxProfile> = emptyList(),
    onSelectProfile: (com.limelight.desktop.storage.LinuxProfile) -> Unit = {},
) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val hostCircleSize = CircleRowLayout.BIG_CIRCLE * stage.compactScale
    var manualAddress by remember { androidx.compose.runtime.mutableStateOf("") }
    var manualError by remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var showAddressKeyboard by remember { androidx.compose.runtime.mutableStateOf(false) }
    var showPairOptions by remember { androidx.compose.runtime.mutableStateOf(false) }
    var showProfiles by remember { androidx.compose.runtime.mutableStateOf(false) }
    GlideFocusHost(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().then(if (stage.compact) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(horizontal = Compact.MARGIN.px, vertical = 36.px), horizontalAlignment = Alignment.CenterHorizontally) {
        ProfileChip(profile) { if (profiles.isEmpty()) onProfile() else showProfiles = true }
        Spacer(Modifier.height(36.px))
        FlowHeading("", profile?.let { DelosStrings["devices_start_greeting"].replace("%1\$s", it.name) } ?: DelosStrings["devices_start_welcome"])
        BasicText(DelosStrings[if (hosts.isEmpty()) "devices_start_pair_note" else "devices_start_choose_note"], Modifier.padding(top = 8.px), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 20.tpx))
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 48.px, horizontal = 32.px), horizontalArrangement = Arrangement.spacedBy(CircleRowLayout.GAP.gap.px, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            hosts.forEachIndexed { index, host ->
                val state = when {
                    host.online && host.paired -> "PAIRED · ONLINE"
                    host.online -> "ONLINE · NOT PAIRED"
                    host.paired -> "OFFLINE · PAIRED"
                    else -> "OFFLINE"
                }
                key(host.key) {
                    DeviceCircle(host.key, index, host.displayName, state, Symbols.DESKTOP_WINDOWS, host.online, hostCircleSize,
                        host.key == (hosts.firstOrNull { it.paired } ?: hosts.firstOrNull())?.key) { onSelect(host) }
                }
            }
            DeviceCircle("pair-new", hosts.size, DelosStrings["devices_pair_new"], DelosStrings["devices_pair_new_meta"],
                Symbols.ADD_LINK, false, hostCircleSize, hosts.isEmpty()) { showPairOptions = true }
        }
        if (error != null || hosts.isEmpty()) FlowMessage(error ?: "Searching for compatible GameStream hosts…")
        Spacer(Modifier.weight(1f))
        CompositionLocalProvider(LocalDesktopFocusRow provides 2) {
        Row(Modifier.padding(top = 15.px), horizontalArrangement = Arrangement.spacedBy(16.px)) {
            PillButton("Refresh", Symbols.REFRESH, onRefresh, primary = false, initialFocus = hosts.isEmpty())
            PillButton("Settings", Symbols.SETTINGS, onSettings)
            PillButton("Back", Symbols.ARROW_BACK, onBack)
            PillButton("Exit DELOS", Symbols.CLOSE, onExit)
        }
        }
        FlowFootnote("A / Enter Select     ·     D-pad Browse     ·     Hosts are verified with GameStream serverinfo")
    }
    if (showProfiles) DesktopOverlay(onDismissRequest = { showProfiles = false }) {
        Column(Modifier.width(560.px).padding(32.px), verticalArrangement = Arrangement.spacedBy(18.px)) {
            FlowHeading("PROFILES", "Choose a player")
            profiles.forEach { player -> ProfileChip(player) { onSelectProfile(player); showProfiles = false } }
            PillButton("Close", Symbols.CLOSE, { showProfiles = false })
        }
    }
    if (showPairOptions) DesktopOverlay(onDismissRequest = { showPairOptions = false }) {
        Column(Modifier.width(720.px).glass(colors.surface).padding(32.px), verticalArrangement = Arrangement.spacedBy(24.px)) {
            FlowHeading("", DelosStrings["devices_pair_new"])
        CompositionLocalProvider(LocalDesktopFocusRow provides 1) {
        Row(Modifier.fillMaxWidth(.82f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.px)) {
            BasicTextField(
                value = manualAddress, onValueChange = { manualAddress = it.take(300); manualError = null },
                singleLine = true, modifier = Modifier.weight(1f).clip(RoundedCornerShape(999.px))
                    .glass(colors.surface).border(1.px, colors.line, RoundedCornerShape(999.px)).padding(horizontal = 24.px, vertical = 17.px),
                textStyle = TextStyle(color = colors.text, fontFamily = Figtree, fontSize = 17.tpx),
                decorationBox = { inner -> Box { if (manualAddress.isEmpty()) BasicText("PC name or IP address[:port]", style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 17.tpx)); inner() } },
            )
            PillButton("Add PC", Symbols.ADD_LINK, {
                showAddressKeyboard = true
            }, primary = true)
        }
        }
        if (manualError != null) FlowMessage(manualError!!)
            PillButton("Close", Symbols.CLOSE, { showPairOptions = false })
        }
    }
    if (showAddressKeyboard) DesktopOverlay(onDismissRequest = { showAddressKeyboard = false }) {
        DesktopFocusScope(onDismiss = { showAddressKeyboard = false }) {
            AddressKeyboard(manualAddress, onChange = { manualAddress = it; manualError = null }, error = manualError,
                onConnect = {
                    runCatching { parseManualGameStreamHost(manualAddress) }
                        .onSuccess { showAddressKeyboard = false; manualError = null; onAddHost(it) }
                        .onFailure { manualError = it.message ?: "Invalid host address" }
                }, onCancel = { showAddressKeyboard = false })
        }
    }
}
}

/** Address entry is available with A/D-pad/B as well as the ordinary text field. */
@Composable
internal fun AddressKeyboard(value: String, onChange: (String) -> Unit, error: String?, onConnect: () -> Unit, onCancel: () -> Unit) {
    var uppercase by remember { androidx.compose.runtime.mutableStateOf(false) }
    Column(Modifier.width(1380.px).clip(RoundedCornerShape(24.px)).background(LocalDelosColors.current.surface2).padding(24.px),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.px)) {
        FlowHeading("ADD PC", value.ifEmpty { "PC name or IP address[:port]" })
        if (error != null) FlowMessage(error)
        "1234567890abcdefghijklmnopqrstuvwxyz.-:[]%_".chunked(10).forEachIndexed { index, characters ->
            CompositionLocalProvider(LocalDesktopFocusRow provides index) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.px)) {
                    characters.forEach { character ->
                        val letter = if (uppercase) character.uppercaseChar() else character
                        PillButton(letter.toString(), null, { onChange((value + letter).take(300)) }, initialFocus = character == '1')
                    }
                }
            }
        }
        CompositionLocalProvider(LocalDesktopFocusRow provides 10) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.px)) {
                PillButton("Shift", null, { uppercase = !uppercase })
                PillButton("Delete", null, { onChange(value.dropLast(1)) })
                PillButton("Connect", null, onConnect, primary = true)
                PillButton("Cancel", null, onCancel)
            }
        }
    }
}

/** Android CircleItem visual language adapted to desktop focus and activation. */
@Composable
private fun DeviceCircle(id: String, index: Int, label: String, meta: String, icon: String, online: Boolean, diameter: Float, initialFocus: Boolean, onClick: () -> Unit) {
    val colors = LocalDelosColors.current
    val k = stageUnit()
    var focused by remember { androidx.compose.runtime.mutableStateOf(false) }
    val lift by animateFloatAsState(if (focused && !LocalReducedMotion.current) CircleRowLayout.FOCUS_SCALE else 1f, tween(Motion.FOCUS, easing = EaseSpring), label = "hostFocus")
    Column(Modifier.width((diameter * 1.08f).px), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy((diameter * .055f).px)) {
        Box(
            Modifier.size(diameter.px).desktopFocus(id, onClick, row = 0, column = index,
                preferred = initialFocus, onFocus = { focused = it })
                .clickable(onClick = onClick)
                .graphicsLayer { scaleX = lift; scaleY = lift }
                .glideFocusTarget(focused, circle = true)
                .drawBehind { if (focused) {
                    val outset = 8f * k
                    drawCircle(colors.glow.copy(alpha = .10f), radius = size.minDimension * .68f)

                } }
                .clip(androidx.compose.foundation.shape.CircleShape)
                .glass(colors.surface2)
                .border(1.px, colors.line, androidx.compose.foundation.shape.CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Symbol(icon, (diameter * .44f).tpx, if (focused) colors.accent else colors.text, filled = focused)
            if (online) Box(Modifier.align(Alignment.BottomEnd).padding((diameter * .09f).px).size((diameter * .073f).px).clip(androidx.compose.foundation.shape.CircleShape).background(Color(0xFF50D890)))
        }
        BasicText(label, style = TextStyle(color = colors.text, fontFamily = Figtree, fontSize = (diameter * .105f).tpx, fontWeight = FontWeight.SemiBold), maxLines = 1)
        BasicText(meta, style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = (diameter * .068f).tpx), maxLines = 1)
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
            PillButton("Stay", Symbols.ARROW_BACK, onCancel, primary = false, initialFocus = true)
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
    // Android's SettingsTab order and glyphs; Linux adapts actions, not the design vocabulary.
    val tabs = listOf(
        "Stream" to Symbols.CAST, "Display" to Symbols.MONITOR, "Audio" to Symbols.GRAPHIC_EQ,
        "Controls" to Symbols.SPORTS_ESPORTS, "Appearance" to Symbols.APPEARANCE,
        "Covers" to Symbols.PHOTO_LIBRARY, "Devices" to Symbols.DESKTOP_WINDOWS, "About" to Symbols.INFO,
    )
    var activeTab by remember { androidx.compose.runtime.mutableStateOf("Stream") }
    val activeProfile = profiles.firstOrNull { it.id == currentProfileId } ?: profiles.firstOrNull()
    var query by remember { androidx.compose.runtime.mutableStateOf("") }
    var focusedSetting by remember(activeTab) { androidx.compose.runtime.mutableStateOf("Resolution") }
    val compactHelp = LocalStage.current.compact
    GlideFocusHost(Modifier.fillMaxSize()) {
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
            tabs.forEach { (tab, icon) -> PillButton(tab, icon, { activeTab = tab }, primary = activeTab == tab, initialFocus = tab == "Stream", focusId = "settings-tab:$tab") }
        }
        BasicTextField(query, { query = it.take(80) }, Modifier.fillMaxWidth().padding(vertical = 16.px)
            .clip(RoundedCornerShape(24.px)).glass(colors.surface).padding(16.px),
            textStyle = TextStyle(color = colors.text, fontFamily = Figtree, fontSize = 20.tpx), singleLine = true,
            decorationBox = { inner -> if (query.isEmpty()) BasicText("Search settings", style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 20.tpx)); inner() })
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(32.px)) {
        CompositionLocalProvider(LocalSettingQuery provides query, LocalSettingFocus provides { focusedSetting = it }, LocalDesktopFocusRow provides 1, LocalDesktopFocusVertical provides true) {

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 12.px),
            verticalArrangement = Arrangement.spacedBy(18.px), horizontalAlignment = Alignment.CenterHorizontally) {
            val rows: @Composable (String) -> Unit = { tab ->
                when (tab) {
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
                        SettingRow("Frame pacing", if (settings.framePacing) "On" else "Off") { onChange(settings.copy(framePacing = !settings.framePacing)) }
                        BasicText("Matches Moonlight's default (Off). Enable when the display refresh rate differs from the stream frame rate.", style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 15.tpx))
                    }
                    "Display" -> {
                        SettingsSection("WINDOW", "Display behavior")
                        SettingRow("Display mode", if (settings.fullscreen) "Fullscreen" else "Windowed") { onChange(settings.copy(fullscreen = !settings.fullscreen)) }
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
                        BasicText("DELOS loads artwork supplied by the paired host and caches it in the XDG cache directory. Optional SteamGridDB artwork uses DELOS_STEAMGRIDDB_API_KEY; IGDB uses DELOS_METADATA_URL. Missing credentials keep Sunshine artwork. Configure these in your launch environment; never place secrets in release files.", Modifier.widthIn(max = 850.px), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 19.tpx))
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
            androidx.compose.runtime.key(activeTab, query) { if (query.isBlank()) rows(activeTab) else tabs.forEach { rows(it.first) } }
        }
        }
        if (!compactHelp) SettingHelpPanel(focusedSetting, Modifier.width(520.px).fillMaxHeight())
        }
        if (compactHelp) SettingHelpPanel(focusedSetting, Modifier.fillMaxWidth().height(180.px))
        CompositionLocalProvider(LocalDesktopFocusRow provides 2) {
        Row(Modifier.fillMaxWidth().padding(top = 12.px), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            BasicText("A  Select     ·     ← →  Change value     ·     Esc  Back", style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 15.tpx))
            PillButton("Back", Symbols.ARROW_BACK, onBack, primary = false)
        }
        }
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
    val query = LocalSettingQuery.current
    if (!settingMatches(label, value, query)) return
    val onSettingFocus = LocalSettingFocus.current
    val colors = LocalDelosColors.current
    var focused by remember { androidx.compose.runtime.mutableStateOf(false) }
    val shape = RoundedCornerShape(24.px)
    Row(Modifier.fillMaxWidth(.82f)
        .desktopFocus("setting:$label", onClick, onFocus = { focused = it; if (it) onSettingFocus(label) })
        .glideFocusTarget(focused)
        .clickable(onClick = onClick).clip(shape)
        .glass(if (focused) colors.accent.copy(alpha = .17f) else colors.surface)
        .border(1.px, colors.line, shape)
        .padding(horizontal = 26.px, vertical = 20.px),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.px)) {
        BasicText(label, Modifier.weight(1f), style = TextStyle(color = colors.text, fontFamily = Figtree, fontSize = 22.tpx))
        if (label == "Bitrate") BitrateImpact(value)
        BasicText(value, style = TextStyle(color = if (focused) colors.accent else colors.text2, fontFamily = Figtree, fontSize = 22.tpx, fontWeight = FontWeight.SemiBold))
        Symbol(Symbols.ARROW_FORWARD, 22.tpx, colors.text2)
    }
}

@Composable
fun HostDesktopContent(host: LinuxDiscoveredHost, onPair: () -> Unit, onApps: () -> Unit, onBack: () -> Unit) {
    val colors = LocalDelosColors.current
    CenterColumn(gap = 18f) {
        FlowHeading("PC SELECTED", host.name)
        FlowMessage("${host.addresses.joinToString(" · ")}  ·  GameStream port ${host.port}")
        Row(horizontalArrangement = Arrangement.spacedBy(16.px)) {
            PillButton("Pair with PIN", Symbols.DIALPAD, onPair, primary = !host.paired, initialFocus = !host.paired)
            PillButton("View apps", Symbols.DESKTOP_APP, onApps, primary = host.paired, initialFocus = host.paired)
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
    presentation: LibraryPresentation? = null,
) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val libraryLayout = remember(stage.stageWidth, stage.stageHeight, stage.safe.top, stage.safe.bottom) {
        libraryLayout(stage)
    }
    val coverScale = libraryLayout.coverScale
    val selected = apps.firstOrNull { it.id == selectedAppId }
    var showProfiles by remember { androidx.compose.runtime.mutableStateOf(false) }
    val reducedMotion = LocalReducedMotion.current
    val selectedImage = presentation?.images?.get("hero") ?: selected?.let { artworkByAppId[it.id] }
    val hue = selected?.let { ((it.name.hashCode() and 0x7fffffff) % 360).toFloat() } ?: colors.accentHue
    GlideFocusHost(Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxSize().background(colors.bg)) {
        if (selectedImage != null) {
            Crossfade(selectedImage, animationSpec = tween(if (reducedMotion) 0 else 480), label = "selectedGameHero") { image ->
                Image(image, "${selected?.name ?: "Game"} selected game background", Modifier.fillMaxSize().blur((if (presentation?.images?.containsKey("hero") == true) 0 else 12).px).graphicsLayer { alpha = .60f }, contentScale = ContentScale.Crop)
            }
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = .12f), .42f to colors.bg.copy(alpha = .38f), 1f to colors.bg.copy(alpha = .82f))))
        Box(Modifier.fillMaxSize().drawBehind {
            drawRect(Brush.radialGradient(0f to hsl(hue, 78f, 32f, .24f), 1f to Color.Transparent,
                center = androidx.compose.ui.geometry.Offset(size.width * .34f, size.height * .28f), radius = size.width * .72f))
        })
        Column(Modifier.fillMaxSize().padding(horizontal = Compact.SIDE.px)) {
            Row(Modifier.fillMaxWidth().padding(top = stage.safe.top.px).height(Compact.STATUS_BAR.px), verticalAlignment = Alignment.CenterVertically) {
                BasicText("DELOS", style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 25.tpx, letterSpacing = .1.em))
                BasicText("  /  ${host.name.uppercase()}", Modifier.padding(start = 14.px), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 16.tpx, letterSpacing = .08.em))
                Spacer(Modifier.weight(1f))
                BasicText("${apps.size} GAMES", style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 15.tpx, fontWeight = FontWeight.SemiBold))
            }
            Spacer(Modifier.height((libraryLayout.titleTop - libraryLayout.statusBottom).coerceAtLeast(0f).px))
            if (selected != null) {
                Box(Modifier.fillMaxWidth().height(libraryLayout.titleBox.px), contentAlignment = Alignment.CenterStart) {
                    val titleSize = when {
                        selected.name.length > 22 -> 44f
                        selected.name.length > 13 -> 50f
                        else -> 60f
                    }
                    val logo = presentation?.images?.get("logo")
                    if (logo != null) Image(logo, selected.name, Modifier.fillMaxWidth(.6f).fillMaxHeight().padding(vertical = 10.px), contentScale = ContentScale.Fit)
                    else BasicText(selected.name, Modifier.fillMaxWidth(.8f), maxLines = 1,
                        style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.Bold,
                            fontSize = titleSize.tpx, lineHeight = 1.05.em, letterSpacing = (-.01).em))
                }
            } else Box(Modifier.fillMaxWidth().height(libraryLayout.titleBox.px), contentAlignment = Alignment.CenterStart) {
                if (loading) FlowMessage("Verifying the paired PC and loading its library…")
                else if (apps.isEmpty()) FlowHeading("GAME LIBRARY", host.name)
            }
            Spacer(Modifier.height(libraryLayout.titleGap.px))
            Row(Modifier.fillMaxWidth().height(libraryLayout.infoHeight.px), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.px)) {
                if (selected != null) {
                    if (selected.id == runningAppId || (runningAppUuid.isNotBlank() && selected.uuid == runningAppUuid)) HomeBadge("RUNNING", colors.accent2)
                    else HomeBadge("GAMESTREAM LIBRARY", colors.accent2)
                    BasicText(presentation?.detail?.take(160)?.takeIf { it.isNotBlank() } ?: host.displayName, style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 16.tpx), maxLines = 1)
                }
                if (status != null) BasicText(status, Modifier.weight(1f, fill = false), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 15.tpx), maxLines = 2)
                if (streamStopping) FlowMessage("Disconnecting from the stream; keeping the host application running…")
            }
            Spacer(Modifier.height(libraryLayout.chipsGap.px))
            if (apps.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().height((libraryLayout.coverHeight + 2f * libraryLayout.ringReach).px)
                    .horizontalScroll(rememberScrollState()).padding(vertical = libraryLayout.ringReach.px, horizontal = libraryLayout.ringReach.px),
                    horizontalArrangement = Arrangement.spacedBy(com.limelight.shell.screens.HomeCompact.coverGap(coverScale).px), verticalAlignment = Alignment.Bottom) {
                    apps.forEachIndexed { index, app ->
                        key(host.key, app.id) {
                        GameLibraryTile(
                            host, app, selected = app.id == selectedAppId,
                            running = app.id == runningAppId || (runningAppUuid.isNotBlank() && app.uuid == runningAppUuid),
                            artwork = (if (app.id == selectedAppId && index == 0) presentation?.images?.get("wide") else null) ?: artworkByAppId[app.id] ?: (if (app.id == selectedAppId) presentation?.images?.get("cover") else null), initialFocus = index == (apps.indexOfFirst { it.id == selectedAppId }.takeIf { it >= 0 } ?: 0), index = index, coverScale = coverScale,
                            onFocus = { onSelectApp(app.id) },
                            onActivate = { onLaunch(app, LinuxGameStreamTransport.ExistingGameAction.ASK) },
                        )
                        }
                    }
                }
            } else if (!loading) PillButton("Retry loading apps", Symbols.REFRESH, onRetry, primary = true, initialFocus = true)
            Spacer(Modifier.height(libraryLayout.hintGap.coerceAtLeast(0f).px))
            CompositionLocalProvider(LocalDesktopFocusRow provides 2) {
            Row(Modifier.fillMaxWidth().height(Compact.HINT_BAR.px), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.px)) {
                    Symbol(Symbols.PAD_XBOX_A, 22.tpx, colors.accent2)
                    BasicText("Launch", style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 14.tpx))
                    BasicText("·  ← → Browse  ·  ↑ ↓ Navigate", style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 14.tpx))
                    Symbol(Symbols.PAD_XBOX_B, 22.tpx, colors.accent2)
                    BasicText("Back  /  Esc", style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 14.tpx))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.px)) {
                    if (apps.isNotEmpty() && !loading) PillButton("Refresh", Symbols.REFRESH, onRetry, primary = false)
                    PillButton("Back", Symbols.ARROW_BACK, onBack, primary = false)
                }
            }
        }
        }
        // Logical row order is independent of composition and asynchronous library updates.
        Row(Modifier.align(Alignment.TopCenter).padding(top = 38.px), horizontalArrangement = Arrangement.spacedBy(18.px), verticalAlignment = Alignment.CenterVertically) {
            HomeNavAction(Symbols.SETTINGS, "Settings", onSettings)
            HomeNavAction(Symbols.ACCOUNT_CIRCLE, profiles.firstOrNull { it.id == currentProfileId }?.name ?: "Profile") { showProfiles = true }
            HomeNavAction(Symbols.DESKTOP_WINDOWS, "Devices", onDevices)
        }
    }
    if (showProfiles) DesktopOverlay(onDismissRequest = { showProfiles = false }) {
        DesktopFocusScope(onDismiss = { showProfiles = false }) {
        Column(Modifier.width(560.px).clip(RoundedCornerShape(24.dp)).background(colors.surface2).padding(32.px),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.px)) {
            FlowHeading("PROFILES", "Choose a player")
            profiles.forEach { profile ->
                PillButton(profile.name, if (profile.id == currentProfileId) Symbols.CHECK else Symbols.ACCOUNT_CIRCLE, {
                    onSelectProfile(profile)
                    showProfiles = false
                }, primary = profile.id == currentProfileId, initialFocus = profile.id == (currentProfileId ?: profiles.firstOrNull()?.id), focusId = "profile:${profile.id}")
            }
            PillButton("Close", Symbols.CLOSE, { showProfiles = false })
        }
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
        DesktopOverlay(onDismissRequest = onDismissSwitch) {
            DesktopFocusScope(onDismiss = onDismissSwitch) {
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
}
}

@Composable
private fun HomeNavAction(icon: String, label: String, onClick: () -> Unit) {
    val colors = LocalDelosColors.current
    var focused by remember { androidx.compose.runtime.mutableStateOf(false) }
    Row(
        Modifier.desktopFocus(label, onClick, row = -1, onFocus = { focused = it })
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
    coverScale: Float,
    initialFocus: Boolean,
    index: Int,
    onFocus: () -> Unit,
    onActivate: () -> Unit,
) {
    val colors = LocalDelosColors.current
    val hue = ((app.name.hashCode() and 0x7fffffff) % 360).toFloat()
    var cardFocused by remember { androidx.compose.runtime.mutableStateOf(false) }
    val k = stageUnit()
    val focusScale by animateFloatAsState(if (selected && !LocalReducedMotion.current) 1.055f else 1f, tween(Motion.FOCUS, easing = EaseSpring), label = "gameCoverFocus")
    Box(
        Modifier.width(((if (index == 0) com.limelight.shell.screens.HomeCompact.WIDE else com.limelight.shell.screens.HomeCompact.TILE) * coverScale).px)
            .height((com.limelight.shell.screens.HomeCompact.COVER_HEIGHT * coverScale).px)
            .desktopFocus("app:${app.id}", onActivate, row = 1, column = index, preferred = initialFocus,
                onFocus = { cardFocused = it; if (it) onFocus() })
            .clickable(onClick = onActivate)
            .graphicsLayer { scaleX = focusScale; scaleY = focusScale }
            .glideFocusTarget(cardFocused)
            .clip(RoundedCornerShape(22.px))
            .then(if (selected) Modifier else Modifier.border(1.dp, colors.line, RoundedCornerShape(22.px))),
    ) {
        if (artwork == null) {
            PlaceholderArt(
                hue = hue, hue2 = (hue + 35f) % 360f, icon = Symbols.SPORTS_ESPORTS,
                modifier = Modifier.fillMaxSize(), glyphSize = 180f * coverScale, glyphAlpha = .22f,
                title = app.name, titleSize = (if (index == 0) 31f else 23f) * coverScale,
                titleInset = 22f * coverScale, titleBottom = 28f * coverScale, titleFit = true,
            )
        } else {
            Image(artwork, contentDescription = "${app.name} box art from ${host.name}", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        if (running) {
            Box(Modifier.align(Alignment.TopStart).padding(12.px).clip(RoundedCornerShape(8.dp)).background(colors.accent).padding(horizontal = 10.px, vertical = 5.px)) {
                BasicText("RUNNING", style = TextStyle(color = colors.bg, fontFamily = Figtree, fontSize = 12.tpx, fontWeight = FontWeight.Bold))
            }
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
        DesktopOverlay(onDismissRequest = { showQuitConfirmation = false }) {
            DesktopFocusScope(onDismiss = { showQuitConfirmation = false }) {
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
