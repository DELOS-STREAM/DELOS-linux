// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.discovery

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet6Address
import java.util.concurrent.Executors
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import javax.jmdns.JmmDNS
import javax.jmdns.NetworkTopologyDiscovery
import javax.jmdns.ServiceEvent
import javax.jmdns.ServiceListener

data class LinuxDiscoveredHost(
    val name: String,
    val port: Int,
    val addresses: List<String>,
    val serverId: String? = null,
    val displayName: String = name,
    val online: Boolean = true,
    val paired: Boolean = false,
    val httpsPort: Int = 47984,
) {
    /** Stable host id deduplicates aliases and address changes; unvalidated/manual entries use name+port. */
    val key: String get() = serverId?.lowercase() ?: "${name.lowercase()}:$port"
}

/** Linux mDNS adapter for the same GameStream `_nvstream._tcp.local.` service as DELOS Android. */
class LinuxHostDiscovery(private val probe: GameStreamHostProbe = GameStreamHostProbe()) : AutoCloseable {
    private val mutableHosts = MutableStateFlow<List<LinuxDiscoveredHost>>(emptyList())
    val hosts: StateFlow<List<LinuxDiscoveredHost>> = mutableHosts.asStateFlow()
    private val lock = Any()
    private val registry = DiscoveredGameStreamHosts()
    private val probeExecutor = Executors.newFixedThreadPool(2) { task -> Thread(task, "DELOS host validation").apply { isDaemon = true } }
    private val validationGate = ServiceValidationGate()
    private val announcedServices = HashSet<String>()
    private val probeLock = ReentrantLock()
    private val probesIdle = probeLock.newCondition()
    private var pendingProbes = 0
    private var resolver: JmmDNS? = null

    private val listener = object : ServiceListener {
        override fun serviceAdded(event: ServiceEvent) {
            if (event.type != SERVICE_TYPE) return
            val isNew = synchronized(lock) { announcedServices.add(event.name) }
            if (!isNew) return
            diagnostic("service appeared: ${event.name} (${event.type})")
            resolver?.requestServiceInfo(SERVICE_TYPE, event.name, RESOLVE_TIMEOUT_MS.toLong())
        }

        override fun serviceRemoved(event: ServiceEvent) {
            if (event.type != SERVICE_TYPE) return
            diagnostic("service disappeared: ${event.name}")
            synchronized(lock) {
                announcedServices.remove(event.name)
                validationGate.remove(event.name)
                mutableHosts.value = registry.remove(event.name)
            }
        }

        override fun serviceResolved(event: ServiceEvent) {
            if (event.type != SERVICE_TYPE) return
            val info = event.info ?: return
            if (info.type != SERVICE_TYPE) return
            val addresses = info.inetAddresses
                .filterNot { it.isAnyLocalAddress || it.isLoopbackAddress || it.isMulticastAddress }
                .sortedWith(compareBy<java.net.InetAddress> { if (it is Inet6Address && it.isLinkLocalAddress) 1 else 0 }
                    .thenBy { if (it is Inet6Address) 1 else 0 })
                .map { it.hostAddress }.distinct()
            if (addresses.isEmpty() || info.port !in 1..65535) {
                diagnostic("rejected service ${info.name}: no usable address or invalid port ${info.port}")
                return
            }
            val fingerprint = "${info.port}|${addresses.joinToString("|")}"
            val token = synchronized(lock) {
                if (resolver == null) null else validationGate.begin(info.name, fingerprint)
            } ?: return
            diagnostic("resolved service ${info.name}: ${addresses.joinToString()} port ${info.port}; validating serverinfo")
            probeLock.withLock { pendingProbes++ }
            try {
                probeExecutor.submit {
                    try {
                        val verified = addresses.firstNotNullOfOrNull { address ->
                            try {
                                address to probe.probe(address, info.port)
                            } catch (failure: Exception) {
                                diagnostic("rejected ${info.name} at $address:${info.port}: ${failure.message ?: failure.javaClass.simpleName}")
                                null
                            }
                        }
                        if (verified == null) {
                            val currentFailure = synchronized(lock) {
                                resolver != null && validationGate.complete(info.name, fingerprint, token, succeeded = false)
                            }
                            if (currentFailure) diagnostic("rejected service ${info.name}: no address returned valid GameStream serverinfo")
                            return@submit
                        }
                        val (workingAddress, details) = verified
                        val host = LinuxDiscoveredHost(
                            name = info.name, port = info.port,
                            addresses = listOf(workingAddress) + addresses.filterNot { it == workingAddress },
                            serverId = details.serverId, displayName = details.hostname, online = true,
                            httpsPort = details.httpsPort,
                        )
                        val published = synchronized(lock) {
                            if (resolver == null || !validationGate.complete(info.name, fingerprint, token, succeeded = true)) false
                            else {
                                mutableHosts.value = registry.update(info.name, host)
                                true
                            }
                        }
                        if (published) {
                            diagnostic("accepted ${info.name} as ${details.hostname} (${details.serverId}) at $workingAddress:${info.port}; appversion=${details.appVersion}")
                        }
                    } finally {
                        probeLock.withLock {
                            pendingProbes--
                            if (pendingProbes == 0) probesIdle.signalAll()
                        }
                    }
                }
            } catch (failure: java.util.concurrent.RejectedExecutionException) {
                probeLock.withLock {
                    pendingProbes--
                    if (pendingProbes == 0) probesIdle.signalAll()
                }
                diagnostic("skipped validation for ${info.name}: discovery is stopping")
            }
        }
    }

    @Synchronized
    fun start() {
        if (resolver != null) return
        // Android DELOS applies this same policy; the default JmDNS topology can
        // discard interfaces whose multicast capability is incorrectly reported.
        NetworkTopologyDiscovery.Factory.setClassDelegate { LinuxMdnsNetworkTopology() }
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
        synchronized(lock) {
            announcedServices.clear()
            validationGate.clear()
            mutableHosts.value = registry.clear()
        }
    }

    /** Stop new mDNS work, then wait for already-issued bounded serverinfo probes to finish. */
    fun stopAndAwaitProbes(timeoutMs: Long = 5000): Boolean {
        stop()
        probe.cancelInFlight()
        val deadline = System.nanoTime() + timeoutMs * 1_000_000
        probeLock.withLock {
            while (pendingProbes > 0) {
                val remaining = deadline - System.nanoTime()
                if (remaining <= 0) return false
                probesIdle.awaitNanos(remaining)
            }
        }
        return true
    }

    @Synchronized
    fun rescan() {
        resolver?.requestServiceInfo(SERVICE_TYPE, null, RESOLVE_TIMEOUT_MS.toLong())
    }

    override fun close() {
        stop()
        runCatching { JmmDNS.Factory.close() }
        probeExecutor.shutdownNow()
    }

    companion object {
        const val SERVICE_TYPE = "_nvstream._tcp.local."
        private const val RESOLVE_TIMEOUT_MS = 2500

        private fun diagnostic(message: String) {
            System.err.println("[DELOS mDNS] $message")
        }
    }
}
