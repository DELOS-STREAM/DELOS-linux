// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.discovery.LinuxDiscoveredHost
import com.limelight.desktop.storage.LinuxHostArtworkStore
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission

class LinuxHostArtworkStoreTest {
    @Test fun storesOnlyRealHostArtworkPerHostAndApplicationWithPrivatePermissions() {
        val root = Files.createTempDirectory("delos-host-artwork-test")
        try {
            val store = LinuxHostArtworkStore(root)
            val pc = LinuxDiscoveredHost("Lees-Pc", 47989, listOf("192.168.0.42"), serverId = "vibepollo-host")
            val other = LinuxDiscoveredHost("Other PC", 47989, listOf("192.0.2.10"), serverId = "other-host")
            val actualAsset = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte())
            assertNull(store.load(pc, 16))
            store.save(pc, 16, actualAsset)
            assertArrayEquals(actualAsset, store.load(pc, 16))
            assertNull("A different host must not see another host's asset", store.load(other, 16))
            assertNull("A different GameStream app ID must not reuse the asset", store.load(pc, 17))
            val file = Files.list(root.resolve("artwork")).use { it.findFirst().orElseThrow() }
            assertTrue(Files.getPosixFilePermissions(file).contains(PosixFilePermission.OWNER_READ))
            assertThrows(IllegalArgumentException::class.java) { store.save(pc, 17, byteArrayOf()) }
        } finally { root.toFile().deleteRecursively() }
    }
}
