package com.limelight.shell.ps

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.limelight.R
import com.limelight.ps.PsInternetPlay
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.stringResource
import com.limelight.shell.ui.StatusLine
import com.limelight.shell.ui.staggerEntrance

/**
 * The internet play indicator of the PlayStation start screen (owner, 2026-12-12, prototype A): whether internet play (PlayStation
 * settings > Network) is on, at a glance, as a quiet line under the heading.
 */
internal object PsInternetIndicator {
    /** Shown (on a platform with internet play) while a PS5 is paired: a PS4 keeps the LAN path. */
    fun shown(consoles: List<PsConsole>): Boolean = consoles.any { it.console.target.ps5 }
}

/**
 * The indicator's line: on, the green dot with its glow and "Internet play on"; off, the dim dot and "Internet play off" with the note that
 * it is optional and where to turn it on. A status line only: not focusable, no action. It follows [play]'s switch live (a sign-in
 * kept while it is off still reads off).
 */
@Composable
internal fun PsInternetLine(play: PsInternetPlay, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val on = remember(play) { play.on(context) }.collectAsStateWithLifecycle().value
    StatusLine(
        on, stringResource(if (on) R.string.ps_internet_indicator_on else R.string.ps_internet_indicator_off),
        if (on) null else stringResource(R.string.ps_internet_indicator_note), modifier.staggerEntrance(),
    )
}
