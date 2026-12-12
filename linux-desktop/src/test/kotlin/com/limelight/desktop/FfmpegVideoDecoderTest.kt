// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.nativeapi.NativeMoonlightConnection
import com.limelight.desktop.nativeapi.NativeMoonlightCore
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Assert.assertEquals
import java.nio.file.Files

class FfmpegVideoDecoderTest {
    @Test fun delayedAndReorderedFramesKeepTheirOwnMetadataThroughFlush() {
        val sample = Files.createTempFile("delos-reordered-video", ".h264")
        try {
            val process = ProcessBuilder("ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-f", "lavfi", "-i",
                "testsrc2=size=160x96:rate=30", "-frames:v", "36", "-an", "-pix_fmt", "yuv420p", "-c:v", "libx264",
                "-threads", "1", "-preset", "fast", "-bf", "2", "-g", "36", "-x264-params", "b-adapt=0:scenecut=0",
                "-f", "h264", sample.toString()).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            assertEquals("Fixture generation: $output", 0, process.waitFor())
            val result = NativeMoonlightCore.videoSmoke(NativeMoonlightConnection.VIDEO_FORMAT_H264,
                Files.readAllBytes(sample), forceSoftware = true)
            assertTrue(result, result.contains("frames=36 delivered=36 dropped=0"))
            assertTrue("Every delayed output must retain its originating packet identity: $result", result.contains("uniqueFrameNumbers=36 "))
            assertTrue("The fixture must exercise output reordering: $result", Regex("reorderedFrames=[1-9][0-9]*").containsMatchIn(result))
            assertTrue("Frame identity and timestamp must stay paired: $result", result.contains("invalidFrameMetadata=0"))
        } finally { Files.deleteIfExists(sample) }
    }

    @Test fun rejectsAValidButCompletelyBlackVideoSampleAsVisibleContent() {
        val sample = Files.createTempFile("delos-black-video-test", ".h264")
        try {
            val process = ProcessBuilder(
                "ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-f", "lavfi", "-i",
                "color=c=black:size=160x90:rate=30", "-frames:v", "8", "-an", "-pix_fmt", "yuv420p",
                "-c:v", "libx264", "-threads", "1", "-preset", "ultrafast", "-f", "h264", sample.toString(),
            ).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            assertEquals("Local black sample generation failed: $output", 0, process.waitFor())
            val failure = runCatching {
                NativeMoonlightCore.videoSmoke(NativeMoonlightConnection.VIDEO_FORMAT_H264, Files.readAllBytes(sample), forceSoftware = true)
            }.exceptionOrNull()
            assertTrue("A black frame sequence must not qualify as visible video", failure?.message?.contains("FFmpeg could not decode the sample") == true)
        } finally {
            Files.deleteIfExists(sample)
        }
    }

    @Test fun continuouslyDecodesAndDeliversMultiFrameH264AndHevcAcrossRepeatedDecoderLifecycles() {
        val directory = Files.createTempDirectory("delos-ffmpeg-decoder-test")
        try {
            for ((encoder, codec, output) in listOf(
                Triple("libx264", NativeMoonlightConnection.VIDEO_FORMAT_H264, "sample.h264"),
                Triple("libx265", NativeMoonlightConnection.VIDEO_FORMAT_H265, "sample.hevc"),
            )) {
                val sample = directory.resolve(output)
                val command = mutableListOf(
                    "ffmpeg", "-hide_banner", "-loglevel", "error", "-f", "lavfi", "-i",
                    "testsrc=size=160x90:rate=30", "-frames:v", "36", "-an", "-pix_fmt", "yuv420p",
                    "-c:v", encoder, "-threads", "1", "-preset", "ultrafast",
                )
                if (encoder == "libx265") command += listOf("-x265-params", "pools=1:frame-threads=1:wpp=0")
                command += listOf("-f", if (codec == NativeMoonlightConnection.VIDEO_FORMAT_H264) "h264" else "hevc", sample.toString())
                val process = ProcessBuilder(command).redirectErrorStream(true).start()
                val outputText = process.inputStream.bufferedReader().use { it.readText() }
                assertEquals("Local $encoder sample generation failed: $outputText", 0, process.waitFor())
                repeat(3) { lifecycle ->
                    val decoded = NativeMoonlightCore.videoSmoke(codec, Files.readAllBytes(sample))
                    assertTrue("$encoder output was not decoded in lifecycle $lifecycle: $decoded", decoded.contains("frames=36 "))
                    assertTrue("Every decoded frame should reach the native presentation callback: $decoded", decoded.contains("delivered=36 dropped=0"))
                    assertTrue("Decoded metadata must retain all input frame identities: $decoded", decoded.contains("uniqueFrameNumbers=36 "))
                    assertTrue("Decoder packet/frame diagnostics are missing: $decoded", decoded.contains("packets=") && decoded.contains("errors=0"))
                    assertTrue("Diagnostics must distinguish automatic selection from the active decoder: $decoded", Regex("backend=requested=auto active=[^ ]+").containsMatchIn(decoded))
                    assertTrue("Smoke validation must sample the picture's luma and chroma: $decoded", Regex("pictureSamples=[1-9][0-9]* visibleSamples=[1-9][0-9]*").containsMatchIn(decoded))
                    assertTrue("Generated video should contain changing visible frame content: $decoded", Regex("variedContentFrames=([2-9]|[1-9][0-9]+)").containsMatchIn(decoded))
                    assertTrue("Decoded output content checksum is missing: $decoded", Regex("contentChecksum=(?!0{16})[0-9a-f]{16}").containsMatchIn(decoded))

                    val software = NativeMoonlightCore.videoSmoke(codec, Files.readAllBytes(sample), forceSoftware = true)
                    assertTrue("Explicit software fallback did not decode $encoder output: $software", software.contains("backend=requested=software active=software"))
                    assertTrue("Software decoder must deliver all frames and close cleanly: $software", software.contains("frames=36 delivered=36 dropped=0") && software.contains("errors=0"))
                }
            }
        } finally {
            directory.toFile().deleteRecursively()
        }
    }
}
