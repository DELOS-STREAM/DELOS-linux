package com.limelight.shell.system

import android.content.BroadcastReceiver
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.limelight.shell.platform.LocalContext
import java.util.Locale
import kotlin.math.roundToInt

/** Battery level and charging state, from the sticky battery broadcast. */
@Composable
fun rememberBatteryStatus(): State<BatteryStatus?> {
    val context = LocalContext.current
    val state = remember { mutableStateOf<BatteryStatus?>(null) }
    DisposableEffect(context) {
        fun update(intent: Intent?) {
            intent ?: return
            // A TV or a TV box has no battery (EXTRA_PRESENT false, level 0): no battery indicator at all
            if (!intent.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true)) { state.value = null; return }
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (level < 0 || scale <= 0) return
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
            state.value = BatteryStatus(
                level / scale.toFloat(),
                status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL,
            )
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) = update(intent)
        }
        update(context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))
        onDispose { context.unregisterReceiver(receiver) }
    }
    return state
}

/** Wi-Fi connection and signal strength of the default network. */
@Composable
fun rememberWifiStatus(): State<WifiStatus> {
    val context = LocalContext.current
    val state = remember { mutableStateOf(WifiStatus(null)) }
    DisposableEffect(context) {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                state.value = networkStatus(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) { bars(wifi, caps.signalStrength) }
            }

            override fun onLost(network: Network) {
                state.value = WifiStatus(null)
            }
        }
        connectivity?.registerDefaultNetworkCallback(callback)
        onDispose { connectivity?.unregisterNetworkCallback(callback) }
    }
    return state
}

/** RSSI → 0–4 bars (4 = full). */
private fun bars(wifi: WifiManager?, rssi: Int): Int {
    if (rssi == NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED) return 4
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wifi != null) {
        (wifi.calculateSignalLevel(rssi) * 4f / wifi.maxSignalLevel.coerceAtLeast(1)).roundToInt()
    } else {
        @Suppress("DEPRECATION")
        WifiManager.calculateSignalLevel(rssi, 5)
    }
}

/** Whether the system clock is set to 24 hours. */
internal fun is24HourClock(context: Context): Boolean = DateFormat.is24HourFormat(context)

/** The time pattern of [locale] for an ICU [skeleton] ("Hm" or "hm"). */
internal fun bestTimePattern(locale: Locale, skeleton: String): String = DateFormat.getBestDateTimePattern(locale, skeleton)
