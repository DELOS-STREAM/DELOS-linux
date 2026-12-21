package com.limelight.shell

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsBackTest {
    @Test
    fun settingsOpenedFromTheStartScreenGoBackThereThroughItsOwnPages() {
        val state = ShellState(Screen.Start)
        state.navigate(Screen.Settings)
        state.navigate(Screen.SettingsSearch)
        state.back()
        assertEquals(Screen.Settings, state.screen)
        state.back()
        assertEquals(Screen.Start, state.screen)
    }

    @Test
    fun backAtTheRootIsLeftToTheSystem() {
        val state = ShellState(Screen.Start)
        assertEquals(false, state.back())
        assertEquals(Screen.Start, state.screen)
    }

    @Test
    fun playStationSearchGoesBackToTheTabAndRowItWasOpenedFrom() {
        val state = ShellState(Screen.Start)
        state.navigate(Screen.PsSettings(true))
        state.navigate(Screen.PsSettingsSearch(true, "NETWORK", "ps_video_queue"))
        state.back()
        assertEquals(Screen.PsSettings(true, "NETWORK", "ps_video_queue"), state.screen)
    }

    @Test
    fun settingsOpenedFromADashboardGoBackToIt() {
        val state = ShellState(Screen.Start)
        state.navigate(Screen.Settings)
        state.back()
        state.navigate(Screen.Home)
        state.navigate(Screen.Settings)
        state.back()
        assertEquals(Screen.Home, state.screen)
    }
}
