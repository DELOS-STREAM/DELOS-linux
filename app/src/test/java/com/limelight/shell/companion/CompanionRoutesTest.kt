package com.limelight.shell.companion

import com.limelight.nvstream.http.ComputerDetails
import com.limelight.nvstream.http.NvApp
import com.limelight.shell.Screen
import com.limelight.shell.data.App
import com.limelight.shell.data.Pc
import com.limelight.shell.ps.PsPairStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The companion is never empty (docs/DUAL_SCREEN.md): every route of the shell maps to a kind of content, and one without content of its own gets the clock.
 * `contentKind` is an exhaustive `when` over `Screen`, so a route that is added does not compile until it is placed; the list below must then name it too
 * (this test counts them).
 */
class CompanionRoutesTest {
    private val pc = Pc("pc-1", "Gaming PC", "Gaming PC", true, true, 0, false, ComputerDetails())
    private val app = App(1, "Asterfall", false, false, NvApp())

    private val routes: List<Screen> = listOf(
        Screen.Home, Screen.Settings, Screen.SettingsSearch, Screen.Profile, Screen.Devices, Screen.Start, Screen.Boot(), Screen.Boot(Screen.Settings),
        Screen.CreateProfile(false, null), Screen.PairPc(Screen.Start), Screen.DebugInfo, Screen.ReportCode(com.limelight.diag.ReportCode("u", draft = true), Screen.Start), Screen.DeviceDetails, Screen.OscPreview, Screen.GameSettings(pc, app), Screen.Artwork(pc, app),
        Screen.Pin("pc-1", "Gaming PC", null, Screen.Start), Screen.PsSettings(true), Screen.PsSettings(false),
        Screen.PsSettingsSearch(true), Screen.PairPs(PsPairStep.Find, Screen.Start),
    )

    @Test fun everyRouteOfTheShellIsListed() {
        // Screen's direct subclasses listed here: 19 data objects and classes, Boot twice
        val kinds = routes.map { it::class }.toSet()
        assertEquals(19, kinds.size)
    }

    @Test fun everyRouteHasAContentKind() {
        for (route in routes) assertTrue("$route", contentKind(route) in ContentKind.entries)
    }

    @Test fun aRouteWithoutContentOfItsOwnGetsTheClock() {
        assertTrue(routes.any { contentKind(it) == ContentKind.FALLBACK })
        val context = ShellContext(null, welcome = false)
        val page = CompanionState.Shell("PC", emptyList(), context).page
        assertEquals(FallbackPage(context), page)
        // Going from one such screen to another does not turn the page
        assertEquals(page.key, FallbackPage(context.copy(host = CompanionHostLine("PC", "Online", null))).key)
    }

    @Test fun nothingPairedGetsTheWelcomeInsteadOfTheClock() {
        assertTrue(CompanionState.Shell(null, emptyList(), ShellContext(null, welcome = true)).page is WelcomePage)
    }

    @Test fun thePlayStationScreensWearItsLookAndTheOthersNever() {
        val ps = listOf(Screen.PsSettings(true), Screen.PsSettingsSearch(false), Screen.PairPs(PsPairStep.Find, null))
        for (mode in listOf(true, false)) {
            ps.forEach { assertTrue("$it", isPlayStation(it, mode)) }
            // A PC's screens stay a PC's even while the start screen is left on its PlayStation side
            routes.filter { it !is Screen.PairPs && it !is Screen.PsSettings && it !is Screen.PsSettingsSearch && it != Screen.Start }.forEach { assertFalse("$it", isPlayStation(it, mode)) }
            assertEquals(mode, isPlayStation(Screen.Start, mode))
        }
        assertTrue(FallbackPage(ShellContext(null, welcome = false, playStation = true)).playStation)
        assertFalse(FallbackPage(ShellContext(null, welcome = false)).playStation)
    }

    @Test fun theBiggestPriorityOfThePublishedPagesWins() {
        fun page(name: String, priority: Int) = object : CompanionPage {
            override val key = name
            override val priority = priority

            @androidx.compose.runtime.Composable
            override fun Content() = Unit
        }
        val context = ShellContext(null, welcome = false)
        val game = page("game", PagePriority.GAME)
        val filter = page("filter", PagePriority.MODAL)
        val loader = page("loader", PagePriority.OVERLAY)
        val screen = page("pc", PagePriority.SCREEN)
        assertEquals(loader, chooseShellPage(listOf(game, filter, loader, screen), context))
        assertEquals(filter, chooseShellPage(listOf(game, screen, filter), context))
        assertEquals(screen, chooseShellPage(listOf(screen, game), context))
        assertEquals(game, chooseShellPage(listOf(game), context))
    }
}
