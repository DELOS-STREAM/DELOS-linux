// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.nativeapi.NativeMoonlightConnection
import com.limelight.desktop.nativeapi.NativeMoonlightCore
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Assert.assertEquals
import java.nio.file.Files

class FfmpegVideoDecoderTest {
    @Test fun decodesLocallyGeneratedH264AndHevcThroughTheNativeRendererPath() {
        val directory = Files.createTempDirectory("delos-ffmpeg-decoder-test")
        try {
            for ((encoder, codec, output) in listOf(
                Triple("libx264", NativeMoonlightConnection.VIDEO_FORMAT_H264, "sample.h264"),
                Triple("libx265", NativeMoonlightConnection.VIDEO_FORMAT_H265, "sample.hevc"),
            )) {
                val sample = directory.resolve(output)
                val command = mutableListOf(
                    "ffmpeg", "-hide_banner", "-loglevel", "error", "-f", "lavfi", "-i",
                    "testsrc=size=160x90:rate=12", "-frames:v", "6", "-an", "-pix_fmt", "yuv420p",
                    "-c:v", encoder, "-threads", "1", "-preset", "ultrafast",
                )
                if (encoder == "libx265") command += listOf("-x265-params", "pools=1:frame-threads=1:wpp=0")
                command += listOf("-f", if (codec == NativeMoonlightConnection.VIDEO_FORMAT_H264) "h264" else "hevc", sample.toString())
                val process = ProcessBuilder(command).redirectErrorStream(true).start()
                val outputText = process.inputStream.bufferedReader().use { it.readText() }
                assertEquals("Local $encoder sample generation failed: $outputText", 0, process.waitFor())
                val decoded = NativeMoonlightCore.videoSmoke(codec, Files.readAllBytes(sample))
                val frames = Regex("frames=(\\d+)").find(decoded)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                assertTrue("$encoder output was not decoded: $decoded", frames >= 4)
                assertTrue("Diagnostics must distinguish requested VA-API from active decoding: $decoded", decoded.contains("backend=requested=vaapi active="))
                assertTrue("Decoded sample should contain non-black BGRA pixels", Regex("checksum=(?!0{16})[0-9a-f]{16}").containsMatchIn(decoded))
                val software = NativeMoonlightCore.videoSmoke(codec, Files.readAllBytes(sample), forceSoftware = true)
                assertTrue("Explicit software fallback did not decode $encoder output: $software", software.contains("backend=requested=software active=software"))
                val softwareFrames = Regex("frames=(\\d+)").find(software)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                assertTrue("Software output sample was not fully decoded: $software", softwareFrames >= 4)
            }
        } finally {
            directory.toFile().deleteRecursively()
        }
    }
}
