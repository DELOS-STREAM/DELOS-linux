// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.discovery

import java.net.InetAddress
import java.net.NetworkInterface
import javax.jmdns.impl.NetworkTopologyDiscoveryImpl

/** JmDNS interface policy matching DELOS Android: all up, non-loopback interfaces. */
internal class LinuxMdnsNetworkTopology : NetworkTopologyDiscoveryImpl() {
    override fun useInetAddress(networkInterface: NetworkInterface, interfaceAddress: InetAddress): Boolean {
        val label = "${networkInterface.name} (${networkInterface.displayName}) ${interfaceAddress.hostAddress}"
        val accepted = try {
            accepts(networkInterface.isUp, networkInterface.isLoopback)
        } catch (failure: Exception) {
            logOnce("failure:$label", "[DELOS mDNS] ignored interface $label: ${failure.javaClass.simpleName}")
            return false
        }
        logOnce("$accepted:$label", "[DELOS mDNS] ${if (accepted) "selected" else "ignored"} interface $label")
        return accepted
    }

    companion object {
        private val loggedDecisions = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        internal fun accepts(isUp: Boolean, isLoopback: Boolean): Boolean = isUp && !isLoopback

        private fun logOnce(key: String, message: String) {
            if (loggedDecisions.add(key)) System.err.println(message)
        }
    }
}
