package com.limelight.shell.settings

import com.limelight.R
import com.limelight.shell.Screen

/**
 * The profile's switch for Discord's Rich Presence (DELOS-private#8): while on, a desktop DELOS shows on the player's Discord profile
 * where in DELOS the player is ([DiscordPlace]) or the game streamed (DELOS for Linux: linux-desktop `discord/DiscordPresence`). On by
 * default (owner, 2026-12-20); the row shows only where [discordPresenceAvailable].
 */
const val DISCORD_PRESENCE_KEY = "ui_discord_presence"

/**
 * Where in DELOS the player is, as Discord shows it outside a stream ("Playing DELOS · Adjusting the settings"; owner, 2026-12-20:
 * what DELOS is doing and where), with the line's text.
 */
enum class DiscordPlace(val text: Int) {
    LIBRARY(R.string.discord_presence_library),
    START(R.string.discord_presence_start),
    SETTINGS(R.string.discord_presence_settings),
    PAIRING(R.string.discord_presence_pairing),
    SETUP(R.string.discord_presence_setup),
}

/** The [DiscordPlace] of [screen]: the library and a game's pages, the start, settings of every kind, pairing, the first start. */
fun discordPlace(screen: Screen): DiscordPlace = when (screen) {
    Screen.Start, Screen.Devices -> DiscordPlace.START
    Screen.Settings, Screen.SettingsSearch, Screen.Profile, Screen.PhoneKey, is Screen.ReportCode, is Screen.DebugInfo, is Screen.DeviceDetails, is Screen.OscPreview,
    is Screen.PsSettings, is Screen.PsSettingsSearch, is Screen.XboxSettings, Screen.XboxSettingsSearch, is Screen.GameSettings -> DiscordPlace.SETTINGS
    is Screen.PairPc, is Screen.PairPs, is Screen.Xbox, is Screen.Pin -> DiscordPlace.PAIRING
    is Screen.Boot, is Screen.Tutorial, is Screen.CreateProfile, is Screen.DeviceBenchmark -> DiscordPlace.SETUP
    Screen.Home, is Screen.Artwork, Screen.XboxCloud -> DiscordPlace.LIBRARY
}
