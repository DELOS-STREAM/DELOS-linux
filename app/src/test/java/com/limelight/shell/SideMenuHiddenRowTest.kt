package com.limelight.shell

import com.limelight.nvstream.http.ComputerDetails
import com.limelight.nvstream.http.NvApp
import com.limelight.shell.data.App
import com.limelight.shell.data.Library
import com.limelight.shell.data.Pc
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When the side menu offers "Show hidden apps" ([showsHiddenRow]): over a PC's library with something hidden, never on the start
 * screen, where no library is shown even while the last PC's cached list is loaded (owner, 2026-12-13).
 */
class SideMenuHiddenRowTest {
    private fun pc(online: Boolean) = Pc("pc-1", "Gaming PC", "SERVER", online, true, 0, false, ComputerDetails())
    private fun ready(online: Boolean = true, hidden: Set<Int> = setOf(2)) =
        Library.Ready(pc(online), listOf(App(1, "A", false, false, NvApp())), hidden, -1)

    @Test
    fun theStartScreenHasNoRowEvenWithACachedLibraryOrTheSwitchOn() {
        assertFalse(showsHiddenRow(Screen.Start, ready(), showHidden = false))
        assertFalse(showsHiddenRow(Screen.Start, ready(online = false), showHidden = true))
    }

    @Test
    fun withoutALoadedLibraryThereIsNoRow() {
        for (library in listOf(Library.Loading, Library.NoPc, Library.Offline(pc(false)))) {
            assertFalse("$library", showsHiddenRow(Screen.Home, library, showHidden = true))
        }
    }

    @Test
    fun theLibraryAndTheScreensOverItShowItWhileAGameIsHiddenOrTheSwitchIsOn() {
        for (screen in listOf(Screen.Home, Screen.Settings, Screen.Profile, Screen.Devices)) {
            assertTrue("$screen", showsHiddenRow(screen, ready(), showHidden = false))
            assertTrue("$screen", showsHiddenRow(screen, ready(hidden = emptySet()), showHidden = true))
            assertFalse("$screen", showsHiddenRow(screen, ready(hidden = emptySet()), showHidden = false))
        }
    }

    @Test
    fun aFullScreenFlowHasNoRow() {
        assertFalse(showsHiddenRow(Screen.PairPc(back = null), ready(), showHidden = true))
    }
}
