package com.limelight.shell.side

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.limelight.R
import com.limelight.shell.platform.Intent
import com.limelight.shell.playStationConsoleExtra
import com.limelight.shell.ps.PLAYSTATION_SUPPORTED
import com.limelight.shell.ps.PlayStationBackground
import com.limelight.shell.ps.PLAYSTATION_TUNNEL
import com.limelight.shell.ps.playStationColors
import com.limelight.shell.ps.playStationStatsColors
import com.limelight.shell.settings.Appearance
import com.limelight.shell.ui.DelosColors
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.SystemHues
import com.limelight.shell.ui.TunnelColours
import com.limelight.shell.ui.delosColors
import com.limelight.shell.ui.overVideo
import com.limelight.shell.xbox.XBOX_BUILT
import com.limelight.shell.xbox.XBOX_CLOUD_SUPPORTED
import com.limelight.shell.xbox.XBOX_CONSOLE_EXTRA
import com.limelight.shell.xbox.XBOX_SUPPORTED
import com.limelight.shell.xbox.XboxBackground
import com.limelight.shell.xbox.XBOX_TUNNEL
import com.limelight.shell.xbox.xboxColors

/**
 * The sides of the start screen, from left to right, and everything their looks differ in: the tab's [logo] and [label], the [notice]
 * under the settings pill (a console's is its trademark and non-affiliation notice), the palette ([colors]; over a stream's video
 * [videoColors] and [statsColors]) and the [background]. What a side's screens hold is its own.
 */
enum class PlatformSide(
    val logo: String,
    @StringRes val label: Int,
    @StringRes val notice: Int,
    private val palette: (Appearance, SystemHues?) -> DelosColors,
    private val stats: ((Appearance, SystemHues?) -> DelosColors)? = null,
    /** The side's own background in place of the player's; null: the player's. It fades in over the sides left of it, so it is opaque. */
    internal val background: (@Composable (Appearance, Modifier) -> Unit)? = null,
    /** The [background] is a whole picture of its own: the shell's vignette does not darken it. */
    internal val overVignette: Boolean = false,
    /** What a TV's loader shows for a stream of this side: a console's logo, a gamepad for a game of a PC. */
    val loaderIcon: String = logo,
    /** The launch tunnel in colours of the side's own; null: in the player's palette. */
    private val tunnel: TunnelColours? = null,
    /** The scenes between the shell and a stream (its loader, its exit) are dark in the light theme too (docs/DESIGN_SYSTEM.md, C3). */
    private val darkPassage: Boolean = false,
    /** The device in its lists and on the Companion Screen. */
    val deviceIcon: String,
) {
    /** The PCs, in the palette the player picked. */
    PC(Symbols.DESKTOP_WINDOWS, R.string.ps_mode_pc, R.string.devices_start_notice, ::delosColors,
        loaderIcon = Symbols.SPORTS_ESPORTS, deviceIcon = Symbols.DESKTOP_WINDOWS),

    /** The PlayStation consoles: DELOS in PlayStation blue, in the player's dark or light theme. */
    PLAYSTATION(
        Symbols.PLAYSTATION_MARK, R.string.ps_mode_playstation, R.string.ps_notice,
        palette = { appearance, _ -> playStationColors(appearance.dark) }, stats = { _, _ -> playStationStatsColors() },
        background = { appearance, modifier -> PlayStationBackground(appearance.dark, appearance.reducedMotion, modifier) },
        tunnel = PLAYSTATION_TUNNEL, darkPassage = true, deviceIcon = Symbols.CONSOLE_PS5,
    ),

    /** The XBOX consoles: DELOS in XBOX green, in the player's dark or light theme. */
    XBOX(
        Symbols.XBOX_MARK, R.string.xbox_name, if (XBOX_CLOUD_SUPPORTED) R.string.xbox_notice else R.string.xbox_notice_console,
        palette = { appearance, _ -> xboxColors(appearance.dark) },
        background = { appearance, modifier -> XboxBackground(appearance, modifier) }, overVignette = true,
        tunnel = XBOX_TUNNEL, darkPassage = true, deviceIcon = Symbols.CONSOLE_XBOX,
    );

    fun colors(appearance: Appearance, systemHue: SystemHues?): DelosColors = palette(appearance, systemHue)

    /** What is drawn over a stream's video is dark in every theme ([com.limelight.shell.ui.overVideoColors]). */
    fun videoColors(appearance: Appearance, systemHue: SystemHues?): DelosColors = palette(appearance.copy(dark = true), systemHue).overVideo()

    /**
     * The colours of the scenes that lead into a stream and out of it (the loader, the exit): the theme's, except a console's, whose tunnel
     * of light opens into the video and stays dark in both themes (PlayStation: owner, 2026-12-27). Where a tunnel runs ([tunnel]) it is
     * dark on every side.
     */
    fun passageColors(appearance: Appearance, systemHue: SystemHues?, tunnel: Boolean = false): DelosColors =
        colors(if (darkPassage || tunnel) appearance.copy(dark = true) else appearance, systemHue)

    /** What the launch tunnel is painted with, where the passage wears [colors] ([passageColors]). */
    fun tunnelColours(colors: DelosColors): TunnelColours = tunnel ?: TunnelColours.of(colors)

    /** The statistics overlays' colours in a stream of this side. */
    fun statsColors(appearance: Appearance, systemHue: SystemHues?): DelosColors = stats?.invoke(appearance, systemHue) ?: videoColors(appearance, systemHue)

    companion object {
        private val bySwitches = List(4) { bits -> entries.filter { it == PC || it == PLAYSTATION && bits and 1 != 0 || it == XBOX && bits and 2 != 0 } }

        /** The sides a build with these switches has. */
        internal fun shown(playStation: Boolean, xbox: Boolean): List<PlatformSide> = bySwitches[(if (playStation) 1 else 0) or (if (xbox) 2 else 0)]

        /** The sides this app shows now. */
        internal val shown: List<PlatformSide> get() = shown(PLAYSTATION_SUPPORTED, XBOX_SUPPORTED)
    }
}

/** The side the stream started with this intent belongs to. */
internal fun Intent.streamSide(): PlatformSide = when {
    hasExtra(playStationConsoleExtra) -> PlatformSide.PLAYSTATION
    XBOX_BUILT && hasExtra(XBOX_CONSOLE_EXTRA) -> PlatformSide.XBOX
    else -> PlatformSide.PC
}

/** The console the stream started with this intent plays; null for a PC's. */
internal fun Intent.streamConsole(): String? = when (streamSide()) {
    PlatformSide.PLAYSTATION -> getStringExtra(playStationConsoleExtra)
    PlatformSide.XBOX -> getStringExtra(XBOX_CONSOLE_EXTRA)
    PlatformSide.PC -> null
}
