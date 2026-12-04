package com.limelight.shell.platform

/**
 * Steam around DELOS for Linux: launched from Steam (a non-Steam game shortcut, Big Picture, the Steam Deck's Game Mode), where
 * there may be no desktop browser or text editor to show anything in, but Steam's own overlay browser is (steam://openurl/).
 */
object SteamClient {
    /**
     * Whether Steam started DELOS: Steam sets SteamGameId / SteamAppId for every game it starts (a non-Steam shortcut too),
     * SteamGamepadUI / SteamTenfoot in Big Picture, and Game Mode runs in gamescope.
     */
    fun running(env: Map<String, String> = System.getenv()): Boolean =
        listOf("SteamGameId", "SteamAppId").any { !env[it].isNullOrBlank() && env[it] != "0" } ||
            env["SteamGamepadUI"] == "1" || env["SteamTenfoot"] == "1" ||
            !env["GAMESCOPE_WAYLAND_DISPLAY"].isNullOrBlank() || env["XDG_CURRENT_DESKTOP"].equals("gamescope", ignoreCase = true)

    /** The steam:// address that opens [url] in Steam's overlay browser. */
    fun openUrlAddress(url: String): String = "steam://openurl/$url"

    /** Hands [url] (a steam:// address) to the running Steam client; false when `steam` could not be started. */
    fun open(url: String): Boolean = runCatching {
        ProcessBuilder("steam", url).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
    }.isSuccess
}
