// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import com.limelight.desktop.storage.LinuxProfile
import com.limelight.shell.ui.*

/** Desktop adapter of DeviceScreens.ProfileChip: original avatar assets and 68px pill. */
@Composable
fun ProfileChip(profile: LinuxProfile?, onClick: () -> Unit) {
    val c = LocalDelosColors.current
    val slugs = listOf("sailor", "voyager", "player", "fox", "spark", "calm", "knight", "robot", "cat", "wizard", "racer", "ghost", "owl", "hacker", "wolf", "dragon")
    Row(Modifier.height(68.px).desktopFocus("start-profile", onClick, row = -1)
        .clickable(onClick = onClick).clip(CircleShape).glass(c.surface).border(1.px, c.line, CircleShape)
        .padding(start = 6.px, end = 26.px), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.px)) {
        Image(painterResource("avatars/${slugs[(profile?.avatar ?: 0).coerceIn(0,15)]}.webp"), null,
            Modifier.size(56.px).clip(CircleShape).background(c.surface2), contentScale = ContentScale.Fit)
        BasicText(profile?.name ?: "Player", style = TextStyle(color = c.text, fontFamily = Figtree, fontSize = 24.tpx, fontWeight = FontWeight.SemiBold))
        Symbol(Symbols.EXPAND_MORE, 28.tpx, c.text3)
    }
}

/** Shell layer, rather than a separate decorated desktop window. Modal focus restores on disposal. */
@Composable
fun DesktopOverlay(onDismissRequest: () -> Unit, content: @Composable () -> Unit) {
    val c = LocalDelosColors.current
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .45f)).clickable(onClick = onDismissRequest), contentAlignment = Alignment.CenterEnd) {
        Box(Modifier.padding(32.px).clip(RoundedCornerShape(28.px)).glass(c.surface).clickable { }) {
            DesktopFocusScope(onDismiss = onDismissRequest) { content() }
        }
    }
}

internal val LocalSettingQuery = staticCompositionLocalOf { "" }
internal val LocalSettingFocus = staticCompositionLocalOf<(String) -> Unit> { {} }
internal fun settingMatches(label: String, value: String, query: String) =
    query.isBlank() || "$label $value".contains(query.trim(), ignoreCase = true)

internal fun settingHelp(label: String): String = when (label) {
    "Resolution" -> DelosStrings["help_list_resolution"]
    "Frame rate" -> DelosStrings["help_list_fps"]
    "Bitrate" -> DelosStrings["help_seekbar_bitrate_kbps"]
    "Audio channels" -> DelosStrings["help_list_audio_config"]
    "Decoder" -> "Automatic prefers compatible hardware decoding. Software decoding uses the CPU and can increase load."
    "Display mode" -> "F11 and this setting share the saved fullscreen preference. The chosen mode is restored after streaming."
    "Frame pacing" -> "Uses the unchanged Moonlight worker pacing option. Match the stream rate to the display; compare smoothness on your hardware."
    "Codec" -> "H.264 and HEVC require compatible host and decoder support. Applied to the next stream."
    else -> "Choose $label for this profile. Appearance changes affect the DELOS shell; streaming changes apply to the next session."
}

/** SettingsScreen's 520px right help panel / compact bottom dock adaptation. */
@Composable
internal fun SettingHelpPanel(label: String, modifier: Modifier) {
    val c = LocalDelosColors.current
    Column(modifier.clip(RoundedCornerShape(28.px)).glass(c.surface).padding(24.px).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.px)) {
        Symbol(Symbols.INFO, 32.tpx, c.accent2)
        BasicText(label, style = TextStyle(color = c.text, fontFamily = Unbounded, fontSize = 24.tpx))
        BasicText(settingHelp(label), style = TextStyle(color = c.text2, fontFamily = Figtree, fontSize = 22.tpx))
    }
}

/** Same qualitative network buckets as Android SettingsImpact.networkLevel; not a hardware measurement. */
internal fun bitrateImpactBars(mbps: Int): Int = if (mbps < 50) 1 else if (mbps < 150) 2 else 3

@Composable
internal fun BitrateImpact(value: String) {
    val c = LocalDelosColors.current
    val bars = bitrateImpactBars(value.substringBefore(' ').toIntOrNull() ?: return)
    Row(horizontalArrangement = Arrangement.spacedBy(5.px), verticalAlignment = Alignment.CenterVertically) {
        Symbol(Symbols.WIFI, 16.tpx, c.accent2)
        repeat(3) { index -> Box(Modifier.width(5.px).height((8 + index * 4).px).background(if (index < bars) c.accent2 else c.text3.copy(alpha = .25f))) }
    }
}
