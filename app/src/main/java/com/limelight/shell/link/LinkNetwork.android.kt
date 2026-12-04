package com.limelight.shell.link

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.limelight.shell.platform.Context

/*
 * The network and thread facts a link test needs from Android; DELOS for Linux has a twin
 * (shell-desktop/.../link/LinkNetwork.kt).
 */

/** The kind of network the device is on right now. */
internal fun currentTransport(context: Context): LinkTransport {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return LinkTransport.OTHER
    val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return LinkTransport.OTHER
    return when {
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> LinkTransport.ETHERNET
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> LinkTransport.WIFI
        else -> LinkTransport.OTHER
    }
}

/** Runs the calling probe receiver thread at audio priority, so the arrival stamps are not delayed by other work. */
internal fun raiseReceiverPriority() {
    try {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
    } catch (_: RuntimeException) {
        // Keep the default priority
    }
}
