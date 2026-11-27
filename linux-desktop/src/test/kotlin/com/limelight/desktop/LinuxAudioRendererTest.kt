// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.nativeapi.NativeMoonlightCore
import org.junit.Assert.assertTrue
import org.junit.Test

class LinuxAudioRendererTest {
    @Test fun generatedStereoOpusPacketsDecodeToPcmWithoutAudioServer() {
        val result = NativeMoonlightCore.audioSmoke()
        assertTrue(result, result.contains("decoder=opus-multistream"))
        assertTrue(result, result.contains("frames=8"))
        assertTrue(result, result.contains("plc=1"))
        assertTrue(result, result.contains("channels=2 rate=48000"))
        assertTrue(result, result.contains("playback=not-attempted"))
        assertTrue(result, Regex("checksum=(?!0{16})[0-9a-f]{16}").containsMatchIn(result))
    }
}
