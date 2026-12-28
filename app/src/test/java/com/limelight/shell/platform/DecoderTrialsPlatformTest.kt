package com.limelight.shell.platform

import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaFormat
import android.view.Display
import androidx.test.core.app.ApplicationProvider
import com.limelight.shell.settings.DecoderLimits
import com.limelight.shell.settings.Decoding
import com.limelight.shell.settings.VideoCodec
import com.limelight.shell.settings.VideoMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.MediaCodecInfoBuilder
import org.robolectric.shadows.ShadowMediaCodec
import org.robolectric.shadows.ShadowMediaCodecList

/** What DELOS reads from Android's decoder list, with the figures the TCL TV's MediaTek MT9689 reports, and a trial of one decoder. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DecoderTrialsPlatformTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val uhd = VideoMode(VideoCodec.AV1, true, 3840, 2160, 60)

    @Before @After fun reset() {
        ShadowMediaCodecList.reset()
        ShadowMediaCodec.clearCodecs()
    }

    private fun add(name: String, mime: String, profile: Int, vararg reported: Pair<String, String>) {
        val format = MediaFormat().apply {
            setString(MediaFormat.KEY_MIME, mime)
            (listOf("size-range" to "16x16-4096x2304", "block-size" to "16x16", "blocks-per-second-range" to "1-4147200") + reported).forEach { (k, v) -> setString(k, v) }
        }
        val level = CodecProfileLevel().apply { this.profile = profile; level = if (mime == "video/av01") CodecProfileLevel.AV1Level62 else CodecProfileLevel.AVCLevel62 }
        val caps = MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder().setMediaFormat(format).setProfileLevels(arrayOf(level))
            .setColorFormats(intArrayOf(MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)).build()
        ShadowMediaCodecList.addCodec(MediaCodecInfoBuilder.newBuilder().setName(name).setIsVendor(true).setIsHardwareAccelerated(true).setCapabilities(caps).build())
    }

    @Test fun `performance points, HDR10 and measured rates are read as the decoder lists them`() {
        add("c2.mtk.av1.decoder", "video/av01", CodecProfileLevel.AV1ProfileMain10HDR10,
            "performance-point-3840x2160-range" to "60-60", "measured-frame-rate-1920x1080-range" to "300-300")
        add("c2.mtk.avc.decoder", "video/avc", CodecProfileLevel.AVCProfileHigh)
        val decoders = readDecoders(context)
        assertEquals(listOf(VideoCodec.AV1, VideoCodec.H264), decoders.map { it.codec })
        val (av1, avc) = decoders
        assertTrue(av1.tenBit)
        assertFalse(avc.tenBit)
        assertEquals(true, av1.covers(uhd))
        assertEquals(false, av1.covers(uhd.copy(fps = 120)))
        assertEquals(true, av1.covers(uhd.copy(width = 1920, height = 1080)))
        assertEquals(300f, av1.measuredFps(uhd.copy(width = 1920, height = 1080))!!, 1f)
        // Outside what the decoder lists, and a decoder that reports nothing
        assertNull(av1.measuredFps(uhd.copy(width = 7680, height = 4320)))
        assertNull(avc.covers(uhd.copy(codec = VideoCodec.H264)))
        val limits = DecoderLimits(decoders, emptyMap())
        assertEquals(Decoding.WORKS, limits.verdict(uhd))
        assertEquals(Decoding.UNKNOWN, limits.verdict(uhd.copy(fps = 120)))
    }

    @Test fun `a trial says whether the decoder started`() {
        add("c2.mtk.av1.decoder", "video/av01", CodecProfileLevel.AV1ProfileMain10HDR10)
        assertTrue(platformDecoderTrial(uhd))
        assertFalse(platformDecoderTrial(uhd.copy(codec = VideoCodec.HEVC)))
        ShadowMediaCodec.addDecoder("c2.mtk.av1.decoder", ShadowMediaCodec.CodecConfig(1024, 1024, object : ShadowMediaCodec.CodecConfig.Codec {
            override fun process(input: java.nio.ByteBuffer, output: java.nio.ByteBuffer) = Unit
            override fun onConfigured(format: MediaFormat, surface: android.view.Surface?, crypto: android.media.MediaCrypto?, flags: Int) =
                throw IllegalStateException("resource busy")
        }))
        assertFalse(platformDecoderTrial(uhd))
    }

    @Test fun `results belong to the system build and HDR to the display`() {
        assertEquals(android.os.Build.FINGERPRINT, platformDecoderBuild())
        assertFalse(platformShowsHdr(context))
        val display = mock(Display::class.java)
        `when`(display.isHdr).thenReturn(true)
        assertTrue(platformShowsHdr(contextWith(display)))
    }

    @Test fun `without a display there is no HDR and nothing to measure for`() {
        assertFalse(platformShowsHdr(contextWith(null)))
        assertNull(platformGpuDisplay(contextWith(null)))
    }

    @Test fun `an HEVC decoder's HDR10 profile is read, and the list only once`() {
        add("c2.mtk.hevc.decoder", "video/hevc", CodecProfileLevel.HEVCProfileMain10HDR10)
        val hevc = readDecoders(context).single()
        assertEquals(VideoCodec.HEVC, hevc.codec)
        assertTrue(hevc.tenBit)
        assertSame(platformVideoDecoders(context), platformVideoDecoders(context))
    }

    private fun contextWith(display: Display?): Context {
        val manager = mock(DisplayManager::class.java)
        `when`(manager.getDisplay(Display.DEFAULT_DISPLAY)).thenReturn(display)
        return mock(Context::class.java).also { `when`(it.getSystemService(DisplayManager::class.java)).thenReturn(manager) }
    }
}
