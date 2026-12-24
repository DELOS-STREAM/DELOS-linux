package com.limelight.shell.ui

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopTvTest {
    private fun screen(drm: File, name: String, widthCm: Int, heightCm: Int, connected: Boolean = true) {
        val dir = File(drm, name).apply { mkdirs() }
        File(dir, "status").writeText(if (connected) "connected\n" else "disconnected\n")
        File(dir, "edid").writeBytes(ByteArray(128).also { it[21] = widthCm.toByte(); it[22] = heightCm.toByte() })
    }

    @Test
    fun `Big Picture counts as a TV on a TV-sized screen, not on a handheld or a monitor`() {
        assertTrue(DesktopTv.bigPictureTv(mapOf("SteamTenfoot" to "1"), 55.0))
        assertFalse(DesktopTv.bigPictureTv(mapOf("SteamTenfoot" to "1"), 7.0))
        assertFalse(DesktopTv.bigPictureTv(mapOf("SteamTenfoot" to "1"), 27.0))
        assertFalse(DesktopTv.bigPictureTv(emptyMap(), 55.0))
        assertFalse(DesktopTv.bigPictureTv(mapOf("SteamTenfoot" to "1"), null))
    }

    @Test
    fun `the largest connected screen tells its size`() {
        val drm = Files.createTempDirectory("delos-drm").toFile()
        try {
            assertNull(DesktopTv.screenDiagonalInches(drm))
            screen(drm, "card0-eDP-1", 10, 16)
            screen(drm, "card0-HDMI-A-1", 121, 68)
            screen(drm, "card0-DP-1", 200, 120, connected = false)
            assertEquals(54.6, DesktopTv.screenDiagonalInches(drm)!!, 0.1)
        } finally {
            drm.deleteRecursively()
        }
    }
}
