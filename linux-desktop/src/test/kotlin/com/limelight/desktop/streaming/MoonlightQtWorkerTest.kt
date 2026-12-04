// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.desktop.discovery.LinuxDiscoveredHost
import com.limelight.desktop.protocol.LinuxClientIdentity
import com.limelight.desktop.protocol.LinuxGameStreamTransport
import com.limelight.desktop.storage.LinuxDesktopSettings
import com.limelight.desktop.storage.LinuxVideoCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.nio.file.Path

class MoonlightQtWorkerTest {
    @get:Rule val folder = TemporaryFolder()
    private val temp: Path get() = folder.root.toPath()

    @Test
    fun streamCommandUsesUpstreamSessionAndDisplayOptionsWithoutCredentials() {
        val request = request()
        val command = MoonlightQtWorker(Path.of("/tmp/moonlight"), temp.resolve("logs"))
            .command(Path.of("/tmp/moonlight"), request)

        assertEquals("/tmp/moonlight", command.first())
        assertTrue(command.containsAll(listOf("stream", "192.0.2.10", "GoldenEye 007", "--resolution", "1920x1080", "--fps", "60", "--bitrate", "20000", "--display-mode", "fullscreen", "--video-codec", "H.264", "--video-decoder", "auto", "--audio-config", "stereo", "--delos-worker", "--vsync", "--no-frame-pacing", "--no-hdr")))
        assertFalse("normal disconnect must leave the remote game running", command.contains("--quit-after"))
        assertFalse(command.any { it.contains("PRIVATE KEY", ignoreCase = true) || it == request.identity.uniqueId })
    }

    @Test
    fun settingsProfileCarriesTheExistingPairedIdentityAndPinnedHost() {
        val request = request()
        val config = MoonlightQtWorker(Path.of("/tmp/moonlight"), temp.resolve("logs"))
            .createQSettingsProfile(request)

        assertTrue(config.contains("uniqueid=\"${request.identity.uniqueId}\""))
        assertTrue(config.contains("1\\uuid=\"7B07F9D9-F6F6-FE2C-7310-325CCFC2A465\""))
        assertTrue(config.contains("1\\manualaddress=\"192.0.2.10\""))
        assertTrue(config.contains("1\\manualport=47989"))
        assertTrue(config.contains("1\\apps\\1\\id=1801956417"))
        assertTrue(config.contains("1\\apps\\1\\name=\"GoldenEye 007\""))
        assertTrue(config.contains("certificate=@ByteArray(-----BEGIN CERTIFICATE-----\\n"))
        assertTrue(config.contains("key=@ByteArray(-----BEGIN PRIVATE KEY-----\\n"))
        assertTrue(config.contains("1\\srvcert=@ByteArray(-----BEGIN CERTIFICATE-----\\n"))
        assertTrue(config.contains("quitAppAfter=false"))
    }

    @Test
    fun profileAndCommandPreserveWindowedAndSoftwareFallbackSettings() {
        val request = request().copy(settings = LinuxDesktopSettings(fullscreen = false, decoder = com.limelight.desktop.storage.LinuxDecoderPreference.SOFTWARE, codec = LinuxVideoCodec.HEVC))
        val worker = MoonlightQtWorker(Path.of("/tmp/moonlight"), temp.resolve("logs"))
        val command = worker.command(Path.of("/tmp/moonlight"), request)
        val config = worker.createQSettingsProfile(request)

        assertTrue(command.containsAll(listOf("--display-mode", "windowed", "--video-codec", "HEVC", "--video-decoder", "software")))
    }

    @Test
    fun framePacingPreferenceMatchesWorkerCliAndProfile() {
        val request = request().copy(settings = LinuxDesktopSettings(framePacing = true))
        val worker = MoonlightQtWorker(Path.of("/tmp/moonlight"), temp.resolve("logs"))
        val command = worker.command(Path.of("/tmp/moonlight"), request)
        val profile = worker.createQSettingsProfile(request)

        assertTrue(command.contains("--frame-pacing"))
        assertFalse(command.contains("--no-frame-pacing"))
        assertTrue(profile.contains("framepacing=true"))
    }

    @Test
    fun namesWithCommasAndQuotesStayOneQuotedValue() {
        val base = request()
        val app = base.app.copy(name = "Half-Life 2, \"Episode\" One")
        val config = MoonlightQtWorker(Path.of("/tmp/moonlight"), temp.resolve("logs")).createQSettingsProfile(base.copy(app = app))
        assertTrue(config.contains("1\\apps\\1\\name=\"Half-Life 2, \\\"Episode\\\" One\""))
    }

    @Test
    fun aTitleStartingWithADashIsRefusedBeforeAnythingStarts() {
        val base = request()
        val failure = runCatching {
            MoonlightQtWorker(Path.of("/bin/sh"), temp.resolve("logs")).start(base.copy(app = base.app.copy(name = "-fullscreen")))
        }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException && failure.message!!.contains("starts with '-'"))
    }

    @Test
    fun onlyTheNewestWorkerLogsAreKept() {
        val logs = folder.newFolder("logs").toPath()
        repeat(25) { i ->
            val log = java.nio.file.Files.writeString(logs.resolve("worker-$i.log"), "x")
            java.nio.file.Files.setLastModifiedTime(log, java.nio.file.attribute.FileTime.fromMillis(1_000L * i))
        }
        java.nio.file.Files.writeString(logs.resolve("notes.txt"), "keep")
        MoonlightQtWorker.pruneLogs(logs)
        val left = java.nio.file.Files.list(logs).use { it.map { p -> p.fileName.toString() }.toList() }
        assertEquals(MoonlightQtWorker.KEEP_LOGS - 1, left.count { it.startsWith("worker-") })
        assertTrue("worker-24.log" in left && "worker-5.log" !in left && "notes.txt" in left)
    }

    @Test
    fun profilesLiveOwnerOnlyInTheRuntimeDirectory() {
        val runtime = folder.newFolder("runtime").toPath()
        val root = MoonlightQtWorker.profileRoot(runtime.toString())
        assertEquals(runtime.resolve("delos"), root)
        assertEquals("rwx------", java.nio.file.attribute.PosixFilePermissions.toString(java.nio.file.Files.getPosixFilePermissions(root)))
        assertEquals(Path.of(System.getProperty("java.io.tmpdir")), MoonlightQtWorker.profileRoot(null))
    }

    @Test
    fun staleProfilesAreSweptAndOtherFilesKept() {
        val root = folder.newFolder("sweep").toPath()
        val stale = java.nio.file.Files.createDirectories(root.resolve("delos-moonlight-profile-123/config"))
        java.nio.file.Files.writeString(stale.resolve("Moonlight.conf"), "key")
        val other = java.nio.file.Files.createDirectory(root.resolve("keep-me"))
        MoonlightQtWorker.sweepStaleProfiles(root)
        assertFalse(java.nio.file.Files.exists(root.resolve("delos-moonlight-profile-123")))
        assertTrue(java.nio.file.Files.exists(other))
    }

    private fun request(): MoonlightQtWorker.Request {
        val identity = LinuxClientIdentity(temp.resolve("identity"))
        val host = LinuxDiscoveredHost(
            name = "Lees-Pc", port = 47989, addresses = listOf("192.0.2.10"),
            serverId = "7B07F9D9-F6F6-FE2C-7310-325CCFC2A465", paired = true,
        )
        val app = LinuxGameStreamTransport.GameStreamApp(1801956417, 15, "GoldenEye 007", "app-uuid", false)
        return MoonlightQtWorker.Request(host, app, identity.clientCertificate, identity, LinuxDesktopSettings())
    }
}
