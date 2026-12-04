package com.limelight.shell.settings

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

class SettingsDeviceTest {
    private fun drm(vararg outputs: Triple<String, String, String>): File {
        val root = Files.createTempDirectory("drm").toFile().apply { deleteOnExit() }
        File(root, "card0").mkdirs() // the card itself is no output
        File(root, "version").writeText("drm 1.1.0\n")
        outputs.forEach { (name, status, modes) ->
            File(root, name).apply { mkdirs(); File(this, "status").writeText("$status\n"); File(this, "modes").writeText(modes) }
        }
        return root
    }

    @Test
    fun `the Steam Deck's panel is its preferred mode, not the scaled X screen`() {
        val root = drm(
            Triple("card1-eDP-1", "connected", "800x1280\n"),
            Triple("card1-DP-1", "disconnected", ""),
        )
        assertEquals(listOf(800 to 1280), panelSizes(root))
    }

    @Test
    fun `each connected screen gives its first mode`() {
        val root = drm(
            Triple("card0-HDMI-A-1", "connected", "3840x2160\n1920x1080\n1280x720\n"),
            Triple("card0-eDP-1", "connected", "2560x1600i\n"),
        )
        assertEquals(listOf(3840 to 2160, 2560 to 1600), panelSizes(root))
    }

    @Test
    fun `no kernel directory gives nothing`() {
        assertEquals(emptyList(), panelSizes(File("/nonexistent-drm")))
    }

    @Test
    fun `the pads' motion rows show on the desktop and default on`() {
        // SDL forwards a pad's gyroscope: the gamepad sensor and Gyro smoothing rows show without device sensors
        val hidden = SettingsCapabilities.motionHiddenKeys(gamepadSensorSdk, hasDeviceSensors = false)
        assertEquals(setOf("checkbox_force_device_motion", "checkbox_gamepad_motion_fallback"), hidden)
        assertEquals(true, gyroSourceEnabled(gamepadSensorSdk, emptyMap<String, Any>()))
    }
}
