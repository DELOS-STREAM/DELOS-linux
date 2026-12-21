package com.limelight.shell.settings

import com.limelight.shell.Screen
import com.limelight.shell.screens.TutorialRun
import org.junit.Assert.assertEquals
import org.junit.Test

/** Where Discord says the player is outside a stream (DELOS-private#8, owner 2026-12-20). */
class DiscordPlaceTest {
    @Test fun eachKindOfScreenShowsItsPlace() {
        assertEquals(DiscordPlace.LIBRARY, discordPlace(Screen.Home))
        assertEquals(DiscordPlace.START, discordPlace(Screen.Start))
        assertEquals(DiscordPlace.START, discordPlace(Screen.Devices))
        assertEquals(DiscordPlace.SETTINGS, discordPlace(Screen.Settings))
        assertEquals(DiscordPlace.SETTINGS, discordPlace(Screen.Profile))
        assertEquals(DiscordPlace.SETTINGS, discordPlace(Screen.PsSettings(ps5 = true)))
        assertEquals(DiscordPlace.PAIRING, discordPlace(Screen.PairPc(back = Screen.Start)))
        assertEquals(DiscordPlace.SETUP, discordPlace(Screen.Boot()))
        assertEquals(DiscordPlace.SETUP, discordPlace(Screen.Tutorial(back = null, run = TutorialRun.FIRST)))
    }
}
