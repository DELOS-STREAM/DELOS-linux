// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.computers.ComputerDatabaseManager
import com.limelight.desktop.discovery.LinuxDiscoveredHost
import com.limelight.desktop.protocol.LinuxClientIdentity
import com.limelight.desktop.protocol.LinuxHostCertificateStore
import com.limelight.desktop.storage.LegacyMigration
import com.limelight.desktop.storage.LinuxKnownHostStore
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.ShellText
import java.io.File
import java.nio.file.Files
import kotlin.test.*

class LegacyMigrationTest {
    private val uuid = "0E4A6D1C-2A3B-4C5D-8E9F-A0B1C2D3E4F5"

    private fun withDirs(body: (old: java.nio.file.Path, data: File) -> Unit) {
        val root = Files.createTempDirectory("delos-migration")
        try { body(root.resolve("config"), root.resolve("data").toFile()) } finally { root.toFile().deleteRecursively() }
    }

    /** A preview install: an identity, a paired PC with its pinned certificate (the identity's own, as a stand-in) and one without an id. */
    private fun preview(old: java.nio.file.Path): LinuxClientIdentity {
        val identity = LinuxClientIdentity(old.resolve("identity"))
        identity.uniqueId
        val paired = LinuxDiscoveredHost("lees-pc", 47989, listOf("192.168.0.20"), serverId = uuid, displayName = "Lees-Pc", httpsPort = 47984)
        LinuxKnownHostStore(old).add(paired)
        LinuxKnownHostStore(old).add(LinuxDiscoveredHost("manual", 47989, listOf("10.0.0.5")))
        LinuxHostCertificateStore(old.resolve("hosts")).save(paired, identity.clientCertificate)
        return identity
    }

    @Test fun aPreviewPairingMovesIntoTheSharedStoresOnce() = withDirs { old, data ->
        val identity = preview(old)
        LegacyMigration.run(data, old)
        val files = File(data, "files")
        assertContentEquals(Files.readAllBytes(old.resolve("identity/client.crt")), File(files, "client.crt").readBytes())
        assertContentEquals(Files.readAllBytes(old.resolve("identity/client.key")), File(files, "client.key").readBytes())
        assertEquals(identity.uniqueId, File(files, "uniqueid").readText())
        val pcs = ComputerDatabaseManager(Context(data, data, ShellText("en"))).allComputers
        val pc = pcs.single()
        assertEquals(uuid, pc.uuid)
        assertEquals("Lees-Pc", pc.name)
        assertEquals("192.168.0.20", pc.manualAddress.address)
        assertEquals(identity.clientCertificate, pc.serverCert)

        // Once: a PC removed in the shell is not brought back at the next start
        ComputerDatabaseManager(Context(data, data, ShellText("en"))).deleteComputer(pc)
        LegacyMigration.run(data, old)
        assertTrue(ComputerDatabaseManager(Context(data, data, ShellText("en"))).allComputers.isEmpty())
    }

    @Test fun anExistingSharedIdentityIsNeverReplaced() = withDirs { old, data ->
        preview(old)
        val files = File(data, "files").apply { mkdirs() }
        File(files, "uniqueid").writeText("00112233445566ff")
        LegacyMigration.run(data, old)
        assertEquals("00112233445566ff", File(files, "uniqueid").readText())
        assertFalse(File(files, "client.crt").exists())
    }

    @Test fun aFreshInstallHasNothingToMove() = withDirs { old, data ->
        LegacyMigration.run(data, old)
        assertFalse(File(data, "databases").exists())
        assertFalse(File(data, "files/client.crt").exists())
    }
}
