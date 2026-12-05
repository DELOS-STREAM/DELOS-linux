package com.limelight.shell.system

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.limelight.shell.platform.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Battery level and charging state from /sys/class/power_supply, read again every [BATTERY_POLL_MS] (a charger plugged in shows
 * at once, as Android's battery broadcast does); null without a battery.
 */
@Composable
fun rememberBatteryStatus(): State<BatteryStatus?> {
    val state = remember { mutableStateOf(LinuxSystem.battery()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(BATTERY_POLL_MS)
            state.value = withContext(Dispatchers.IO) { LinuxSystem.battery() }
        }
    }
    return state
}

/** Wi-Fi connection and signal strength of the default network (Linux's default route), read again every [SENSOR_POLL_MS]. */
@Composable
fun rememberWifiStatus(): State<WifiStatus> {
    val state = remember { mutableStateOf(wifiStatus()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(SENSOR_POLL_MS)
            state.value = withContext(Dispatchers.IO) { wifiStatus() }
        }
    }
    return state
}

private fun wifiStatus(): WifiStatus {
    val iface = LinuxSystem.defaultInterface() ?: return WifiStatus(null)
    val wifi = LinuxSystem.isWireless(iface)
    return networkStatus(wifi, ethernet = !wifi) { LinuxSystem.bars(LinuxSystem.rssi(iface)) }
}

/** Whether the system clock is set to 24 hours: the desktop's language's own short time format. */
@Suppress("UNUSED_PARAMETER")
internal fun is24HourClock(context: Context): Boolean {
    val pattern = (DateFormat.getTimeInstance(DateFormat.SHORT, Locale.getDefault()) as? SimpleDateFormat)?.toPattern() ?: return true
    return 'H' in pattern || 'k' in pattern
}

/**
 * The time pattern of [locale] for a [skeleton] ("Hm" or "hm"), from the JDK's CLDR data like Android's ICU; a JDK before 19
 * (no skeletons) takes the language's short time pattern with its hours turned to the asked clock. The skeleton call is looked up
 * at run time: DELOS for Linux compiles against JDK 17, which does not have it.
 */
internal fun bestTimePattern(locale: Locale, skeleton: String): String = runCatching {
    skeletonPattern.invoke(null, skeleton, IsoChronology.INSTANCE, locale) as String
}.getOrElse {
    val short = DateTimeFormatterBuilder.getLocalizedDateTimePattern(null, FormatStyle.SHORT, IsoChronology.INSTANCE, locale)
    if (skeleton.startsWith('H')) short.replace(Regex("\\s*a\\s*"), "").replace('h', 'H').replace('K', 'H')
    else if ('a' in short) short else "h:mm a"
}

/** JDK 19's DateTimeFormatterBuilder.getLocalizedDateTimePattern(skeleton, chronology, locale). */
private val skeletonPattern by lazy {
    DateTimeFormatterBuilder::class.java.getMethod("getLocalizedDateTimePattern", String::class.java,
        java.time.chrono.Chronology::class.java, Locale::class.java)
}

/** How often the desktop reads the battery and the network: the kernel reports no changes to an app. */
internal const val SENSOR_POLL_MS = 10_000L

/** How often the desktop reads the battery: a few small kernel files, read every second so a plugged charger shows at once. */
internal const val BATTERY_POLL_MS = 1_000L
