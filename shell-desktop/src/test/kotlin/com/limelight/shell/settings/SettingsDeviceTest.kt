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
    fun `the panel's EDID size tells a handheld from a monitor`() {
        val root = drm(Triple("card1-eDP-1", "connected", "800x1280\n"), Triple("card1-DP-1", "connected", "2560x1440\n"))
        // EDID bytes 21 and 22: the Steam Deck's 10 x 16 cm panel (7.4 inches), a 27-inch monitor's 60 x 34 cm
        File(root, "card1-eDP-1/edid").writeBytes(ByteArray(128).also { it[21] = 10; it[22] = 16 })
        File(root, "card1-DP-1/edid").writeBytes(ByteArray(128).also { it[21] = 60; it[22] = 34 })
        // The largest screen counts: a Steam Deck docked to a monitor streams for the monitor
        assertEquals(27.1, panelDiagonalInches(root)!!, 0.1)
        File(root, "card1-DP-1/status").writeText("disconnected\n")
        assertEquals(7.4, panelDiagonalInches(root)!!, 0.1)
        assertEquals(null, panelDiagonalInches(File("/nonexistent-drm")))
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

    @Test
    fun `desktop settings omit controls not applied by the native stream`() {
        val directory = File(".")
        val context = com.limelight.shell.platform.Context(directory, directory, com.limelight.shell.platform.ShellText("en"))
        val hidden = SettingsCapabilities.read(context).hidden
        val unsupported = setOf(
            "pref_low_latency_frame_balance", "checkbox_ultra_low_latency", "checkbox_async_decode",
            "list_frame_generation", "checkbox_enable_audiofx", "checkbox_low_latency_audio",
            // Android-only display and input switches (DELOS-STREAM/DELOS-linux#10)
            "checkbox_auto_orientation", "checkbox_auto_invert_video_resolution", "checkbox_enable_fullexdisplay",
            "checkbox_enforce_display_mode", "checkbox_reduce_refresh_rate", "checkbox_enable_joyconfix",
            "checkbox_force_qwerty", "checkbox_enable_commit_text", "checkbox_ignore_synth_events",
        )
        val available = setOf("list_resolution", "list_audio_config", "checkbox_host_audio", "video_format",
            "checkbox_prevent_packet_loss", "frame_pacing")
        assertEquals(unsupported, hidden.intersect(unsupported))
        assertEquals(emptySet(), hidden.intersect(available))
        val pacing = SettingsCatalog(context).all.first { it.key == "frame_pacing" }
        assertEquals(
            setOf("latency", "balanced", "cap-fps", "smoothness", "fast-vsync", "phase-lock", "warp", "warp2"),
            SettingsCapabilities.read(context).choices(context.resources, pacing, emptyMap<String, Any>()).map { it.value }.toSet(),
        )
    }

    @Test
    fun `Rumble feel shows where the controllers rumble, without the rows of a device's own motor`() {
        val directory = File(".")
        val context = com.limelight.shell.platform.Context(directory, directory, com.limelight.shell.platform.ShellText("en"))
        val ownMotor = setOf("checkbox_vibrate_fallback", "seekbar_vibrate_fallback_strength", "checkbox_vibrate_osc",
            "checkbox_vibrate_keyboard", "checkbox_enable_device_rumble")
        val saved = DesktopControllers.rumble
        try {
            for (rumble in listOf(false, true)) {
                DesktopControllers.rumble = rumble
                val hidden = SettingsCapabilities.read(context).hidden
                assertEquals(!rumble, "list_rumble_feel" in hidden)
                assertEquals(ownMotor, hidden.intersect(ownMotor))
            }
        } finally {
            DesktopControllers.rumble = saved
        }
    }

    @Test
    fun `PyroWave is offered where Vulkan decodes it, without Fast V-Sync and the unported upscaler`() {
        val directory = File(".")
        val context = com.limelight.shell.platform.Context(directory, directory, com.limelight.shell.platform.ShellText("en"))
        val catalog = SettingsCatalog(context).all
        val format = catalog.first { it.key == "video_format" }
        val pacing = catalog.first { it.key == "frame_pacing" }
        val saved = DesktopDecoders.pyroWave
        try {
            DesktopDecoders.pyroWave = false
            assertEquals(false, "pyrowave" in SettingsCapabilities.read(context).choices(context.resources, format, emptyMap<String, Any>()).map { it.value })
            DesktopDecoders.pyroWave = true
            val caps = SettingsCapabilities.read(context)
            assertEquals(true, "pyrowave" in caps.choices(context.resources, format, emptyMap<String, Any>()).map { it.value })
            assertEquals(UPSCALER_KEYS.toSet(), caps.hidden.intersect(UPSCALER_KEYS.toSet()))
            val pyroPacing = caps.choices(context.resources, pacing, mapOf<String, Any>("video_format" to "pyrowave")).map { it.value }
            assertEquals(false, "fast-vsync" in pyroPacing)
            assertEquals(false, "phase-lock" in pyroPacing)
        } finally {
            DesktopDecoders.pyroWave = saved
        }
    }

    @Test
    fun `the upscaler and frame generation rows show where the stream's presenter runs them`() {
        val directory = File(".")
        val context = com.limelight.shell.platform.Context(directory, directory, com.limelight.shell.platform.ShellText("en"))
        val rows = UPSCALER_KEYS.toSet() + "list_frame_generation"
        val saved = DesktopDecoders.delosOutput to DesktopDecoders.frameGeneration
        try {
            DesktopDecoders.delosOutput = false
            DesktopDecoders.frameGeneration = false
            assertEquals(rows, SettingsCapabilities.read(context).hidden.intersect(rows))
            assertEquals(false, SettingsCapabilities.read(context).delosOutput)
            DesktopDecoders.delosOutput = true
            assertEquals(setOf("list_frame_generation"), SettingsCapabilities.read(context).hidden.intersect(rows))
            assertEquals(true, SettingsCapabilities.read(context).delosOutput)
            DesktopDecoders.frameGeneration = true
            assertEquals(emptySet(), SettingsCapabilities.read(context).hidden.intersect(rows))
        } finally {
            DesktopDecoders.delosOutput = saved.first
            DesktopDecoders.frameGeneration = saved.second
        }
    }
}
