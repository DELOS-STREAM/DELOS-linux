package com.limelight.binding.video;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The per-frame QP DELOS Pearl reads from the bitstream (StreamQp, StreamQpParser) against real encodes: small clips
 * from x264, x265, VideoToolbox (H.264, HEVC) and SVT-AV1, each frame's expected QP and type taken from FFmpeg's
 * {@code trace_headers} (resources/streamqp, docs/PEARL.md "Stream QP").
 */
public class StreamQpTest {
    private static final int H264 = StreamQpParser.CODEC_H264, HEVC = StreamQpParser.CODEC_HEVC, AV1 = StreamQpParser.CODEC_AV1;
    private static final int W = 160, H = 90;

    /** Fixture, codec, expected QP and type (I intra, P inter) of every picture in decode order. */
    private static final Object[][] CLIPS = {
            {"x264.h264", H264, "31I 36P 32P 29P 28P 27P 28I 30P 28P 27P"}, // CABAC, two slices, weighted P, 3 refs
            {"x264cavlc.h264", H264, "27I 36P 34P 33P 32P 32P 30I 35P 34P 33P"},
            {"x264b.h264", H264, "38I 38P 37P 41P 37P 41P 41P 41P 38I 41P"}, // B pyramid, MBAFF, scaling matrix, 160x96
            {"vt.h264", H264, "23I 26P 27P 27P 27P 28P 25I 28P 29P 29P"},
            {"x265.hevc", HEVC, "30I 28P 24P 25P 24P 25P 23I 27P 25P 25P"}, // two slices, reference sets in the slices
            {"x265m10.hevc", HEVC, "25I 35P 33P 32P 32P 32P 29I 34P 33P 32P"}, // ten-bit, weighted P, adaptive QP
            {"x265b.hevc", HEVC, "38I 38P 41P 38P 41P 38P 41P 37I 41P 38P"}, // B pyramid, weighted B
            {"vt.hevc", HEVC, "22I 25P 25P 25P 26P 27P 24I 27P 27P 26P"}, // reference sets in the SPS, scaling lists
            {"svt.obu", AV1, "49I 160P 140P 144P 91P 169P 109I 152P 132P 132P"}, // low delay
            {"svt10.obu", AV1, "70I 160P 152P 160P 129P 160P 76I 160P 127P 160P"}, // ten-bit, hidden frames shown later
    };

    @Test
    public void readsEveryFramesQpAndType() throws IOException {
        for (Object[] clip : CLIPS) {
            String name = (String) clip[0];
            int codec = (Integer) clip[1];
            String[] expected = ((String) clip[2]).split(" ");
            StreamQp qp = new StreamQp(codec, W, H);
            int picture = 0;
            for (byte[] unit : units(name, codec)) {
                long before = qp.frame();
                qp.add(unit, unit.length);
                if (qp.frame() == before) continue; // parameter sets
                assertTrue(name + " picture " + picture, picture < expected.length);
                String want = expected[picture];
                long frame = qp.frame();
                assertTrue(name + " picture " + picture + " read", StreamQp.known(frame));
                assertEquals(name + " picture " + picture + " QP", Integer.parseInt(want.substring(0, want.length() - 1)), StreamQp.qp(frame));
                assertEquals(name + " picture " + picture + " type",
                        want.endsWith("I") ? StreamQpParser.TYPE_INTRA : StreamQpParser.TYPE_INTER, StreamQp.type(frame));
                assertEquals(name + " picture " + picture + " bytes", unit.length, StreamQp.bytes(frame));
                picture++;
            }
            assertEquals(name + " pictures", expected.length, picture);
        }
    }

    @Test
    public void qstepDoublesEverySixQpAndPutsAv1OnTheSameScale() {
        assertEquals(16f, StreamQp.qstep(HEVC, 28), 1e-4f);
        assertEquals(32f, StreamQp.qstep(HEVC, 34), 1e-4f);
        assertEquals(1f, StreamQp.qstep(H264, 4), 1e-6f);
        assertEquals(0.25f, StreamQp.qstep(HEVC, -8), 1e-6f); // ten-bit streams go below 0
        // AV1's top (255) and HEVC's (QP 51) quantise alike: 1828 / 8 against 2^(47/6)
        assertEquals(228.5f, StreamQp.qstep(AV1, 255), 1e-4f);
        assertEquals(StreamQp.qstep(HEVC, 51), StreamQp.qstep(AV1, 255), 0.03f * 228.5f);
        assertEquals(0.5f, StreamQp.qstep(AV1, 0), 0f);
        assertEquals(0f, new StreamQp(HEVC, W, H).qstep(0L), 0f); // nothing read yet
    }

    @Test
    public void meanQstepIsTheGeometricMeanOfTheLastThirtyPictures() throws IOException {
        StreamQp qp = new StreamQp(HEVC, W, H);
        assertEquals(0f, qp.meanQstep(), 0f);
        List<byte[]> units = units("x265.hevc", HEVC);
        for (byte[] unit : units) qp.add(unit, unit.length);
        // 30 28 24 25 24 25 23 27 25 25: the mean QP 25.6 as a step
        assertEquals((float) Math.pow(2, (25.6 - 4) / 6), qp.meanQstep(), 1e-3f);
        // Four passes are 40 pictures: the last 30 are three of the clip, the same mean
        for (int pass = 0; pass < 3; pass++) for (byte[] unit : units) qp.add(unit, unit.length);
        assertEquals((float) Math.pow(2, (25.6 - 4) / 6), qp.meanQstep(), 1e-3f);
        // AV1 averages its own steps the same way
        StreamQp av1 = new StreamQp(AV1, W, H);
        for (byte[] unit : units("svt.obu", AV1)) av1.add(unit, unit.length);
        double logSum = 0;
        for (int q : new int[]{49, 160, 140, 144, 91, 169, 109, 152, 132, 132}) logSum += Math.log(StreamQp.qstep(AV1, q));
        assertEquals((float) Math.exp(logSum / 10), av1.meanQstep(), 1e-3f);
    }

    @Test
    public void flagsNearEmptyInterFramesAgainstTheStreamsSize() throws IOException {
        // A still picture: the encoder spends 18 to 273 bytes on each inter frame, near-empty at 1080p (below 1555 bytes);
        // at 160x90 (below 10 bytes) only where a frame is below a fifth of the mean of the ones before it
        List<byte[]> units = units("still.hevc", HEVC);
        StreamQp at1080 = new StreamQp(HEVC, 1920, 1080), atClip = new StreamQp(HEVC, W, H);
        int inter = 0;
        for (byte[] unit : units) {
            long before = at1080.frame();
            at1080.add(unit, unit.length);
            atClip.add(unit, unit.length);
            long frame = at1080.frame();
            if (frame == before) continue;
            boolean intra = StreamQp.type(frame) == StreamQpParser.TYPE_INTRA;
            assertEquals(!intra, StreamQp.nearEmpty(frame));
            long clip = atClip.frame();
            assertEquals(StreamQp.belowMean(clip), StreamQp.nearEmpty(clip));
            assertEquals(StreamQp.belowMean(clip), StreamQp.belowMean(frame));
            if (!intra) inter++;
        }
        assertEquals(5, inter);
    }

    /** {@code unit} with zero bytes appended up to {@code length} (trailing zeros, which no header reads). */
    private static byte[] padded(byte[] unit, int length) {
        return java.util.Arrays.copyOf(unit, Math.max(length, unit.length));
    }

    @Test
    public void aRepeatAmongMovingPicturesIsBelowTheMean() throws IOException {
        // A 30-in-60 stream: thirty moving inter pictures of 5000 bytes, then one below a fifth of their mean (a repeated
        // frame, as VideoToolbox sends it), then one at a fifth of the (now lower) mean, which is a real picture
        List<byte[]> units = units("x265.hevc", HEVC);
        byte[] inter = units.get(units.size() - 1);
        StreamQp qp = new StreamQp(HEVC, 1920, 1080);
        for (byte[] unit : units) qp.add(unit, unit.length);
        for (int i = 0; i < 30; i++) qp.add(padded(inter, 5000), 5000);
        assertFalse(StreamQp.belowMean(qp.frame()));
        qp.add(padded(inter, 999), 999);
        assertTrue(StreamQp.belowMean(qp.frame()));
        assertTrue(StreamQp.nearEmpty(qp.frame()));
        // The mean is now (29 x 5000 + 999) / 30 = 4867, a fifth of it 973: 999 bytes is above it
        qp.add(padded(inter, 999), 999);
        assertFalse(StreamQp.belowMean(qp.frame()));
        // Key frames are never near-empty
        byte[] key = null;
        for (byte[] unit : units) {
            long before = qp.frame();
            qp.add(unit, unit.length);
            if (qp.frame() != before && StreamQp.type(qp.frame()) == StreamQpParser.TYPE_INTRA) key = unit;
        }
        assertNotNull(key);
        StreamQp fresh = new StreamQp(HEVC, 1920, 1080);
        for (int i = 0; i < 30; i++) fresh.add(padded(inter, 50_000), 50_000);
        for (byte[] unit : units) {
            fresh.add(unit, unit.length);
            if (StreamQp.type(fresh.frame()) == StreamQpParser.TYPE_INTRA) assertFalse(StreamQp.nearEmpty(fresh.frame()));
        }
    }

    @Test
    public void theDrawnPictureIsFoundByItsRenderTimestamp() throws IOException {
        List<byte[]> units = units("x265.hevc", HEVC);
        StreamQp qp = new StreamQp(HEVC, W, H);
        long[] records = new long[units.size()];
        long pts = 1_000;
        int pictures = 0;
        for (byte[] unit : units) {
            long before = qp.frame();
            qp.add(unit, unit.length);
            if (qp.frame() == before) {
                qp.queued(pts); // a parameter set: no picture to record
                continue;
            }
            records[pictures++] = qp.frame();
            qp.queued(pts + pictures * 16_667L);
        }
        // Released in order, each with a render timestamp of its own, the third one without (its presentation time)
        for (int i = 0; i < pictures; i++) qp.released(pts + (i + 1) * 16_667L, i == 2 ? 0L : 5_000_000_000L + i);
        assertEquals(records[0], qp.drawn(5_000_000_000L));
        assertEquals(records[4], qp.drawn(5_000_000_004L));
        assertEquals(records[2], qp.drawn((pts + 3 * 16_667L) * 1000L));
        assertEquals(0L, qp.drawn(123L)); // never released
        // An unknown presentation time records nothing
        qp.released(42L, 7L);
        assertEquals(0L, qp.drawn(7L));
        // Only the last TRACKED pictures are remembered
        for (int i = 0; i < StreamQp.TRACKED; i++) {
            qp.add(units.get(units.size() - 1), units.get(units.size() - 1).length);
            qp.queued(9_000_000L + i);
            qp.released(9_000_000L + i, 6_000_000_000L + i);
        }
        assertEquals(0L, qp.drawn(5_000_000_000L));
        assertTrue(StreamQp.known(qp.drawn(6_000_000_000L + StreamQp.TRACKED - 1)));
        String line = qp.takeSummary(0);
        assertNull(line);
        line = qp.takeSummary(StreamQp.SUMMARY_MS);
        assertTrue(line, line.endsWith("drawn " + (3 + 1) + " known 3 unknown"));
    }

    @Test
    public void picturesBeforeTheirParameterSetsAreUnknownUntilTheNextKeyFrame() throws IOException {
        for (Object[] clip : CLIPS) {
            String name = (String) clip[0];
            int codec = (Integer) clip[1];
            List<byte[]> units = units(name, codec);
            // Join the stream after its first key frame: the inter pictures before the second one cannot be read
            StreamQp qp = new StreamQp(codec, W, H);
            int firstPicture = -1, secondKey = -1, seen = 0;
            StreamQp probe = new StreamQp(codec, W, H);
            for (int i = 0; i < units.size(); i++) {
                long before = probe.frame();
                probe.add(units.get(i), units.get(i).length);
                if (probe.frame() == before) continue;
                if (seen == 1) firstPicture = i;
                if (seen > 0 && StreamQp.type(probe.frame()) == StreamQpParser.TYPE_INTRA) { secondKey = i; break; }
                seen++;
            }
            // The key frame's own unit is preceded by its parameter sets (H.264/HEVC) or carries its sequence header (AV1)
            int keyStart = secondKey;
            while (keyStart > 0 && codec != AV1 && isParameterSet(units.get(keyStart - 1), codec)) keyStart--;
            for (int i = firstPicture; i < keyStart; i++) {
                long before = qp.frame();
                qp.add(units.get(i), units.get(i).length);
                if (qp.frame() != before) assertFalse(name + " unit " + i, StreamQp.known(qp.frame()));
            }
            for (int i = keyStart; i <= secondKey; i++) qp.add(units.get(i), units.get(i).length);
            assertTrue(name, StreamQp.known(qp.frame()));
            assertEquals(name, StreamQpParser.TYPE_INTRA, StreamQp.type(qp.frame()));
        }
    }

    @Test
    public void damagedUnitsNeverThrowAndTheStreamRecovers() throws IOException {
        Random random = new Random(116);
        for (Object[] clip : CLIPS) {
            String name = (String) clip[0];
            int codec = (Integer) clip[1];
            List<byte[]> units = units(name, codec);
            for (int round = 0; round < 300; round++) {
                StreamQpParser parser = new StreamQpParser(codec);
                for (byte[] unit : units) {
                    byte[] damaged = unit.clone();
                    int length = damaged.length;
                    switch (random.nextInt(4)) {
                        case 0: // flipped bits
                            for (int i = random.nextInt(8); i >= 0; i--) damaged[random.nextInt(length)] ^= (byte) (1 << random.nextInt(8));
                            break;
                        case 1: // cut short
                            length = random.nextInt(length + 1);
                            break;
                        case 2: // garbage after the header
                            for (int i = Math.min(length, 5 + random.nextInt(8)); i < length; i++) damaged[i] = (byte) random.nextInt(256);
                            break;
                        default: // intact
                    }
                    int result = parser.parse(damaged, length);
                    if (result != StreamQpParser.NO_PICTURE && result != StreamQpParser.UNKNOWN) {
                        int type = StreamQpParser.type(result), qp = StreamQpParser.qp(result);
                        assertTrue(name, type == StreamQpParser.TYPE_INTRA || type == StreamQpParser.TYPE_INTER);
                        assertTrue(name + " QP " + qp, codec == AV1 ? qp >= 0 && qp <= 255 : qp >= -12 && qp <= 51);
                    }
                }
                // The same parser, fed the intact stream again, reads it all
                int picture = 0;
                String[] expected = ((String) clip[2]).split(" ");
                for (byte[] unit : units) {
                    int result = parser.parse(unit, unit.length);
                    if (result == StreamQpParser.NO_PICTURE) continue;
                    String want = expected[picture++];
                    assertEquals(name + " after damage", Integer.parseInt(want.substring(0, want.length() - 1)), StreamQpParser.qp(result));
                }
            }
        }
        // Units of pure noise, and a unit longer than its array
        StreamQpParser[] parsers = {new StreamQpParser(H264), new StreamQpParser(HEVC), new StreamQpParser(AV1)};
        for (int round = 0; round < 20_000; round++) {
            byte[] noise = new byte[random.nextInt(64)];
            random.nextBytes(noise);
            if (noise.length > 4 && random.nextBoolean()) { noise[0] = 0; noise[1] = 0; noise[2] = 1; }
            for (StreamQpParser parser : parsers) parser.parse(noise, noise.length + random.nextInt(3));
        }
    }

    @Test
    public void summarisesEveryFiveSecondsForTheDiagnosticLog() throws IOException {
        StreamQp qp = new StreamQp(HEVC, W, H);
        assertNull(qp.takeSummary(1_000)); // the window starts here
        for (byte[] unit : units("x265.hevc", HEVC)) qp.add(unit, unit.length);
        assertNull(qp.takeSummary(5_999));
        String line = qp.takeSummary(6_000);
        assertNotNull(line);
        // 30 28 24 25 24 25 23 27 25 25: min 23, mean 25.6, max 30, two key frames
        assertTrue(line, line.startsWith("Stream QP 5.0 s: 10 pictures, QP min 23 avg 25.6 max 30, Qstep avg "));
        assertTrue(line, line.contains(", 2 intra, "));
        assertTrue(line, line.endsWith(" 0 unread, drawn 0 known 0 unknown"));
        assertNull(qp.takeSummary(12_000)); // no pictures in the next window
    }

    // ------------------------------------------------------------------------------------------------ decode units

    /** The clip cut into decode units as the host sends them: each parameter set alone, then each picture's NALs. */
    static List<byte[]> units(String name, int codec) throws IOException {
        byte[] stream = read(name);
        return codec == AV1 ? temporalUnits(stream) : annexBUnits(stream, codec);
    }

    private static byte[] read(String name) throws IOException {
        try (InputStream in = StreamQpTest.class.getResourceAsStream("/streamqp/" + name)) {
            assertNotNull(name, in);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
            return out.toByteArray();
        }
    }

    private static List<byte[]> annexBUnits(byte[] stream, int codec) {
        List<Integer> starts = new ArrayList<>();
        for (int i = 2; i < stream.length; i++) if (stream[i] == 1 && stream[i - 1] == 0 && stream[i - 2] == 0) starts.add(i + 1);
        List<byte[]> units = new ArrayList<>();
        ByteArrayOutputStream picture = new ByteArrayOutputStream();
        boolean hasSlice = false;
        for (int n = 0; n < starts.size(); n++) {
            int start = starts.get(n);
            int end = n + 1 < starts.size() ? starts.get(n + 1) - 3 : stream.length;
            while (n + 1 < starts.size() && end > start && stream[end - 1] == 0) end--;
            byte[] nal = new byte[end - start + 4];
            nal[3] = 1;
            System.arraycopy(stream, start, nal, 4, end - start);
            int type = codec == HEVC ? (nal[4] >> 1) & 63 : nal[4] & 31;
            boolean slice = codec == HEVC ? type <= 21 : type == 1 || type == 5;
            boolean firstSlice = slice && (nal[codec == HEVC ? 6 : 5] & 0x80) != 0;
            if (hasSlice && (!slice || firstSlice)) {
                units.add(picture.toByteArray());
                picture.reset();
                hasSlice = false;
            }
            if (isParameterSet(nal, codec)) {
                units.add(nal);
            } else {
                picture.write(nal, 0, nal.length);
                hasSlice |= slice;
            }
        }
        if (hasSlice) units.add(picture.toByteArray());
        return units;
    }

    private static boolean isParameterSet(byte[] unit, int codec) {
        if (codec == HEVC) {
            int type = (unit[4] >> 1) & 63;
            return type >= 32 && type <= 34;
        }
        int type = unit[4] & 31;
        return type == 7 || type == 8;
    }

    private static List<byte[]> temporalUnits(byte[] stream) {
        List<byte[]> units = new ArrayList<>();
        int unitStart = 0, at = 0;
        while (at < stream.length) {
            int obu = at;
            int header = stream[at++] & 0xFF;
            if ((header & 4) != 0) at++;
            long size = 0;
            for (int i = 0; ; i++) {
                int b = stream[at++] & 0xFF;
                size |= (long) (b & 0x7F) << (7 * i);
                if ((b & 0x80) == 0) break;
            }
            if (((header >> 3) & 15) == 2 && obu > unitStart) { // a temporal delimiter starts the next unit
                units.add(java.util.Arrays.copyOfRange(stream, unitStart, obu));
                unitStart = obu;
            }
            at += (int) size;
        }
        units.add(java.util.Arrays.copyOfRange(stream, unitStart, stream.length));
        return units;
    }
}
