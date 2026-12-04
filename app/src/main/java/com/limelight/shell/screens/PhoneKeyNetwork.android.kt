package com.limelight.shell.screens

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.limelight.shell.platform.Context
import java.net.Inet4Address

/**
 * Keeps the Wi-Fi radio fully on (the same locks a stream holds) until the returned function is called: idle Wi-Fi power saving slows
 * a handheld's replies to a crawl.
 */
internal fun holdWifi(context: Context): () -> Unit {
    val locks = com.limelight.utils.WifiLockHolder().also { it.acquire(context) }
    return { locks.release() }
}

/** The bytes of the app asset at [path] (assets/). */
internal fun readAsset(context: Context, path: String): ByteArray = context.assets.open(path).use { it.readBytes() }

/** The device's site-local IPv4 address on Wi-Fi or Ethernet, where the phone on the same network can reach it; null without one. */
@Suppress("DEPRECATION") // Wi-Fi or Ethernet can coexist with a VPN or cellular default.
internal fun localAddress(context: Context): Inet4Address? {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return null
    return (listOfNotNull(manager.activeNetwork) + manager.allNetworks).firstNotNullOfOrNull { network ->
        val caps = manager.getNetworkCapabilities(network) ?: return@firstNotNullOfOrNull null
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
            return@firstNotNullOfOrNull null
        }
        manager.getLinkProperties(network)?.linkAddresses?.map { it.address }
            ?.filterIsInstance<Inet4Address>()?.firstOrNull { it.isSiteLocalAddress }
    }
}
