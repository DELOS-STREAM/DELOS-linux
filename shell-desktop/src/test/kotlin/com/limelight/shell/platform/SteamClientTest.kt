package com.limelight.shell.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SteamClientTest {
    @Test
    fun `a launch from Steam is known in desktop mode, Big Picture and Game Mode`() {
        assertTrue(SteamClient.running(mapOf("SteamGameId" to "12345678")))
        assertTrue(SteamClient.running(mapOf("SteamTenfoot" to "1")))
        assertTrue(SteamClient.running(mapOf("XDG_CURRENT_DESKTOP" to "gamescope")))
        assertTrue(SteamClient.running(mapOf("GAMESCOPE_WAYLAND_DISPLAY" to "gamescope-0")))
    }

    @Test
    fun `a plain desktop start is not under Steam`() {
        assertFalse(SteamClient.running(mapOf("XDG_CURRENT_DESKTOP" to "KDE", "SteamAppId" to "0")))
        assertFalse(SteamClient.running(emptyMap()))
    }

    @Test
    fun `links open in Steam's overlay browser`() {
        assertEquals("steam://openurl/https://github.com/x", SteamClient.openUrlAddress("https://github.com/x"))
    }
}
