// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.DelosStreamActivity
import com.limelight.desktop.protocol.LinuxClientIdentity
import com.limelight.desktop.storage.LinuxVideoCodec
import com.limelight.desktop.streaming.LinuxStreamLauncher
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Intent
import com.limelight.shell.platform.ShellText
import java.nio.file.Files
import kotlin.test.*

class LinuxStreamLauncherTest {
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
            val target = LinuxStreamLauncher.Target.from(request(cert.encoded))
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
        assertFailsWith<IllegalArgumentException> { LinuxStreamLauncher.Target.from(request(null)) }
    }

    @Test fun theWorkerStreamsWithTheProfilesSettings() {
        val prefs = PreferenceConfiguration().apply {
            width = 1280; height = 800; fps = 90f; bitrate = 35_000
            videoFormat = PreferenceConfiguration.FormatOption.FORCE_HEVC
            audioConfiguration = MoonBridge.AudioConfiguration(6, 0x3f)
            framePacing = PreferenceConfiguration.FRAME_PACING_MIN_LATENCY
        }
        val settings = LinuxStreamLauncher.settings(prefs, fullscreen = false)
        assertEquals(listOf(1280, 800, 90, 35_000, 6), listOf(settings.width, settings.height, settings.framesPerSecond, settings.bitrateKbps, settings.audioChannels))
        assertEquals(LinuxVideoCodec.HEVC, settings.codec)
        assertFalse(settings.framePacing)
        assertFalse(settings.fullscreen)
        prefs.videoFormat = PreferenceConfiguration.FormatOption.AUTO
        prefs.framePacing = PreferenceConfiguration.FRAME_PACING_BALANCED
        val auto = LinuxStreamLauncher.settings(prefs, fullscreen = true)
        assertEquals(LinuxVideoCodec.H264, auto.codec)
        assertTrue(auto.framePacing)
    }
}
