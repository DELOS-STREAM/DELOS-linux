package com.limelight.shell.system

import com.limelight.shell.platform.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.os.Build
import com.limelight.shell.platform.Handler
import com.limelight.shell.platform.Looper
import com.limelight.shell.platform.SystemClock
import android.telephony.CellInfo
import android.telephony.CellSignalStrengthCdma
import android.telephony.CellSignalStrengthGsm
import android.telephony.CellSignalStrengthLte
import android.telephony.CellSignalStrengthNr
import android.telephony.CellSignalStrengthTdscdma
import android.telephony.CellSignalStrengthWcdma
import android.telephony.PhoneStateListener
import android.telephony.SignalStrength
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** A telephony service alone is not evidence of a modem (TVs and Wi-Fi tablets also expose it). */
internal fun hasCellularModem(telephonyFeature: Boolean, phoneType: Int) =
    telephonyFeature && phoneType != TelephonyManager.PHONE_TYPE_NONE

/**
 * Listens to the system for [SignalJudge], on the main thread.
 *
 * Cellular needs a modem ([PackageManager.FEATURE_TELEPHONY] and a phone type) and a ready SIM, and no permission: the signal
 * strength listener needs none, and the network's name comes from the kinds of cells it reports, not from the data network type
 * (which needs READ_PHONE_STATE). The listener follows the default data SIM: it is set up again when that changes, checked on
 * every change of the default network.
 */
internal class NetworkSignalMonitor(private val context: Context) {
    var state by mutableStateOf(NetworkSignal())
        private set

    private val judge = SignalJudge()
    private val handler = Handler(Looper.getMainLooper())
    private val recheck = Runnable { publish() }
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val telephony: TelephonyManager? = context.getSystemService(TelephonyManager::class.java)?.takeIf {
        hasCellularModem(context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY), it.phoneType)
    }
    private var started = false
    private var listening: TelephonyManager? = null
    private var listeningSub = SubscriptionManager.INVALID_SUBSCRIPTION_ID
    private var modern: Any? = null
    private var legacy: PhoneStateListener? = null

    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            val now = now()
            judge.route = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Route.WIFI
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Route.CELLULAR
                else -> Route.OTHER
            }
            if (judge.route == Route.WIFI) {
                val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) caps.transportInfo as? WifiInfo else null
                val rssi = info?.rssi ?: caps.signalStrength
                if (rssi != NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED && rssi > MIN_RSSI) judge.wifi.sample(rssi, info?.linkSpeed, now)
            }
            followDataSim()
            publish()
        }

        override fun onLost(network: Network) {
            if (judge.route == Route.WIFI) judge.wifi.lost(now())
            judge.route = Route.NONE
            followDataSim()
            publish()
        }
    }

    fun start() {
        if (started) return
        started = true
        runCatching { connectivity?.registerDefaultNetworkCallback(network, handler) }
        followDataSim()
        publish()
    }

    fun stop() {
        if (!started) return
        started = false
        handler.removeCallbacks(recheck)
        runCatching { connectivity?.unregisterNetworkCallback(network) }
        unlisten()
    }

    /** Listens to the default data SIM while it is ready; to nothing (and shows no cellular indicator) otherwise. */
    private fun followDataSim() {
        val base = telephony ?: return
        val sub = SubscriptionManager.getDefaultDataSubscriptionId()
        if (listening != null && sub == listeningSub) return
        unlisten()
        val manager = if (sub != SubscriptionManager.INVALID_SUBSCRIPTION_ID) runCatching { base.createForSubscriptionId(sub) }.getOrDefault(base) else base
        if (runCatching { manager.simState }.getOrNull() != TelephonyManager.SIM_STATE_READY) return
        val registered = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) modern = listenModern(manager)
            else legacy = listenLegacy(manager)
        }.isSuccess
        if (registered) { listening = manager; listeningSub = sub }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun listenModern(manager: TelephonyManager): Any {
        val callback = object : TelephonyCallback(), TelephonyCallback.SignalStrengthsListener {
            override fun onSignalStrengthsChanged(signalStrength: SignalStrength) = report(signalStrength)
        }
        manager.registerTelephonyCallback(context.mainExecutor, callback)
        return callback
    }

    @Suppress("DEPRECATION")
    private fun listenLegacy(manager: TelephonyManager): PhoneStateListener {
        val listener = object : PhoneStateListener() {
            @Deprecated("Deprecated in Java") // l10n-ignore
            override fun onSignalStrengthsChanged(signalStrength: SignalStrength) = report(signalStrength)
        }
        manager.listen(listener, PhoneStateListener.LISTEN_SIGNAL_STRENGTHS)
        return listener
    }

    @Suppress("DEPRECATION")
    private fun unlisten() {
        val manager = listening ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) (modern as? TelephonyCallback)?.let(manager::unregisterTelephonyCallback)
            else legacy?.let { manager.listen(it, PhoneStateListener.LISTEN_NONE) }
        }
        modern = null
        legacy = null
        listening = null
        listeningSub = SubscriptionManager.INVALID_SUBSCRIPTION_ID
        judge.cell = null
    }

    private fun report(signal: SignalStrength) {
        judge.cell = cellReading(signal.cellSignalStrengths.map { cell ->
            val network = when (cell) {
                is CellSignalStrengthNr -> NETWORK_5G
                is CellSignalStrengthLte -> NETWORK_LTE
                is CellSignalStrengthWcdma, is CellSignalStrengthTdscdma, is CellSignalStrengthCdma -> NETWORK_3G
                is CellSignalStrengthGsm -> NETWORK_2G
                else -> ""
            }
            CellSample(network, cell.level, (cell as? CellSignalStrengthLte)?.rsrp?.takeIf { it != CellInfo.UNAVAILABLE })
        })
        publish()
    }

    /** Shows the judge's verdict and, when a change is pending, looks once more when it is due. */
    private fun publish() {
        if (!started) return
        val now = now()
        state = judge.state(now)
        handler.removeCallbacks(recheck)
        judge.nextCheck()?.let { handler.postDelayed(recheck, (it - now).coerceAtLeast(0L) + 1L) }
    }

    private fun now() = SystemClock.elapsedRealtime()
}
