package com.limelight.shell.platform

import com.limelight.shell.settings.DeviceDetails
import kotlin.test.Test
import kotlin.test.assertEquals

/** The Linux computer's name and system as Device details shows them: the Steam Deck by its board, SteamOS with its version. */
class DesktopDeviceDetailsTest {
    private val s = DeviceDetails.SEPARATOR

    @Test
    fun `a Steam Deck is named by its board`() {
        assertEquals("Steam Deck", computerName("Valve", "Jupiter"))
        assertEquals("Steam Deck OLED", computerName("Valve", "Galileo"))
    }

    @Test
    fun `SteamOS shows its version, a name with a number stays as it is`() {
        val steamOs = "NAME=\"SteamOS\"\nPRETTY_NAME=\"SteamOS\"\nVERSION_CODENAME=holo\nID=steamos\nID_LIKE=arch\nVERSION_ID=3.7.13\nBUILD_ID=20250630.1"
        assertEquals("SteamOS 3.7.13${s}Linux", platformName(steamOs))
        assertEquals("Ubuntu 24.04.1 LTS${s}Linux", platformName("PRETTY_NAME=\"Ubuntu 24.04.1 LTS\"\nVERSION_ID=\"24.04\""))
        assertEquals("Arch Linux", platformName("NAME=\"Arch Linux\"\nPRETTY_NAME=\"Arch Linux\"\nBUILD_ID=rolling"))
        assertEquals("Linux", platformName(null))
    }
}
