package com.limelight.shell.system

import com.limelight.shell.settings.ClockFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.limelight.shell.platform.LocalContext
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date

/** Battery of the handheld: [level] 0–1. */
@Immutable
data class BatteryStatus(val level: Float, val charging: Boolean) {
    /** The charge shows red: at or below [LOW_LEVEL] and not charging (like iOS); else green. */
    val low: Boolean get() = !charging && level <= LOW_LEVEL

    companion object {
        const val LOW_LEVEL = .2f
    }
}

/** Network of the status bar: Wi-Fi [level] 0–4 signal bars, null without Wi-Fi; [ethernet] when the default network is a cable (a TV box, #156). */
@Immutable
data class WifiStatus(val level: Int?, val ethernet: Boolean = false)

/** The status bar's network: Wi-Fi with its [bars] first (a device on both shows the Wi-Fi it streams over), else Ethernet, else none. */
internal fun networkStatus(wifi: Boolean, ethernet: Boolean, bars: () -> Int): WifiStatus = when {
    wifi -> WifiStatus(bars())
    ethernet -> WifiStatus(null, ethernet = true)
    else -> WifiStatus(null)
}

/**
 * The current time as a 24 or 12 hour clock in the app language ([format]; System follows Android), updated on
 * every minute.
 */
@Composable
fun rememberClock(format: ClockFormat): State<String> {
    val context = LocalContext.current
    val h24 = when (format) {
        ClockFormat.SYSTEM -> is24HourClock(context)
        ClockFormat.H12 -> false
        ClockFormat.H24 -> true
    }
    // The pattern and the AM / PM text follow the app language; the key re-reads them when it changes
    val locale = com.limelight.shell.platform.LocalConfiguration.current.locales[0]
    // ICU 72 puts U+202F before AM / PM; the shell fonts have no glyph for it
    val pattern = remember(h24, locale) { bestTimePattern(locale, if (h24) "Hm" else "hm").replace('\u202f', ' ') }
    fun now() = SimpleDateFormat(pattern, locale).format(Date())
    val state = remember(pattern) { mutableStateOf(now()) }
    LaunchedEffect(context, pattern) {
        while (true) {
            state.value = now()
            delay(60_000L - System.currentTimeMillis() % 60_000L)
        }
    }
    return state
}
