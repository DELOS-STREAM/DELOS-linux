// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.discovery.LinuxDiscoveredHost
import com.limelight.desktop.protocol.LinuxGameStreamTransport
import com.limelight.desktop.storage.LinuxHostAppCache
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LinuxHostAppCacheTest {
    @Test fun cachesOnlyTheSuppliedRealHostLibraryAndScopesItByStableHostId() {
        val root = Files.createTempDirectory("delos-game-library-cache")
        try {
            val cache = LinuxHostAppCache(root)
            val host = LinuxDiscoveredHost("vibepollo-instance", 47989, listOf("192.0.2.42"), serverId = "stable-host-id")
            val apps = listOf(
                LinuxGameStreamTransport.GameStreamApp(17, 0, "Host Returned Game", "actual-game-uuid", true),
                LinuxGameStreamTransport.GameStreamApp(23, 1, "Another Host App", "another-uuid", false),
            )
            assertNull(cache.load(host))
            cache.save(host, apps)
            assertEquals(apps, cache.load(host))
            assertNull(cache.load(host.copy(serverId = "different-host-id")))
            assertEquals(setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                Files.getPosixFilePermissions(root.resolve("apps").resolve(Files.list(root.resolve("apps")).use { it.findFirst().orElseThrow().fileName })))
            assertTrue(Files.list(root.resolve("apps")).use { it.count() == 1L })
        } finally { root.toFile().deleteRecursively() }
    }

    @Test fun replacesCacheAtomicallyWhenHostLibraryChanges() {
        val root = Files.createTempDirectory("delos-game-library-refresh")
        try {
            val cache = LinuxHostAppCache(root)
            val host = LinuxDiscoveredHost("sunshine", 47989, listOf("192.0.2.10"), serverId = "server-id")
            cache.save(host, listOf(LinuxGameStreamTransport.GameStreamApp(1, 0, "Old Game", "old", false)))
            val updated = listOf(LinuxGameStreamTransport.GameStreamApp(2, 0, "New Host Game", "new", true))
            cache.save(host.copy(addresses = listOf("192.0.2.11")), updated)
            assertEquals(updated, cache.load(host))
            assertTrue(Files.list(root.resolve("apps")).use { it.count() == 1L })
        } finally { root.toFile().deleteRecursively() }
    }
}
