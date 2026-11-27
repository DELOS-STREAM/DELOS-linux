// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.discovery

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.jmdns.JmmDNS
import javax.jmdns.ServiceEvent
import javax.jmdns.ServiceListener

data class LinuxDiscoveredHost(
    val name: String,
    val port: Int,
    val addresses: List<String>,
) {
    /** A distinct service/address tuple, matching the Android agent's per-address host entries. */
    val key: String get() = "$name:$port:${addresses.joinToString(",")}"
}

/** Linux mDNS adapter for the same GameStream `_nvstream._tcp.local.` service as DELOS Android. */
class LinuxHostDiscovery : AutoCloseable {
    private val mutableHosts = MutableStateFlow<List<LinuxDiscoveredHost>>(emptyList())
    val hosts: StateFlow<List<LinuxDiscoveredHost>> = mutableHosts.asStateFlow()
    private val lock = Any()
    private var resolver: JmmDNS? = null

    private val listener = object : ServiceListener {
        override fun serviceAdded(event: ServiceEvent) {
            resolver?.requestServiceInfo(SERVICE_TYPE, event.name, RESOLVE_TIMEOUT_MS.toLong())
        }

        override fun serviceRemoved(event: ServiceEvent) {
            synchronized(lock) {
                mutableHosts.value = mutableHosts.value.filterNot { it.name == event.name }
            }
        }

        override fun serviceResolved(event: ServiceEvent) {
            val info = event.info ?: return
            val addresses = info.inetAddresses.map { it.hostAddress }.distinct().sorted()
            if (addresses.isEmpty() || info.port !in 1..65535) return
            val host = LinuxDiscoveredHost(info.name, info.port, addresses)
            synchronized(lock) {
                mutableHosts.value = (mutableHosts.value.filterNot { it.key == host.key } + host)
                    .sortedWith(compareBy<LinuxDiscoveredHost, String>(String.CASE_INSENSITIVE_ORDER) { it.name }.thenBy { it.addresses.firstOrNull().orEmpty() })
            }
        }
    }

    @Synchronized
    fun start() {
        if (resolver != null) return
        val instance = JmmDNS.Factory.getInstance()
        resolver = instance
        try {
            instance.addServiceListener(SERVICE_TYPE, listener)
            instance.requestServiceInfo(SERVICE_TYPE, null, RESOLVE_TIMEOUT_MS.toLong())
        } catch (failure: Throwable) {
            resolver = null
            runCatching { instance.removeServiceListener(SERVICE_TYPE, listener) }
            runCatching { JmmDNS.Factory.close() }
            throw failure
        }
    }

    @Synchronized
    fun stop() {
        val instance = resolver ?: return
        resolver = null
        instance.removeServiceListener(SERVICE_TYPE, listener)
    }

    @Synchronized
    fun rescan() {
        resolver?.requestServiceInfo(SERVICE_TYPE, null, RESOLVE_TIMEOUT_MS.toLong())
    }

    override fun close() {
        stop()
        runCatching { JmmDNS.Factory.close() }
        synchronized(lock) { mutableHosts.value = emptyList() }
    }

    companion object {
        const val SERVICE_TYPE = "_nvstream._tcp.local."
        private const val RESOLVE_TIMEOUT_MS = 2500
    }
}
