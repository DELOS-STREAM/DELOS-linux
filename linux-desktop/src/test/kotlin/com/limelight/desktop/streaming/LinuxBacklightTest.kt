// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The panel's backlight behind the stream menu's brightness slider. */
class LinuxBacklightTest {
    private fun backlights(vararg devices: Triple<String, String, Pair<Int, Int>>): File {
        val root = Files.createTempDirectory("backlight").toFile()
        for ((name, type, values) in devices) File(root, name).apply {
            mkdirs()
            File(this, "type").writeText("$type\n")
            File(this, "max_brightness").writeText("${values.first}\n")
            File(this, "brightness").writeText("${values.second}\n")
        }
        return root
    }

    @Test
    fun theSliderSetsTheFirmwareBacklightAndTheStreamEndGivesItsValueBack() {
        val written = mutableListOf<String>()
        val root = backlights(Triple("acpi_video0", "firmware", 100 to 40), Triple("amdgpu_bl0", "raw", 600000 to 121275))
        val light = LinuxBacklight.open(root) { name, value -> written += "$name $value"; true }!!
        assertEquals(40, light.percent)
        light.set(55)
        assertEquals(55, light.percent)
        light.restore()
        assertEquals(listOf("acpi_video0 40", "acpi_video0 55", "acpi_video0 40"), written)
    }

    @Test
    fun theDeckPanelReadsAsAndroidsRoundedPercent() {
        val root = backlights(Triple("amdgpu_bl0", "raw", 600000 to 121275))
        val light = LinuxBacklight.open(root) { _, _ -> true }!!
        assertEquals(20, light.percent)
        assertEquals(1, LinuxBacklight.value(0, 600000))
        assertEquals(330000, LinuxBacklight.value(55, 600000))
    }

    @Test
    fun noBacklightOrARefusingSessionHidesTheSlider() {
        assertNull(LinuxBacklight.open(Files.createTempDirectory("none").toFile()) { _, _ -> true })
        assertNull(LinuxBacklight.open(backlights(Triple("amdgpu_bl0", "raw", 600000 to 121275))) { _, _ -> false })
    }
}
