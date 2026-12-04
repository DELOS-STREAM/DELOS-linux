package com.limelight.binding.video;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.ActivityManager;
import android.app.Application;
import android.content.Context;
import android.content.pm.ConfigurationInfo;
import android.media.MediaFormat;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * The vendor keys a decoder gets before configure() and the per-name quirks that depend on the decoder family, for the names of
 * real devices (MediaCodecHelper initialised as a current Snapdragon handheld, Adreno 7xx).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
public class MediaCodecVendorOptionsTest {
    @Before public void setUp() {
        Context context = ApplicationProvider.getApplicationContext();
        ConfigurationInfo gles32 = new ConfigurationInfo();
        gles32.reqGlEsVersion = 0x30002;
        shadowOf((ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE)).setDeviceConfigurationInfo(gles32);
        MediaCodecHelper.initialize(context, "Adreno (TM) 740");
    }

    private static MediaFormat format() {
        MediaFormat f = new MediaFormat();
        f.setString(MediaFormat.KEY_MIME, "video/hevc");
        return f;
    }

    private static int intOr(MediaFormat f, String key, int fallback) {
        return f.containsKey(key) ? f.getInteger(key) : fallback;
    }

    @Test public void tegraGetsLowLatencyAndNoReordering() {
        MediaFormat f = format();
        MediaCodecHelper.applyExtraVendorOptions(f, "OMX.Nvidia.h264.decode");
        assertEquals(1, intOr(f, "media.low-latency.enable", -1));
        assertEquals(1, intOr(f, "vendor.nvidia.disable-output-reorder", -1));
        assertFalse(f.containsKey("vendor.qti-ext-dec-low-latency.enable"));
    }

    @Test public void qualcommCodec2AndLegacyOmxGetTheirVendorKeys() {
        MediaFormat c2 = format();
        MediaCodecHelper.applyExtraVendorOptions(c2, "c2.qti.hevc.decoder");
        assertEquals(1, intOr(c2, "vendor.qti-ext-dec-low-latency.enable", -1));
        assertEquals(0, intOr(c2, "vendor.qti-ext-dec-picture-order.enable", -1));
        assertFalse("Codec2 needs no OMX scheduling hints", c2.containsKey("vendor.qti-ext-dec-dpb-output-delay.enable"));

        MediaFormat omx = format();
        MediaCodecHelper.applyExtraVendorOptions(omx, "OMX.qcom.video.decoder.avc");
        assertEquals(0, intOr(omx, "vendor.qti-ext-dec-dpb-output-delay.enable", -1));
        assertEquals(Short.MAX_VALUE, intOr(omx, MediaFormat.KEY_OPERATING_RATE, -1));
        assertEquals(0, intOr(omx, MediaFormat.KEY_PRIORITY, -1));
    }

    @Test public void otherDecodersAndMissingInputsAreLeftAlone() {
        MediaFormat f = format();
        MediaCodecHelper.applyExtraVendorOptions(f, "c2.mtk.avc.decoder");
        assertFalse(f.containsKey("vendor.qti-ext-dec-low-latency.enable"));
        assertFalse(f.containsKey("media.low-latency.enable"));
        MediaCodecHelper.applyExtraVendorOptions(null, "c2.qti.avc.decoder");
        MediaCodecHelper.applyExtraVendorOptions(f, null);
    }

    @Test public void decoderFamiliesAreRecognisedByName() {
        assertTrue(MediaCodecHelper.isNvidiaDecoder("OMX.Nvidia.h264.decode"));
        assertFalse(MediaCodecHelper.isNvidiaDecoder("c2.qti.avc.decoder"));
        assertTrue(MediaCodecHelper.isQualcommDecoder("c2.qti.avc.decoder"));
        assertTrue(MediaCodecHelper.isQualcommDecoder("OMX.qcom.video.decoder.avc"));
        assertFalse(MediaCodecHelper.isQualcommDecoder("c2.exynos.h264.decoder"));
    }

    @Test public void slicesSpsFixesAndDirectSubmitFollowTheDecoder() {
        assertTrue(MediaCodecHelper.decoderNeedsSpsBitstreamRestrictions("OMX.qcom.video.decoder.avc"));
        assertFalse(MediaCodecHelper.decoderNeedsSpsBitstreamRestrictions("c2.android.avc.decoder"));
        assertTrue(MediaCodecHelper.decoderCanDirectSubmit("c2.qti.avc.decoder"));
        assertFalse(MediaCodecHelper.decoderCanDirectSubmit("OMX.MTK.VIDEO.DECODER.HEVC"));
        byte slices = MediaCodecHelper.getDecoderOptimalSlicesPerFrame("c2.qti.avc.decoder");
        assertTrue(slices == 1 || slices == 4);
        assertEquals(1, MediaCodecHelper.getDecoderOptimalSlicesPerFrame("c2.exynos.h264.decoder"));
        assertFalse(MediaCodecHelper.decoderNeedsBaselineSpsHack("c2.qti.avc.decoder"));
        assertFalse(MediaCodecHelper.decoderNeedsConstrainedHighProfile("c2.android.avc.decoder"));
    }

    private static android.media.MediaCodecInfo decoder(String name, boolean hardware) {
        return org.robolectric.shadows.MediaCodecInfoBuilder.newBuilder().setName(name)
            .setIsEncoder(false).setIsHardwareAccelerated(hardware).setIsSoftwareOnly(!hardware)
            .setCapabilities(org.robolectric.shadows.MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder()
                .setMediaFormat(format()).setIsEncoder(false)
                .setColorFormats(new int[] {android.media.MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface}).build()).build();
    }

    /** Each retry drops the riskiest options; the vendor key of the decoder family stays until the last tries. */
    @Test public void eachVendorFamilyGetsItsLowLatencyKeyUntilTheLastTries() {
        String[][] families = {
            {"c2.qti.avc.decoder", "vendor.qti-ext-dec-low-latency.enable"},
            {"c2.mtk.avc.decoder", "vendor.mtk.vdec.low-latency.mode"},
            {"OMX.hisi.video.decoder.avc", "vendor.hisi-ext-low-latency-video-dec.video-scene-for-low-latency-req"},
            {"c2.exynos.h264.decoder", "vendor.rtc-ext-dec-low-latency.enable"},
            {"OMX.amlogic.avc.decoder.awesome", "vendor.low-latency.enable"},
        };
        for (String[] family : families) {
            android.media.MediaCodecInfo info = decoder(family[0], true);
            for (int attempt = 0; attempt <= 5; attempt++) {
                MediaFormat f = format();
                boolean changed = MediaCodecHelper.setDecoderLowLatencyOptions(f, info, true, attempt);
                if (attempt < 4) {
                    assertTrue(family[0] + " try " + attempt, changed);
                    assertTrue(family[0] + " try " + attempt, f.containsKey(family[1]));
                }
                if (attempt < 2) assertTrue(f.containsKey("vdec-lowlatency"));
            }
        }
        MediaFormat last = format();
        assertFalse(MediaCodecHelper.setDecoderLowLatencyOptions(last, decoder("c2.exynos.h264.decoder", true), true, 5));
    }

    @Test public void softwareDecodersNeverGetHevcOrAv1AndRfiFollowsLowLatencySupport() {
        assertFalse(MediaCodecHelper.decoderIsWhitelistedForHevc(decoder("OMX.qcom.video.decoder.hevcswvdec", true)));
        assertFalse(MediaCodecHelper.decoderIsWhitelistedForHevc(decoder("c2.android.hevc.decoder", false)));
        assertFalse(MediaCodecHelper.isDecoderWhitelistedForAv1(decoder("OMX.SEC.av1.sw.dec", true)));
        assertFalse(MediaCodecHelper.isDecoderWhitelistedForAv1(decoder("c2.android.av1.decoder", false)));
        assertTrue(MediaCodecHelper.isDecoderWhitelistedForAv1(decoder("c2.qti.av1.decoder", true)));
        assertTrue("Qualcomm has a known vendor low-latency key", MediaCodecHelper.decoderSupportsRefFrameInvalidationHevc(decoder("c2.qti.hevc.decoder", true)));
        assertFalse(MediaCodecHelper.decoderSupportsRefFrameInvalidationAv1(decoder("c2.android.av1.decoder", false)));
        assertFalse(MediaCodecHelper.decoderSupportsFusedIdrFrame(decoder("c2.qti.hevc.decoder", true), "video/hevc"));
        assertFalse(MediaCodecHelper.decoderSupportsAdaptivePlayback(decoder("c2.qti.hevc.decoder", true), "video/hevc"));
    }

    @Test public void lowLatencyTryZeroSetsTheOfficialKey() {
        android.media.MediaCodecInfo info = decoder("OMX.Nvidia.h264.decode", true);
        MediaFormat f = format();
        MediaCodecHelper.setDecoderLowLatencyOptions(f, info, false, 0);
        assertEquals(1, intOr(f, "low-latency", -1));
        assertEquals(1, intOr(f, "disable-output-reorder", -1));
        MediaFormat later = format();
        MediaCodecHelper.setDecoderLowLatencyOptions(later, info, true, 5);
        assertFalse(later.containsKey("low-latency"));
    }
}
