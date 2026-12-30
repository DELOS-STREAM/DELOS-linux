package com.limelight.shell.companion

import com.limelight.shell.side.PlatformSide
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import com.limelight.shell.Screen

/*
 * What the shell's companion window shows (docs/DUAL_SCREEN.md, "Companion pages"): ONE page at a time, chosen from what the screens of the shell
 * have published. A page is immutable data plus the owner-side callbacks its touch buttons run (the same paths as the controller); it draws
 * itself ([Content]) inside the companion's own stage and never reaches into the shell. A screen that publishes nothing gets the clock
 * ([FallbackPage]): the companion is never empty.
 */

/** Which published page wins when a screen and a layer over it both publish (the loader over Home, the filter sheet over the library). */
internal object PagePriority {
    /** The focused game of Home: the screen's own details. */
    const val GAME = 50

    /** What a screen publishes about its focused item. */
    const val SCREEN = 100

    /** A sheet over the screen that changes what the screen shows (the filter sheets). */
    const val MODAL = 200

    /** A launch in progress, a stream result or a problem: what the user must see first. */
    const val OVERLAY = 300
}

/** One thing the companion window can show of the shell. */
internal interface CompanionPage {
    /**
     * The identity of the page: another key turns the page ([CompanionPageTurn]), the same key is an update of the same page (a value that changed, a
     * clock) and does not.
     */
    val key: String

    val priority: Int get() = PagePriority.SCREEN

    /** Stays bright however long nobody touches it (a launch that is still going): the page that is waited at. */
    val keepsAwake: Boolean get() = false

    /** Whose page it is: a console's wears its side's colours ([CompanionLook]). */
    val side: PlatformSide get() = PlatformSide.PC

    @Composable
    fun Content()
}

/** The PC or console the shell is connected to, for the clock page: its name ([shortName] when that is too long), its status as a word and what runs on it. */
@Immutable
internal data class CompanionHostLine(val name: String, val status: String, val runningGame: String?, val shortName: String = name)

/** What the clock page and the welcome know of the shell, published next to the pages: the connected device, whether anything is paired at all, whose world it is. */
@Immutable
internal data class ShellContext(
    val host: CompanionHostLine?,
    /** No PC (no console on a console's side) is paired: the welcome instead of the clock. */
    val welcome: Boolean,
    /** Whose screen it is: its pages wear that side's look. */
    val side: PlatformSide = PlatformSide.PC,
    /** Opens the screen that finds and pairs a device; null where the main screen must not be left. */
    val onFind: (() -> Unit)? = null,
)

/** The page [state] shows: the published page of the highest priority, else the welcome (nothing paired), else the clock. */
internal fun chooseShellPage(published: Collection<CompanionPage>, context: ShellContext?): CompanionPage {
    published.maxByOrNull { it.priority }?.let { return it }
    return if (context?.welcome == true) WelcomePage(context) else FallbackPage(context ?: ShellContext(null, welcome = false))
}

/** The kinds of content the companion has for a screen of the shell; [FALLBACK] is the clock every other screen gets. */
internal enum class ContentKind { PC, PAIR_HOST, PIN, CONSOLE, GAME, HELP, ARTWORK, PROFILE, CREATE_PROFILE, BOOT, FALLBACK }

/**
 * Which content a route has. Exhaustive on purpose: a screen added to [Screen] does not compile until it is placed here, and a place of
 * [ContentKind.FALLBACK] is a valid one (the clock), so the companion is never empty for a new route (CompanionRoutesTest).
 */
internal fun contentKind(screen: Screen): ContentKind = when (screen) {
    Screen.Home -> ContentKind.GAME
    Screen.Start, Screen.Devices -> ContentKind.PC
    is Screen.PairPc -> ContentKind.PAIR_HOST
    is Screen.Pin -> ContentKind.PIN
    is Screen.PairPs, is Screen.Xbox, Screen.XboxCloud -> ContentKind.CONSOLE
    Screen.Settings, is Screen.GameSettings, is Screen.DebugInfo, is Screen.PsSettings, Screen.SettingsSearch, is Screen.PsSettingsSearch, is Screen.XboxSettings, Screen.XboxSettingsSearch -> ContentKind.HELP
    Screen.PhoneKey, is Screen.ReportCode, is Screen.DeviceDetails -> ContentKind.FALLBACK
    is Screen.Artwork -> ContentKind.ARTWORK
    Screen.Profile -> ContentKind.PROFILE
    is Screen.CreateProfile -> ContentKind.CREATE_PROFILE
    is Screen.Boot -> ContentKind.BOOT
    is Screen.OscPreview, is Screen.Tutorial, is Screen.DeviceBenchmark -> ContentKind.FALLBACK
}
