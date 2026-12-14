package com.limelight.shell.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeviceDetailsTest {
    private val units = DeviceDetails.Units(cores = { "$it cores" }, gigabytes = { "$it GB" }, hertz = { "$it Hz" }, hdr = "HDR")

    @Test fun snapdragonIdsGetTheirMarketingName() {
        assertEquals("Snapdragon 8 Gen 2", DeviceDetails.chipName("QTI", "SM8550"))
        assertEquals("Snapdragon 8 Gen 2", DeviceDetails.chipName("QTI", "QCS8550"))
        assertEquals("Snapdragon 8 Elite", DeviceDetails.chipName("QTI", "SM8750"))
        assertEquals("Dimensity 9000", DeviceDetails.chipName("Mediatek", "MT6983"))
    }

    @Test fun anUnknownChipKeepsItsIdWithTheMakersOwnName() {
        assertEquals("Qualcomm SM4450", DeviceDetails.chipName("QTI", "SM4450"))
        assertEquals("Google Tensor G3", DeviceDetails.chipName("Google", "Tensor G3"))
        assertEquals("MediaTek MT6878", DeviceDetails.chipName("Mediatek", "MT6878"))
        assertNull(DeviceDetails.chipName("QTI", ""))
        // An older Android's hardware code name is not a chip name
        assertNull(DeviceDetails.knownChip("qcom"))
    }

    @Test fun memoryIsTheSoldSizeAboveWhatTheSystemReports() {
        val gib = 1024L * 1024L * 1024L
        assertEquals(12, DeviceDetails.memoryGb((11.2 * gib).toLong()))
        assertEquals(16, DeviceDetails.memoryGb((14.9 * gib).toLong()))
        assertEquals(8, DeviceDetails.memoryGb(8 * gib))
        assertEquals(6, DeviceDetails.memoryGb((5.4 * gib).toLong()))
        assertEquals(192, DeviceDetails.memoryGb(150 * gib))
        assertNull(DeviceDetails.memoryGb(0))
    }

    @Test fun theOdinTwoPortalIsNamedWithItsEditionByMemory() {
        assertEquals("AYN Odin 2 Portal Max", DeviceDetails.deviceName("AYN", "Odin2 Portal", 16))
        assertEquals("AYN Odin 2 Portal Pro", DeviceDetails.deviceName("AYN", "Odin2 Portal", 12))
        assertEquals("AYN Odin 2 Portal", DeviceDetails.deviceName("AYN", "Odin2 Portal", null))
        assertEquals("Google Pixel 8", DeviceDetails.deviceName("Google", "Pixel 8"))
        assertEquals("Samsung SM-S918B", DeviceDetails.deviceName("samsung", "SM-S918B"))
        assertEquals("Retroid Pocket 5", DeviceDetails.deviceName("Retroid", "Retroid Pocket 5"))
    }

    @Test fun coresAreCountedFromTheKernelsList() {
        assertEquals(8, DeviceDetails.coreCount("0-7\n"))
        assertEquals(8, DeviceDetails.coreCount("0-3,4-7"))
        assertEquals(1, DeviceDetails.coreCount("0"))
        assertNull(DeviceDetails.coreCount("garbage"))
    }

    @Test fun glStringsReadAsTheChipAndItsDriver() {
        assertEquals("Adreno 740", DeviceDetails.graphicsChip("Adreno (TM) 740"))
        assertEquals("AMD Custom GPU 0405", DeviceDetails.graphicsChip("AMD Custom GPU 0405 (radeonsi, vangogh, LLVM 15.0.7, DRM 3.54)"))
        assertEquals("OpenGL ES 3.2 · Adreno driver 744.12", DeviceDetails.graphicsDriver("OpenGL ES 3.2 V@0744.12 (GIT@a8017ed, I7d5ef2ab5b, 1702380913) (Date:12/12/23)"))
        assertEquals("OpenGL ES 3.2 · Mali driver r38p1", DeviceDetails.graphicsDriver("OpenGL ES 3.2 v1.r38p1-01eac0.c1a71ccca2acf211eb87c5db5322f569"))
        assertEquals("OpenGL 4.6 · Mesa 24.1.2", DeviceDetails.graphicsDriver("4.6 (Core Profile) Mesa 24.1.2"))
    }

    @Test fun rowsWithoutAValueAreLeftOut() {
        val details = DeviceDetails(device = "AYN Odin 2 Portal Max", platform = " ", processor = "Snapdragon 8 Gen 2", cores = 8,
            display = GpuDisplay(1920, 1080, 120f, hdr = true), memoryGb = 16)
        assertEquals(listOf(
            DeviceDetails.Row.DEVICE to "AYN Odin 2 Portal Max",
            DeviceDetails.Row.PROCESSOR to "Snapdragon 8 Gen 2 · 8 cores",
            DeviceDetails.Row.DISPLAY to "1920 × 1080 · 120 Hz · HDR",
            DeviceDetails.Row.MEMORY to "16 GB",
        ), details.rows(units))
        assertEquals(listOf(DeviceDetails.Row.PROCESSOR to "4 cores"), DeviceDetails(cores = 4).rows(units))
        assertEquals(emptyList<Pair<DeviceDetails.Row, String>>(), DeviceDetails().rows(units))
    }
}
