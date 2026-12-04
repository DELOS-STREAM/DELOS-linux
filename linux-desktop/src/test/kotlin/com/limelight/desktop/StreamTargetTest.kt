// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.DelosStreamActivity
import com.limelight.desktop.protocol.LinuxClientIdentity
import com.limelight.desktop.streaming.StreamTarget
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Intent
import com.limelight.shell.platform.ShellText
import java.nio.file.Files
import kotlin.test.*

class StreamTargetTest {
    private fun request(cert: ByteArray?): Intent {
        val root = Files.createTempDirectory("delos-intent").toFile()
        val intent = Intent().setClassName(Context(root, root, ShellText("en")), DelosStreamActivity::class.java.name)
            .putExtra(DelosStreamActivity.EXTRA_HOST, "192.168.0.20")
            .putExtra(DelosStreamActivity.EXTRA_PORT, 47989)
            .putExtra(DelosStreamActivity.EXTRA_HTTPS_PORT, 48010)
            .putExtra(DelosStreamActivity.EXTRA_PC_UUID, "0E4A6D1C-2A3B-4C5D-8E9F-A0B1C2D3E4F5")
            .putExtra(DelosStreamActivity.EXTRA_PC_NAME, "Lees-Pc")
            .putExtra(DelosStreamActivity.EXTRA_APP_ID, 881448767)
            .putExtra(DelosStreamActivity.EXTRA_APP_UUID, "A1B2")
            .putExtra(DelosStreamActivity.EXTRA_APP_NAME, "Desktop")
        root.deleteRecursively()
        return if (cert != null) intent.putExtra(DelosStreamActivity.EXTRA_SERVER_CERT, cert) else intent
    }

    @Test fun theShellsStreamRequestNamesThePairedPcAndGame() {
        val dir = Files.createTempDirectory("delos-identity")
        try {
            val cert = LinuxClientIdentity(dir).clientCertificate
            val target = StreamTarget.from(request(cert.encoded))
            assertEquals(listOf("192.168.0.20"), target.host.addresses)
            assertEquals(47989, target.host.port)
            assertEquals(48010, target.host.httpsPort)
            assertEquals("0E4A6D1C-2A3B-4C5D-8E9F-A0B1C2D3E4F5", target.host.serverId)
            assertTrue(target.host.paired)
            assertEquals(cert, target.certificate)
            assertEquals(Triple(881448767, "A1B2", "Desktop"), Triple(target.appId, target.appUuid, target.appName))
        } finally { dir.toFile().deleteRecursively() }
    }

    @Test fun anUnpairedPcIsRefused() {
        assertFailsWith<IllegalArgumentException> { StreamTarget.from(request(null)) }
    }
}
