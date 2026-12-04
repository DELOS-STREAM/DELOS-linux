// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.DelosStreamActivity
import com.limelight.desktop.discovery.LinuxDiscoveredHost
import com.limelight.nvstream.http.NvHTTP
import com.limelight.shell.platform.Intent
import java.io.ByteArrayInputStream
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/** What to stream: the paired PC ([host], its pinned [certificate]) and the game. */
data class StreamTarget(val host: LinuxDiscoveredHost, val certificate: X509Certificate, val appId: Int, val appUuid: String, val appName: String) {
    companion object {
        /** The target of the shell's stream request (ServerHelper.createStartIntent's extras); throws when a needed extra is missing. */
        fun from(intent: Intent): StreamTarget {
            val address = requireNotNull(intent.getStringExtra(DelosStreamActivity.EXTRA_HOST)) { "The stream request has no PC address" }
            val uuid = requireNotNull(intent.getStringExtra(DelosStreamActivity.EXTRA_PC_UUID)) { "The stream request has no PC id" }
            val name = intent.getStringExtra(DelosStreamActivity.EXTRA_PC_NAME)?.takeIf { it.isNotBlank() } ?: address
            val der = requireNotNull(intent.getByteArrayExtra(DelosStreamActivity.EXTRA_SERVER_CERT)) { "The PC is not paired (no pinned certificate)" }
            val certificate = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der)) as X509Certificate
            val port = intent.getIntExtra(DelosStreamActivity.EXTRA_PORT, NvHTTP.DEFAULT_HTTP_PORT)
            // GameStream's default HTTPS port (NvHTTP keeps its constant private)
            val httpsPort = intent.getIntExtra(DelosStreamActivity.EXTRA_HTTPS_PORT, 0).takeIf { it > 0 } ?: 47984
            val host = LinuxDiscoveredHost(name, port, listOf(address), serverId = uuid, displayName = name, online = true, paired = true, httpsPort = httpsPort)
            return StreamTarget(host, certificate, intent.getIntExtra(DelosStreamActivity.EXTRA_APP_ID, 0),
                intent.getStringExtra(DelosStreamActivity.EXTRA_APP_UUID).orEmpty(), intent.getStringExtra(DelosStreamActivity.EXTRA_APP_NAME).orEmpty())
        }
    }
}
