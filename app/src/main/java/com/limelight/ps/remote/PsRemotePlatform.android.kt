@file:JvmName("PsRemoteAndroid")
package com.limelight.ps.remote

import android.net.ConnectivityManager
import com.limelight.ps.PsRoutes
import com.limelight.shell.platform.Context

/*
 * What internet play needs of Android; the rest of ps/remote is shared with DELOS for Linux, which registers PsRemotePlay itself
 * (PsStreams.install) and reads the metered state from NetworkManager.
 */

/** Makes internet play PsConnection's route off this network and PsRoutes.metered Android's check (call once at start). */
fun registerInternetPlay() {
    PsRoutes.internet = PsRemotePlay
    PsRoutes.metered = ::meteredNetwork
}

/** Whether the network Android uses now is metered (PsRoutes.metered): mobile data, a hotspot that says so. */
private fun meteredNetwork(context: Context): Boolean =
    runCatching { context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == true }.getOrDefault(false)
