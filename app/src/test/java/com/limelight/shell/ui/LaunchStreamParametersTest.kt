package com.limelight.shell.ui

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class LaunchStreamParametersTest {
    @Test
    fun effectiveDimensionsCodecAndFrameRateAreDisplayedWithoutSubstitution() {
        assertEquals("1920 × 1080 · AV1 · 60 FPS · HDR", formatLaunchStreamParameters(1920, 1080, "AV1", 60, hdr = true))
        assertEquals("1280 × 720 · H.264 · 30 FPS · SDR", formatLaunchStreamParameters(1280, 720, "H.264", 30, hdr = false))
        assertEquals("3840 × 2160 · HEVC · 120 FPS · HDR", formatLaunchStreamParameters(3840, 2160, "HEVC", 120, hdr = true))
        assertEquals("2560 × 1600 · PyroWave · 90 FPS · SDR", formatLaunchStreamParameters(2560, 1600, "PyroWave", 90, hdr = false))
        assertEquals("1080 × 1920 · HEVC Main10 · 144 FPS · SDR", formatLaunchStreamParameters(1080, 1920, "HEVC Main10", 144, hdr = false))
    }

    @Test
    fun floatFrameRatesPreserveCustomFractionsAndOmitAnIntegralDecimalSuffix() {
        assertEquals("1920 × 1080 · AV1 · 60 FPS · SDR", formatLaunchStreamParameters(1920, 1080, "AV1", 60f, hdr = false))
        assertEquals("1920 × 1080 · AV1 · 59.94 FPS · SDR", formatLaunchStreamParameters(1920, 1080, "AV1", 59.94f, hdr = false))
        assertEquals("2560 × 1440 · HEVC · 119.88 FPS · SDR", formatLaunchStreamParameters(2560, 1440, "HEVC", 119.88f, hdr = false))
        assertEquals("1280 × 800 · H.264 · 23.976 FPS · SDR", formatLaunchStreamParameters(1280, 800, "H.264", 23.976f, hdr = false))
    }

    @Test
    fun formattingDoesNotDependOnTheDeviceLocale() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("1920 × 1080 · AV1 · 59.94 FPS · SDR", formatLaunchStreamParameters(1920, 1080, "AV1", 59.94f, hdr = false))
            assertEquals("3840 × 2160 · HEVC · 120 FPS · HDR", formatLaunchStreamParameters(3840, 2160, "HEVC", 120, hdr = true))
        } finally {
            Locale.setDefault(original)
        }
    }
}
