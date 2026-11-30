// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.storage.LinuxDecoderPreference
import com.limelight.desktop.storage.LinuxDesktopSettings
import com.limelight.desktop.storage.LinuxDesktopSettingsStore
import com.limelight.desktop.storage.LinuxVideoCodec
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LinuxDesktopSettingsStoreTest {
    @Test fun roundTripsValidatedStreamAndPresentationPreferences() {
        val root = Files.createTempDirectory("delos-linux-settings-test")
        try {
            val store = LinuxDesktopSettingsStore(root)
            val expected = LinuxDesktopSettings(
                width = 3840, height = 2160, framesPerSecond = 120, bitrateKbps = 50_000,
                codec = LinuxVideoCodec.HEVC, decoder = LinuxDecoderPreference.AUTO,
                audioChannels = 6, fullscreen = true, framePacing = true,
            )
            store.save(expected)
            assertEquals(expected, store.load())
            assertEquals(0x3f, store.load().streamRequest().audioChannelMask)
            assertEquals(setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                Files.getPosixFilePermissions(root.resolve("desktop.properties")))
        } finally { root.toFile().deleteRecursively() }
    }

    @Test fun usesDefaultsAndIgnoresOutOfRangeValues() {
        val root = Files.createTempDirectory("delos-linux-settings-test")
        try {
            val store = LinuxDesktopSettingsStore(root)
            assertEquals(LinuxDesktopSettings(), store.load())
            assertEquals(1920, store.load().width)
            assertEquals(1080, store.load().height)
            assertEquals(20_000, store.load().bitrateKbps)
            Files.writeString(root.resolve("desktop.properties"), "version=2\nwidth=1280\nheight=720\nfps=60\nbitrateKbps=10000\ncodec=H264\n")
            assertEquals(LinuxDesktopSettings(), store.load(),
                "The previous out-of-box preset migrates to the requested 1080p60 H.264 20 Mbps preset")
            Files.writeString(root.resolve("desktop.properties"), "version=1\nwidth=100000\nfps=999\ncodec=INVALID\naudioChannels=7\n")
            val loaded = store.load()
            assertEquals(4096, loaded.width)
            assertEquals(240, loaded.framesPerSecond)
            assertEquals(LinuxVideoCodec.H264, loaded.codec)
            assertEquals(2, loaded.audioChannels)
            assertTrue(loaded.fullscreen, "Missing fullscreen preference defaults to fullscreen")
            assertFalse(loaded.framePacing, "Frame pacing defaults to Moonlight's default-off behavior")
            Files.writeString(root.resolve("desktop.properties"), "version=1\nfullscreen=false\n")
            assertFalse(store.load().fullscreen, "An explicit version 1 windowed preference is preserved")
            store.save(loaded.copy(fullscreen = false))
            assertFalse(store.load().fullscreen, "The version 2 windowed preference persists")
        } finally { root.toFile().deleteRecursively() }
    }
}
