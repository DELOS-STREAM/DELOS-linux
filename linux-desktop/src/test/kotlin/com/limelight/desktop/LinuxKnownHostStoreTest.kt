// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.discovery.LinuxDiscoveredHost
import com.limelight.desktop.storage.LinuxKnownHostStore
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LinuxKnownHostStoreTest {
    @Test fun knownHostsRoundTripWithPrivatePermissionsAndRemoval() {
        val root = Files.createTempDirectory("delos-known-hosts")
        try {
            val store = LinuxKnownHostStore(root)
            val sunshine = LinuxDiscoveredHost("Living Room PC", 47989, listOf("192.168.1.4", "192.168.1.5"))
            val ipv6 = LinuxDiscoveredHost("[2001:db8::1]", 48000, listOf("2001:db8::1"))
            store.add(sunshine)
            store.add(ipv6)
            store.add(sunshine.copy(addresses = listOf("192.168.1.4")))
            assertEquals(listOf(ipv6.copy(online = false), sunshine.copy(addresses = listOf("192.168.1.4"), online = false)), store.load())
            assertEquals(setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                Files.getPosixFilePermissions(root.resolve("known-hosts.properties")))
            store.remove(ipv6.key)
            assertEquals(listOf(sunshine.copy(addresses = listOf("192.168.1.4"), online = false)), store.load())
        } finally { root.toFile().deleteRecursively() }
    }

    @Test fun invalidHostDataIsRejectedBeforeWrite() {
        val root = Files.createTempDirectory("delos-known-hosts")
        try {
            val store = LinuxKnownHostStore(root)
            assertFailsWith<IllegalArgumentException> { store.add(LinuxDiscoveredHost("x", 0, listOf("127.0.0.1"))) }
            assertEquals(emptyList(), store.load())
        } finally { root.toFile().deleteRecursively() }
    }

    @Test fun persistsServerIdentityAndReturnsHostsAsOfflineForRestartDecoration() {
        val root = Files.createTempDirectory("delos-known-hosts")
        try {
            val host = LinuxDiscoveredHost("living-room-service", 48010, listOf("192.0.2.40"),
                serverId = "sunshine-host-uuid", displayName = "LIVING-ROOM-PC")
            val store = LinuxKnownHostStore(root)
            store.add(host)
            assertEquals(host.copy(online = false), store.load().single())
        } finally { root.toFile().deleteRecursively() }
    }

    @Test fun persistsDiscoveredHttpsPortForPinnedReconnects() {
        val root = Files.createTempDirectory("delos-known-host-https-port")
        try {
            val host = LinuxDiscoveredHost("host", 47989, listOf("192.0.2.55"), httpsPort = 48234)
            val store = LinuxKnownHostStore(root)
            store.add(host)
            assertEquals(48234, store.load().single().httpsPort)
        } finally { root.toFile().deleteRecursively() }
    }
}
