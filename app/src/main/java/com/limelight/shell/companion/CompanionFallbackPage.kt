package com.limelight.shell.companion

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import com.limelight.R
import com.limelight.shell.platform.LocalConfiguration
import com.limelight.shell.platform.stringResource
import com.limelight.shell.settings.ClockFormat
import com.limelight.shell.system.bestTimePattern
import com.limelight.shell.system.rememberBatteryStatus
import com.limelight.shell.system.rememberClock
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.px
import java.text.SimpleDateFormat
import java.util.Date
import kotlin.math.roundToInt

/**
 * The page of every screen that has no content of its own, new routes included (docs/DUAL_SCREEN.md, "The clock"): a large clock with the date, the device the
 * shell is connected to, what it runs or how it is doing, and the battery. One key for all of them: another such screen does not turn the page.
 */
internal data class FallbackPage(val context: ShellContext) : CompanionPage {
    override val key: String get() = "fallback"
    override val playStation: Boolean get() = context.playStation

    @Composable
    override fun Content() = CompanionFullPage {
        val battery by rememberBatteryStatus()
        val clock by rememberClock(ClockFormat.SYSTEM)
        CompanionBox(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxSize(), Arrangement.spacedBy(26.px, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                val fit = rememberTextFit()
                val width = pageWidth() - 2 * MessageFit.PAD_X
                // A clock with AM / PM is wider than the panel at the full size
                val size = remember(clock.length, width, fit) { (CLOCK * minOf(1f, width / fit.at(CLOCK, display = true).width(clock))).toInt() }
                CompanionText(clock, size, lineHeight = 1f, display = true)
                CompanionText(date(clock), 38, weight = FontWeight.Normal)
            }
        }
        val facts = listOfNotNull(
            context.host?.let { CompanionFact(stringResource(R.string.debug_section_device), shortValue(it.name, it.shortName)) },
            context.host?.let { host ->
                if (host.runningGame == null) CompanionFact(stringResource(R.string.companion_shell_fact_status), host.status)
                else CompanionFact(stringResource(R.string.companion_game_running), shortValue(host.runningGame, stringResource(R.string.pc_session_busy)))
            },
            battery?.let { CompanionFact(stringResource(R.string.companion_shell_fact_battery), "${(it.level * 100).roundToInt()} %") },
        )
        if (facts.isNotEmpty()) CompanionFacts(facts, Modifier.height(230.px), columns = facts.size)
    }

    /** Today's date with its weekday in the app's language; read again with every tick of the [clock]. */
    @Composable
    private fun date(clock: String): String {
        val locale = LocalConfiguration.current.locales[0]
        val format = remember(locale) { SimpleDateFormat(bestTimePattern(locale, "EEEEdMMMM"), locale) }
        return remember(clock, format) { format.format(Date()) }
    }

    private companion object {
        const val CLOCK = 230
    }
}

/** Nothing is paired yet: a short welcome and the one thing to do (docs/DUAL_SCREEN.md). */
internal data class WelcomePage(val context: ShellContext) : CompanionPage {
    override val key: String get() = "welcome"
    override val playStation: Boolean get() = context.playStation

    @Composable
    override fun Content() = CompanionFullPage {
        val console = context.playStation
        MessageBox(
            stringResource(R.string.companion_screen_boot), stringResource(if (console) R.string.ps_start_pair_note else R.string.companion_welcome_text),
            if (console) Symbols.CONSOLE_PS5 else Symbols.DESKTOP_WINDOWS, short = if (console) "" else stringResource(R.string.companion_welcome_short),
        )
        context.onFind?.let {
            CompanionActions(listOf(CompanionAction(stringResource(if (console) R.string.ps_step_find else R.string.companion_shell_find_pc), Symbols.SEARCH, it, primary = true)))
        }
    }
}
