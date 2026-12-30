package com.limelight.shell

import com.limelight.shell.ui.BarReach
import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenBarReachTest {
    @Test
    fun screensWhoseBarShowsPillsKeepTheirPlace() {
        for (s in listOf(Screen.Home, Screen.Settings, Screen.Profile, Screen.Devices, Screen.Start, Screen.PsSettings(true), Screen.PsSettingsSearch(false)))
            assertEquals("$s", BarReach.PILLS, s.barReach(windowControls = false))
    }

    @Test
    fun aScreenThatGoesBackReservesTheBackButtonWhetherOrNotItShowsNow() {
        for (s in listOf(Screen.SettingsSearch, Screen.DebugInfo(), Screen.DeviceDetails(), Screen.CreateProfile(editing = true, back = Screen.Profile)))
            assertEquals("$s", BarReach.BACK, s.barReach(windowControls = false))
    }

    @Test
    fun onlyTheBrandWhereNothingElseCanShow() {
        val first = Screen.CreateProfile(editing = false, back = null)
        assertEquals(BarReach.BRAND, first.barReach(windowControls = false))
        // A desktop window's buttons sit in the bar on every screen
        assertEquals(BarReach.BACK, first.barReach(windowControls = true))
    }
}
