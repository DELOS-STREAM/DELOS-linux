package com.limelight.shell.companion

import com.limelight.nvstream.http.ComputerDetails
import com.limelight.nvstream.http.NvApp
import com.limelight.shell.Screen
import com.limelight.shell.data.App
import com.limelight.shell.data.Pc
import com.limelight.shell.ps.PsPairStep
import com.limelight.shell.side.PlatformSide
import org.junit.Assert.assertEquals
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
        Screen.CreateProfile(false, null), Screen.PairPc(Screen.Start), Screen.DebugInfo(), Screen.ReportCode(com.limelight.diag.ReportCode("u", draft = true), Screen.Start), Screen.DeviceDetails(), Screen.OscPreview(Screen.DebugInfo()), Screen.GameSettings(pc, app), Screen.Artwork(pc, app),
        Screen.Pin("pc-1", "Gaming PC", null, Screen.Start), Screen.PsSettings(true), Screen.PsSettings(false),
        Screen.PsSettingsSearch(true), Screen.PairPs(PsPairStep.Find, Screen.Start),
        Screen.Xbox(com.limelight.shell.xbox.XboxStep.Consoles, Screen.Start), Screen.XboxSettings(), Screen.XboxSettingsSearch, Screen.XboxCloud,
    )

    @Test fun everyRouteOfTheShellIsListed() {
        // Screen's direct subclasses listed here: 23 data objects and classes, Boot twice
        val kinds = routes.map { it::class }.toSet()
        assertEquals(23, kinds.size)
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

    @Test fun aConsolesScreensWearItsSidesLookAndTheOthersNever() {
        fun sideOf(screen: Screen) = when (screen) {
            is Screen.PairPs, is Screen.PsSettings, is Screen.PsSettingsSearch -> PlatformSide.PLAYSTATION
            is Screen.Xbox, is Screen.XboxSettings, Screen.XboxSettingsSearch, Screen.XboxCloud -> PlatformSide.XBOX
            else -> PlatformSide.PC
        }
        for (shown in PlatformSide.entries) {
            // A PC's screens stay a PC's even while the start screen is left on a console's side
            routes.filter { it != Screen.Start }.forEach { assertEquals("$it", sideOf(it), companionSide(it, shown)) }
            assertEquals(shown, companionSide(Screen.Start, shown))
            assertEquals(shown, FallbackPage(ShellContext(null, welcome = false, side = shown)).side)
        }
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
