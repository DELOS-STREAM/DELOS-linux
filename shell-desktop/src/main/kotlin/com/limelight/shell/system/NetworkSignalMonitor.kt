package com.limelight.shell.system

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Feeds [SignalJudge] on DELOS for Linux: the default route and the Wi-Fi link's RSSI ([LinuxSystem]), read every
 * [WIFI_POLL_MS] off the UI thread while the shell is started ([state] is snapshot state, safe to write there). A Linux computer reports no cellular modem to an app: no cellular indicator.
 */
internal class NetworkSignalMonitor(@Suppress("UNUSED_PARAMETER") context: Context) {
    var state by mutableStateOf(NetworkSignal())
        private set

    private val judge = SignalJudge()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    fun start() {
        if (job != null) return
        job = scope.launch {
            while (isActive) {
                val iface = LinuxSystem.defaultInterface()
                val wireless = iface != null && LinuxSystem.isWireless(iface)
                val rssi = if (wireless) LinuxSystem.rssi(iface!!) else null
                val now = SystemClock.elapsedRealtime()
                val route = when {
                    iface == null -> Route.NONE
                    wireless -> Route.WIFI
                    else -> Route.OTHER
                }
                if (judge.route == Route.WIFI && route != Route.WIFI) judge.wifi.lost(now)
                judge.route = route
                if (rssi != null && rssi > MIN_RSSI) judge.wifi.sample(rssi, null, now)
                state = judge.state(now)
                delay(WIFI_POLL_MS)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }
}

/** How often the desktop looks at the Wi-Fi link: often enough for [WifiStability]'s window. */
private const val WIFI_POLL_MS = 2_000L
