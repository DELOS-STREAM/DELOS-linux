// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.nativeapi.LinuxGraphicsDiagnostics
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class LinuxGraphicsDiagnosticsTest {
    @Test fun inventoriesMultipleGpuDevicesAndActiveSessionWithoutVendorAssumptions() {
        val root = Files.createTempDirectory("delos-graphics-inventory")
        try {
            val drm = Files.createDirectories(root.resolve("drm"))
            val card0 = Files.createDirectories(drm.resolve("card0/device"))
            Files.writeString(card0.resolve("vendor"), "0x8086")
            Files.writeString(card0.resolve("device"), "0x1234")
            val card1 = Files.createDirectories(drm.resolve("card1/device"))
            Files.writeString(card1.resolve("vendor"), "0x1002")
            Files.writeString(card1.resolve("device"), "0xabcd")
            val nodes = Files.createDirectories(root.resolve("dri"))
            Files.createFile(nodes.resolve("renderD129"))
            val osRelease = Files.writeString(root.resolve("os-release"), "PRETTY_NAME=Test Linux\n")
            val output = LinuxGraphicsDiagnostics.report(drm, nodes, osRelease,
                environment = mapOf("XDG_SESSION_TYPE" to "wayland", "SKIKO_RENDER_API" to "SOFTWARE"), properties = emptyMap())
            assertTrue(output.contains("distribution=Test Linux"))
            assertTrue(output.contains("session=wayland"))
            assertTrue(output.contains("renderD129"))
            assertTrue(output.contains("card0: vendor=0x8086"))
            assertTrue(output.contains("card1: vendor=0x1002"))
            assertTrue(output.contains("Skiko requested rendering API=SOFTWARE"))
        } finally {
            root.toFile().deleteRecursively()
        }
    }
}
