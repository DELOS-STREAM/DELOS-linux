// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import com.limelight.binding.input.razer.RazerHaptics
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Kishi's haptics node in sysfs, and what a Linux stream writes to it. */
class RazerHapticsHidrawTest {
    private val root = Files.createTempDirectory("hidraw").toFile()
    private val sysfs = File(root, "sys").apply { mkdirs() }
    private val dev = File(root, "dev").apply { mkdirs() }

    private fun node(name: String, id: String, descriptor: ByteArray) {
        val device = File(sysfs, "$name/device").apply { mkdirs() }
        File(device, "uevent").writeText("DRIVER=hid-generic\nHID_ID=$id\nHID_NAME=Razer\n")
        File(device, "report_descriptor").writeBytes(descriptor)
        File(dev, name).writeBytes(ByteArray(0))
    }

    private val gamepadPage = byteArrayOf(0x05, 0x01, 0x09, 0x05)
    private val hapticsPage = byteArrayOf(0x06, 0x0E, 0x00, 0x0A, 0x00, 0x20)

    @Test fun findsOnlyTheHapticsInterfaceOfAKishi() {
        node("hidraw0", "0003:00001532:00000729", gamepadPage)
        node("hidraw2", "0003:00001532:00000729", hapticsPage)
        node("hidraw3", "0003:0000054C:00000CE6", hapticsPage)
        val nodes = RazerHapticsHidraw.nodes(sysfs, dev)
        assertEquals(listOf(RazerHapticsHidraw.Node(File(dev, "hidraw2"), 0x0729)), nodes)
    }

    @Test fun readsTheFirstUsagePage() {
        assertEquals(0x0E, RazerHapticsHidraw.firstUsagePage(hapticsPage))
        assertEquals(0x01, RazerHapticsHidraw.firstUsagePage(gamepadPage))
        assertEquals(0x0C, RazerHapticsHidraw.firstUsagePage(byteArrayOf(0xA1.toByte(), 0x01, 0x05, 0x0C)))
        assertNull(RazerHapticsHidraw.firstUsagePage(byteArrayOf(0x09, 0x01)))
    }

    @Test fun aKishiRumbleWritesFramesAndTheEndWritesTheSilentFrame() {
        node("hidraw2", "0003:00001532:00000729", hapticsPage)
        val output = RazerHapticsHidraw(onDead = {}, sysfs = sysfs, dev = dev)
        val kishi = intArrayOf((0x1532 shl 16) or 0x0729)
        assertFalse(output.rumble(intArrayOf((0x045E shl 16) or 0x0B13), 0x8080, 0x8080))
        assertTrue(output.rumble(kishi, 128 * 257, 128 * 257))
        output.close()
        val written = File(dev, "hidraw2").readBytes()
        // At least the first frame and the silent frame; the 30 ms clock may add frames in between
        assertTrue(written.size >= 128 && written.size % 64 == 0)
        assertArrayEquals(RazerHaptics.report(128, 128), written.copyOfRange(0, 64))
        assertArrayEquals(RazerHaptics.silentReport(), written.copyOfRange(written.size - 64, written.size))
        assertFalse(output.rumble(kishi, 65535, 65535))
    }

    @Test fun noNodeMeansSdlKeepsTheRumble() {
        val output = RazerHapticsHidraw(onDead = {}, sysfs = sysfs, dev = dev)
        assertFalse(output.rumble(intArrayOf((0x1532 shl 16) or 0x0729), 65535, 0))
        output.close()
    }
}
