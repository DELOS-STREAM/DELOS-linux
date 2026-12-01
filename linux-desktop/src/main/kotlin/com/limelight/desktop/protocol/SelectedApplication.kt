// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.protocol

import com.limelight.desktop.protocol.LinuxGameStreamTransport.GameStreamApp
import java.security.MessageDigest

/** A cached tile is a selection, never authority to reinterpret an ID or launch a same-named replacement. */
object SelectedApplication {
    fun verify(selected: GameStreamApp, authenticated: List<GameStreamApp>, nameLookup: Boolean): GameStreamApp {
        require(selected.id > 0 && selected.name.isNotBlank()) { "The selected application has no valid host identity." }
        val matches = authenticated.filter { it.id == selected.id }
        require(matches.size == 1) { "The selected application ID is missing or duplicated. Refresh the library before launching." }
        val current = matches.single()
        require(current.name == selected.name &&
            (selected.uuid.isBlank() || current.uuid.equals(selected.uuid, ignoreCase = true))) {
            "The host changed the selected application's identity. Refresh the library before launching."
        }
        // The pinned worker uses a case-insensitive CLI title lookup. Refuse ambiguous titles rather than guessing.
        require(!nameLookup || authenticated.count { it.name.equals(current.name, ignoreCase = true) } == 1) {
            "The host has duplicate application titles. Give them distinct names in Sunshine before launching."
        }
        return current
    }

    /** Only app metadata: never request URLs, client identities, certificates, launch keys or command lines. */
    fun diagnostic(selected: GameStreamApp, current: GameStreamApp, authenticated: List<GameStreamApp>): String {
        val mapping = authenticated.sortedBy { it.id }.joinToString("\n") { "${it.id}\u0000${it.name}\u0000${it.uuid}" }
        val fingerprint = MessageDigest.getInstance("SHA-256").digest(mapping.toByteArray())
            .take(8).joinToString("") { "%02x".format(it) }
        fun clean(value: String) = value.replace(Regex("[\\p{Cntrl}]"), " ").take(160)
        return "selected title=${clean(selected.name)} id=${selected.id} index=${selected.index} uuid=${clean(selected.uuid).ifBlank { "<missing>" }}; " +
            "authenticated title=${clean(current.name)} id=${current.id} index=${current.index} uuid=${clean(current.uuid).ifBlank { "<missing>" }}; " +
            "count=${authenticated.size} mapping=$fingerprint artworkAppId=${current.id}"
    }
}
