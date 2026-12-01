// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.discovery

/** Coalesces duplicate mDNS resolutions and rate-limits repeated failed probes. */
internal class ServiceValidationGate(
    private val retryCooldownMs: Long = 5_000,
    private val successCooldownMs: Long = 60_000,
) {
    private data class Active(val fingerprint: String, val token: Long)
    private val active = HashMap<String, Active>()
    private val lastFailure = HashMap<Pair<String, String>, Long>()
    private val lastSuccess = HashMap<String, Long>()
    private var nextToken = 0L

    @Synchronized fun begin(service: String, fingerprint: String, nowMs: Long = System.currentTimeMillis()): Long? {
        // JmDNS may emit the same service from every joined interface with
        // different address subsets. Keep only one validation in flight per
        // service and suppress interface-alias probes after any successful hit.
        if (active.containsKey(service)) return null
        val successfulAt = lastSuccess[service]
        if (successfulAt != null && nowMs - successfulAt < successCooldownMs) return null
        val previousFailure = lastFailure[service to fingerprint]
        if (previousFailure != null && nowMs - previousFailure < retryCooldownMs) return null
        return (++nextToken).also { active[service] = Active(fingerprint, it) }
    }

    /** Returns false when a newer service record superseded this probe. */
    @Synchronized fun complete(
        service: String,
        fingerprint: String,
        token: Long,
        succeeded: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val current = active[service]
        if (current?.token != token || current.fingerprint != fingerprint) return false
        active.remove(service)
        if (!succeeded) {
            lastFailure[service to fingerprint] = nowMs
        } else lastSuccess[service] = nowMs
        return true
    }

    @Synchronized fun remove(service: String) {
        active.remove(service)
        lastFailure.keys.removeIf { it.first == service }
        lastSuccess.remove(service)
    }

    @Synchronized fun clear() {
        active.clear()
        lastFailure.clear()
        lastSuccess.clear()
    }
}
