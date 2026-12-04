// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.storage

import com.limelight.computers.ComputerDatabaseManager
import com.limelight.desktop.protocol.LinuxHostCertificateStore
import com.limelight.diag.DiagLog
import com.limelight.nvstream.http.ComputerDetails
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.ShellText
import com.limelight.utils.HostIds
import com.limelight.utils.OwnerOnlyFiles
import java.io.File
import java.nio.file.Files
import java.nio.file.Path

/**
 * Once, before the shell starts: what the earlier Linux previews stored under ~/.config/delos (the client identity, the known PCs
 * and their pinned certificates) moves into the shared stores the shell reads (files/client.crt, client.key and uniqueid,
 * databases/computers4.json), so a PC paired with a preview stays paired. The old files stay where they are.
 */
object LegacyMigration {
    private const val MARKER = "linux-preview-migrated"
    private val IDENTITY_FILES = listOf("client.crt", "client.key", "uniqueid")

    fun run(dataDir: File, oldConfig: Path = LinuxProfileStore.defaultConfigDirectory()) {
        val files = File(dataDir, "files")
        val marker = File(files, MARKER)
        if (marker.exists()) return
        if (Files.isDirectory(oldConfig)) {
            val identity = migrateIdentity(oldConfig.resolve("identity"), files)
            val pcs = migratePcs(oldConfig, dataDir)
            DiagLog.i("Migration", "Linux preview data: identity ${if (identity) "moved" else "kept"}, $pcs PC(s) moved") // l10n-ignore
        }
        OwnerOnlyFiles.write(marker, ByteArray(0))
    }

    /** The preview's client certificate, key and id, unless the shared store has an identity already. */
    private fun migrateIdentity(old: Path, files: File): Boolean {
        if (IDENTITY_FILES.any { File(files, it).exists() }) return false
        if (IDENTITY_FILES.any { !Files.isRegularFile(old.resolve(it)) }) return false
        for (name in IDENTITY_FILES) OwnerOnlyFiles.write(File(files, name), Files.readAllBytes(old.resolve(name)))
        return true
    }

    /** The preview's PCs that have a GameStream server id (the shared store's key) and are not stored yet, with their pinned certificate. */
    private fun migratePcs(oldConfig: Path, dataDir: File): Int {
        val hosts = runCatching { LinuxKnownHostStore(oldConfig).load() }.getOrElse {
            DiagLog.w("Migration", "The Linux preview's PC list is unreadable: ${it.message}") // l10n-ignore
            return 0
        }
        if (hosts.isEmpty()) return 0
        val certificates = LinuxHostCertificateStore(oldConfig.resolve("hosts"))
        val database = ComputerDatabaseManager(Context(dataDir, dataDir, ShellText("en")))
        var moved = 0
        for (host in hosts) {
            val uuid = host.serverId?.takeIf(HostIds::isValidUuid) ?: continue
            if (database.getComputerByUUID(uuid) != null) continue
            val details = ComputerDetails().apply {
                this.uuid = uuid
                name = host.displayName
                manualAddress = ComputerDetails.AddressTuple(host.addresses.first(), host.port)
                serverCert = runCatching { certificates.load(host) }.getOrNull()
            }
            if (database.updateComputer(details)) moved++
        }
        return moved
    }
}
