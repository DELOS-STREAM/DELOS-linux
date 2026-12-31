package com.limelight.shell

import com.limelight.shell.screens.settingsBehind
import com.limelight.shell.settings.SettingsTab
import com.limelight.shell.side.PlatformSide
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
        val at = state.settings(PlatformSide.PLAYSTATION)
        at.open("ps_video_queue")
        state.navigate(Screen.PsSettingsSearch(true))
        state.back()
        assertEquals(Screen.PsSettings(true), state.screen)
        assertEquals("ps_video_queue", at.focus)
    }

    @Test
    fun aConsolesSettingsComeBackToTheRowAScreenWasOpenedFromAndStartAnewFromTheStartScreen() {
        val state = ShellState(Screen.Start)
        state.navigate(Screen.XboxSettings())
        val at = state.settings(PlatformSide.XBOX)
        at.open("checkbox_usb_bind_all")
        assertEquals(SettingsTab.CONTROLS to true, at.tab to at.place.advanced)
        state.navigate(Screen.DeviceBenchmark(back = Screen.XboxSettings()))
        state.navigate(Screen.XboxSettings())
        assertEquals("checkbox_usb_bind_all", at.focus)
        state.navigate(Screen.XboxSettings("xbox_sign_in"))
        assertEquals(SettingsTab.ACCOUNT, at.tab)
        assertEquals("another platform's settings stand where they stood", SettingsTab.STREAM, state.settings(PlatformSide.PC).tab)
        state.back()
        state.navigate(Screen.XboxSettings())
        assertEquals(SettingsTab.STREAM to null, at.tab to at.focus)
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

    @Test
    fun theTouchControlsPreviewIsThatOfTheSettingsItWasOpenedFrom() {
        for (settings in listOf(Screen.Settings, Screen.PsSettings(false), Screen.XboxSettings()))
            assertEquals(settings, settingsBehind(Screen.OscPreview(Screen.DebugInfo(settings))))
        assertEquals("Debug info over the start screen", Screen.Settings, settingsBehind(Screen.OscPreview(Screen.DebugInfo(Screen.Start))))
    }
}
