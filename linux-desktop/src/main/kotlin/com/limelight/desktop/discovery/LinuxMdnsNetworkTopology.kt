// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.discovery

import java.net.InetAddress
import java.net.NetworkInterface
import javax.jmdns.impl.NetworkTopologyDiscoveryImpl

/** JmDNS policy: reachable interfaces except container-only virtual bridges. */
internal class LinuxMdnsNetworkTopology : NetworkTopologyDiscoveryImpl() {
    override fun useInetAddress(networkInterface: NetworkInterface, interfaceAddress: InetAddress): Boolean {
        val label = "${networkInterface.name} (${networkInterface.displayName}) ${interfaceAddress.hostAddress}"
        val accepted = try {
            accepts(networkInterface.name, networkInterface.isUp, networkInterface.isLoopback)
        } catch (failure: Exception) {
            logOnce("failure:$label", "[DELOS mDNS] ignored interface $label: ${failure.javaClass.simpleName}")
            return false
        }
        logOnce("$accepted:$label", "[DELOS mDNS] ${if (accepted) "selected" else "ignored"} interface $label")
        return accepted
    }

    companion object {
        private val loggedDecisions = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        internal fun accepts(name: String, isUp: Boolean, isLoopback: Boolean): Boolean =
            isUp && !isLoopback && !isContainerVirtualInterface(name)

        internal fun isContainerVirtualInterface(name: String): Boolean {
            val normalized = name.lowercase()
            return normalized == "docker0" || normalized.startsWith("veth") ||
                normalized.startsWith("cni") || normalized.startsWith("podman") ||
                normalized.startsWith("flannel") || normalized.startsWith("kube-") ||
                (normalized.startsWith("br-") && normalized.removePrefix("br-").matches(Regex("[a-f0-9]{12}")))
        }

        private fun logOnce(key: String, message: String) {
            if (loggedDecisions.add(key)) System.err.println(message)
        }
    }
}
