package com.limelight.shell.system

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LinuxBatteryTest {
    private fun File.put(path: String, text: String) = File(this, path).apply { parentFile.mkdirs(); writeText(text) }

    private fun File.supply(name: String, capacity: Int, scope: String?) {
        put("sys/class/power_supply/$name/type", "Battery")
        put("sys/class/power_supply/$name/capacity", "$capacity")
        put("sys/class/power_supply/$name/status", "Discharging")
        if (scope != null) put("sys/class/power_supply/$name/scope", scope)
    }

    @Test
    fun `a pad's battery is never shown as the computer's`() {
        val root = Files.createTempDirectory("delos-battery").toFile()
        try {
            // A desktop PC with a DualSense: sorted first, but its scope is Device
            root.supply("ps-controller-battery-aa", 40, "Device")
            assertNull(LinuxSystem.battery(root))
            // A Steam Deck with the same pad: the Deck's own battery (no scope, or System) is the one
            root.supply("BAT1", 80, null)
            assertEquals(0.8f, LinuxSystem.battery(root)!!.level, 1e-3f)
        } finally {
            root.deleteRecursively()
        }
    }
}
