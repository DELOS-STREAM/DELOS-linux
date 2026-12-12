package com.limelight.binding.video;

import com.limelight.nvstream.jni.MoonBridge;

/**
 * Reads each picture's base quantiser and type from the stream's own bitstream (#116, "Stream QP" in docs/PEARL.md):
 * H.264 and HEVC from the picture parameter set's initial QP plus the first slice's {@code slice_qp_delta}, AV1 from the
 * frame header's {@code base_q_idx}. These are plain Exp-Golomb and fixed-length fields before the arithmetic-coded
 * data, so no decoder is involved.
 *
 * <p>One parser per stream, fed every decode unit in order on the decoder thread ({@link #parse}). It keeps the
 * parameter sets (and for AV1 the sequence header and the reference slots) it needs, in arrays made once per parameter
 * set id: parsing a picture allocates nothing. Unknown or malformed syntax gives {@link #UNKNOWN}, never an exception
 * out of range checks; the parser recovers with the next parameter sets or key frame.
 */
final class StreamQpParser {
    static final int CODEC_NONE = 0, CODEC_H264 = 1, CODEC_HEVC = 2, CODEC_AV1 = 3;

    /** The parser's codec for a stream of the host's {@code videoFormat} (MoonBridge.VIDEO_FORMAT_*). */
    static int codec(int videoFormat) {
        if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_H264) != 0) return CODEC_H264;
        if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_H265) != 0) return CODEC_HEVC;
        if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_AV1) != 0) return CODEC_AV1;
        return CODEC_NONE;
    }

    /** {@link #parse}'s result for a unit without a picture (parameter sets, SEI only). */
    static final int NO_PICTURE = Integer.MIN_VALUE;
    /** {@link #parse}'s result for a picture whose header could not be read. */
    static final int UNKNOWN = Integer.MIN_VALUE + 1;

    static final int TYPE_INTRA = 1, TYPE_INTER = 2;

    /** The picture's QP (H.264/HEVC slice QP, AV1 base_q_idx) of a {@link #parse} result. */
    static int qp(int result) { return (short) result; }
    /** {@link #TYPE_INTRA} or {@link #TYPE_INTER} of a {@link #parse} result. */
    static int type(int result) { return (result >>> 16) & 3; }

    private static int result(int qp, boolean intra) { return (qp & 0xFFFF) | ((intra ? TYPE_INTRA : TYPE_INTER) << 16); }

    private final int codec;
    private final Bits bits = new Bits();

    StreamQpParser(int codec) {
        this.codec = codec;
    }

    /**
     * Reads the decode unit {@code data[0..length)}: Annex B NAL units for H.264 and HEVC, OBUs of one temporal unit for
     * AV1. Returns the picture's {@link #qp}/{@link #type} result, {@link #NO_PICTURE} or {@link #UNKNOWN}.
     */
    int parse(byte[] data, int length) {
        length = Math.min(length, data.length);
        switch (codec) {
            case CODEC_H264:
            case CODEC_HEVC: return parseAnnexB(data, length);
            case CODEC_AV1: return parseAv1(data, length);
            default: return NO_PICTURE;
        }
    }

    // ---------------------------------------------------------------------------------------------- H.264 and HEVC

    private int parseAnnexB(byte[] data, int length) {
        int result = NO_PICTURE;
        int at = nextNal(data, 0, length);
        while (at >= 0) {
            // Each NAL's header is read up to the unit's end, not its own: finding where a NAL ends would scan the whole
            // picture, and a well-formed header never reaches its NAL's end. Only the NALs before the first slice are scanned
            int r = codec == CODEC_HEVC ? hevcNal(data, at, length) : h264Nal(data, at, length);
            if (r == UNKNOWN) result = UNKNOWN;
            else if (r != NO_PICTURE) return r;
            at = nextNal(data, at, length);
        }
        return result;
    }

    /** The index after the next 00 00 01 start code at or after {@code from}, or -1. */
    private static int nextNal(byte[] data, int from, int length) {
        for (int i = from + 2; i < length; i++) {
            if (data[i] == 1 && data[i - 1] == 0 && data[i - 2] == 0) return i + 1;
        }
        return -1;
    }

    // ---- H.264 (ITU-T H.264 7.3.2.1, 7.3.2.2, 7.3.3)

    private static final int H264_SPS = 32, H264_PPS = 256;
    /** Per SPS id: valid, chroma_array_type, separate_colour_plane, log2_max_frame_num, poc type, log2_max_poc_lsb, delta_pic_order_always_zero, frame_mbs_only. */
    private final boolean[] avcSpsValid = new boolean[H264_SPS];
    private final int[] avcChromaArrayType = new int[H264_SPS], avcLog2MaxFrameNum = new int[H264_SPS], avcPocType = new int[H264_SPS],
            avcLog2MaxPocLsb = new int[H264_SPS];
    private final boolean[] avcSeparateColourPlane = new boolean[H264_SPS], avcDeltaPocAlwaysZero = new boolean[H264_SPS],
            avcFrameMbsOnly = new boolean[H264_SPS];
    private final boolean[] avcPpsValid = new boolean[H264_PPS], avcCabac = new boolean[H264_PPS], avcBottomFieldPoc = new boolean[H264_PPS],
            avcWeightedPred = new boolean[H264_PPS], avcRedundantPicCnt = new boolean[H264_PPS];
    private final int[] avcPpsSps = new int[H264_PPS], avcRefL0Default = new int[H264_PPS], avcRefL1Default = new int[H264_PPS],
            avcWeightedBipred = new int[H264_PPS], avcInitQp = new int[H264_PPS];

    private int h264Nal(byte[] data, int start, int end) {
        if (start >= end) return NO_PICTURE;
        int header = data[start] & 0xFF;
        int type = header & 31;
        bits.reset(data, start + 1, end, true);
        switch (type) {
            case 7: avcSps(); return NO_PICTURE;
            case 8: avcPps(); return NO_PICTURE;
            case 1:
            case 5: return avcSlice(type == 5, (header >> 5) & 3);
            default: return NO_PICTURE;
        }
    }

    private void avcSps() {
        int profile = bits.u(8);
        bits.skip(16); // constraint flags, reserved, level_idc
        int id = bits.ue();
        if (id < 0 || id >= H264_SPS) return;
        avcSpsValid[id] = false;
        int chromaFormat = 1;
        boolean separate = false;
        if (profile == 100 || profile == 110 || profile == 122 || profile == 244 || profile == 44 || profile == 83
                || profile == 86 || profile == 118 || profile == 128 || profile == 138 || profile == 139 || profile == 134
                || profile == 135) {
            chromaFormat = bits.ue();
            if (chromaFormat == 3) separate = bits.u(1) == 1;
            bits.ue(); // bit_depth_luma_minus8
            bits.ue(); // bit_depth_chroma_minus8
            bits.skip(1); // qpprime_y_zero_transform_bypass_flag
            if (bits.u(1) == 1) { // seq_scaling_matrix_present_flag
                int lists = chromaFormat != 3 ? 8 : 12;
                for (int i = 0; i < lists; i++) if (bits.u(1) == 1) skipAvcScalingList(i < 6 ? 16 : 64);
            }
        }
        int log2MaxFrameNum = bits.ue() + 4;
        int pocType = bits.ue();
        int log2MaxPocLsb = 0;
        boolean alwaysZero = false;
        if (pocType == 0) {
            log2MaxPocLsb = bits.ue() + 4;
        } else if (pocType == 1) {
            alwaysZero = bits.u(1) == 1;
            bits.se(); // offset_for_non_ref_pic
            bits.se(); // offset_for_top_to_bottom_field
            int cycle = bits.ue();
            if (cycle < 0 || cycle > 255) return;
            for (int i = 0; i < cycle; i++) bits.se();
        } else if (pocType != 2) {
            return;
        }
        bits.ue(); // max_num_ref_frames
        bits.skip(1); // gaps_in_frame_num_value_allowed_flag
        bits.ue(); // pic_width_in_mbs_minus1
        bits.ue(); // pic_height_in_map_units_minus1
        boolean frameMbsOnly = bits.u(1) == 1;
        if (bits.failed() || chromaFormat > 3 || log2MaxFrameNum > 16 || log2MaxPocLsb > 16) return;
        avcChromaArrayType[id] = separate ? 0 : chromaFormat;
        avcSeparateColourPlane[id] = separate;
        avcLog2MaxFrameNum[id] = log2MaxFrameNum;
        avcPocType[id] = pocType;
        avcLog2MaxPocLsb[id] = log2MaxPocLsb;
        avcDeltaPocAlwaysZero[id] = alwaysZero;
        avcFrameMbsOnly[id] = frameMbsOnly;
        avcSpsValid[id] = true;
    }

    private void skipAvcScalingList(int size) {
        int last = 8, next = 8;
        for (int j = 0; j < size && !bits.failed(); j++) {
            if (next != 0) next = (last + bits.se() + 256) % 256;
            if (next != 0) last = next;
        }
    }

    private void avcPps() {
        int id = bits.ue();
        if (id < 0 || id >= H264_PPS) return;
        avcPpsValid[id] = false;
        int sps = bits.ue();
        boolean cabac = bits.u(1) == 1;
        boolean bottomFieldPoc = bits.u(1) == 1;
        // Slice groups (Baseline's FMO) change the map syntax in this set: not read
        if (bits.ue() != 0) return;
        int l0 = bits.ue(), l1 = bits.ue();
        boolean weighted = bits.u(1) == 1;
        int bipred = bits.u(2);
        int initQp = 26 + bits.se();
        bits.se(); // pic_init_qs_minus26
        bits.se(); // chroma_qp_index_offset
        bits.skip(2); // deblocking_filter_control_present_flag, constrained_intra_pred_flag
        boolean redundant = bits.u(1) == 1;
        if (bits.failed() || sps < 0 || sps >= H264_SPS || l0 < 0 || l0 > 31 || l1 < 0 || l1 > 31) return;
        avcPpsSps[id] = sps;
        avcCabac[id] = cabac;
        avcBottomFieldPoc[id] = bottomFieldPoc;
        avcRefL0Default[id] = l0;
        avcRefL1Default[id] = l1;
        avcWeightedPred[id] = weighted;
        avcWeightedBipred[id] = bipred;
        avcInitQp[id] = initQp;
        avcRedundantPicCnt[id] = redundant;
        avcPpsValid[id] = true;
    }

    private int avcSlice(boolean idr, int nalRefIdc) {
        int firstMb = bits.ue();
        if (firstMb != 0) return NO_PICTURE; // a later slice of the picture; the first one carries the base QP
        int sliceType = bits.ue();
        int ppsId = bits.ue();
        if (bits.failed() || sliceType < 0 || sliceType > 9 || ppsId < 0 || ppsId >= H264_PPS || !avcPpsValid[ppsId]) return UNKNOWN;
        int sps = avcPpsSps[ppsId];
        if (!avcSpsValid[sps]) return UNKNOWN;
        int kind = sliceType % 5; // 0 P, 1 B, 2 I, 3 SP, 4 SI
        boolean p = kind == 0 || kind == 3, b = kind == 1;
        if (avcSeparateColourPlane[sps]) bits.skip(2);
        bits.skip(avcLog2MaxFrameNum[sps]);
        boolean field = false;
        if (!avcFrameMbsOnly[sps]) {
            field = bits.u(1) == 1;
            if (field) bits.skip(1);
        }
        if (idr) bits.ue();
        if (avcPocType[sps] == 0) {
            bits.skip(avcLog2MaxPocLsb[sps]);
            if (avcBottomFieldPoc[ppsId] && !field) bits.se();
        } else if (avcPocType[sps] == 1 && !avcDeltaPocAlwaysZero[sps]) {
            bits.se();
            if (avcBottomFieldPoc[ppsId] && !field) bits.se();
        }
        if (avcRedundantPicCnt[ppsId]) bits.ue();
        if (b) bits.skip(1); // direct_spatial_mv_pred_flag
        int l0 = avcRefL0Default[ppsId], l1 = avcRefL1Default[ppsId];
        if (p || b) {
            if (bits.u(1) == 1) {
                l0 = bits.ue();
                if (b) l1 = bits.ue();
                if (l0 < 0 || l0 > 31 || l1 < 0 || l1 > 31) return UNKNOWN;
            }
        }
        if (kind != 2 && kind != 4) {
            if (!avcSkipListModification()) return UNKNOWN;
            if (b && !avcSkipListModification()) return UNKNOWN;
        }
        if ((avcWeightedPred[ppsId] && p) || (avcWeightedBipred[ppsId] == 1 && b)) {
            boolean chroma = avcChromaArrayType[sps] != 0;
            bits.ue();
            if (chroma) bits.ue();
            avcSkipWeights(l0, chroma);
            if (b) avcSkipWeights(l1, chroma);
        }
        if (nalRefIdc != 0) {
            if (idr) {
                bits.skip(2);
            } else if (bits.u(1) == 1) {
                for (int i = 0; ; i++) {
                    int op = bits.ue();
                    if (op == 0) break;
                    if (op < 0 || op > 6 || i > 64 || bits.failed()) return UNKNOWN;
                    if (op == 1 || op == 3) bits.ue();
                    if (op == 2) bits.ue();
                    if (op == 3 || op == 6) bits.ue();
                    if (op == 4) bits.ue();
                }
            }
        }
        if (avcCabac[ppsId] && kind != 2 && kind != 4) bits.ue(); // cabac_init_idc
        int qp = avcInitQp[ppsId] + bits.se();
        if (bits.failed() || qp < -12 || qp > 51) return UNKNOWN;
        return result(qp, idr || kind == 2 || kind == 4);
    }

    private boolean avcSkipListModification() {
        if (bits.u(1) == 0) return true;
        for (int i = 0; i <= 33; i++) {
            int idc = bits.ue();
            if (idc == 3) return true;
            if (idc < 0 || idc > 5 || bits.failed()) return false;
            bits.ue();
        }
        return false;
    }

    private void avcSkipWeights(int refsMinus1, boolean chroma) {
        for (int i = 0; i <= refsMinus1 && !bits.failed(); i++) {
            if (bits.u(1) == 1) { bits.se(); bits.se(); }
            if (chroma && bits.u(1) == 1) { bits.se(); bits.se(); bits.se(); bits.se(); }
        }
    }

    // ---- HEVC (ITU-T H.265 7.3.2.2, 7.3.2.3, 7.3.6.1, 7.3.7)

    private static final int HEVC_SPS = 16, HEVC_PPS = 64, MAX_RPS = 64, MAX_DELTAS = 16;

    /** One sequence parameter set's fields the slice header needs, made once per SPS id. */
    private static final class HevcSps {
        boolean valid, separateColourPlane, longTermRefs, temporalMvp, sao;
        int chromaArrayType, log2MaxPocLsb, numStRps, numLongTermSps, longTermUsedSps;
        /** Short-term reference sets 0..numStRps-1, plus the slice's own at index numStRps. */
        final int[] numNegative = new int[MAX_RPS + 1], numPositive = new int[MAX_RPS + 1];
        final int[][] deltaS0 = new int[MAX_RPS + 1][MAX_DELTAS], deltaS1 = new int[MAX_RPS + 1][MAX_DELTAS];
        final boolean[][] usedS0 = new boolean[MAX_RPS + 1][MAX_DELTAS], usedS1 = new boolean[MAX_RPS + 1][MAX_DELTAS];
    }

    private final HevcSps[] hevcSps = new HevcSps[HEVC_SPS];
    private final boolean[] hevcPpsValid = new boolean[HEVC_PPS],
            hevcOutputFlag = new boolean[HEVC_PPS], hevcCabacInit = new boolean[HEVC_PPS], hevcWeightedPred = new boolean[HEVC_PPS],
            hevcWeightedBipred = new boolean[HEVC_PPS], hevcListsModification = new boolean[HEVC_PPS];
    private final int[] hevcPpsSps = new int[HEVC_PPS], hevcExtraBits = new int[HEVC_PPS], hevcRefL0Default = new int[HEVC_PPS],
            hevcRefL1Default = new int[HEVC_PPS], hevcInitQp = new int[HEVC_PPS];
    // Scratch for an inter-predicted reference set (7.3.7): its flags per entry of the set it predicts from
    private final boolean[] rpsUsed = new boolean[2 * MAX_DELTAS + 1], rpsUseDelta = new boolean[2 * MAX_DELTAS + 1];

    private int hevcNal(byte[] data, int start, int end) {
        if (start + 1 >= end) return NO_PICTURE;
        int type = (data[start] >> 1) & 63;
        bits.reset(data, start + 2, end, true);
        if (type == 33) { hevcSps(); return NO_PICTURE; }
        if (type == 34) { hevcPps(); return NO_PICTURE; }
        if (type <= 21 && (type <= 9 || type >= 16)) return hevcSlice(type);
        return NO_PICTURE;
    }

    private void hevcSps() {
        bits.skip(4); // sps_video_parameter_set_id
        int subLayers = bits.u(3);
        bits.skip(1);
        skipProfileTierLevel(subLayers);
        int id = bits.ue();
        if (id < 0 || id >= HEVC_SPS || bits.failed()) return;
        HevcSps s = hevcSps[id];
        if (s == null) s = hevcSps[id] = new HevcSps();
        s.valid = false;
        int chromaFormat = bits.ue();
        if (chromaFormat < 0 || chromaFormat > 3) return;
        s.separateColourPlane = chromaFormat == 3 && bits.u(1) == 1;
        s.chromaArrayType = s.separateColourPlane ? 0 : chromaFormat;
        int width = bits.ue(), height = bits.ue();
        if (bits.u(1) == 1) { bits.ue(); bits.ue(); bits.ue(); bits.ue(); } // conformance window
        bits.ue(); // bit_depth_luma_minus8
        bits.ue(); // bit_depth_chroma_minus8
        s.log2MaxPocLsb = bits.ue() + 4;
        boolean ordering = bits.u(1) == 1;
        for (int i = ordering ? 0 : subLayers; i <= subLayers; i++) { bits.ue(); bits.ue(); bits.ue(); }
        int log2MinCb = bits.ue() + 3;
        int log2Ctb = log2MinCb + bits.ue();
        bits.ue(); bits.ue(); bits.ue(); bits.ue(); // transform block sizes, hierarchy depths
        if (bits.failed() || s.log2MaxPocLsb > 16 || log2Ctb < 4 || log2Ctb > 6 || width <= 0 || height <= 0) return;
        if (bits.u(1) == 1 && bits.u(1) == 1) skipHevcScalingListData();
        bits.skip(1); // amp_enabled_flag
        s.sao = bits.u(1) == 1;
        if (bits.u(1) == 1) { bits.skip(8); bits.ue(); bits.ue(); bits.skip(1); } // PCM
        s.numStRps = bits.ue();
        if (s.numStRps < 0 || s.numStRps > MAX_RPS) return;
        for (int i = 0; i < s.numStRps; i++) if (!hevcStRps(s, i)) return;
        s.longTermRefs = bits.u(1) == 1;
        s.numLongTermSps = 0;
        s.longTermUsedSps = 0;
        if (s.longTermRefs) {
            s.numLongTermSps = bits.ue();
            if (s.numLongTermSps < 0 || s.numLongTermSps > 32) return;
            for (int i = 0; i < s.numLongTermSps; i++) {
                bits.skip(s.log2MaxPocLsb);
                if (bits.u(1) == 1) s.longTermUsedSps |= 1 << i;
            }
        }
        s.temporalMvp = bits.u(1) == 1;
        s.valid = !bits.failed();
    }

    private void skipProfileTierLevel(int subLayers) {
        bits.skip(88); // general profile space .. general_inbld/reserved
        bits.skip(8); // general_level_idc
        int profilePresent = 0, levelPresent = 0;
        for (int i = 0; i < subLayers; i++) {
            if (bits.u(1) == 1) profilePresent |= 1 << i;
            if (bits.u(1) == 1) levelPresent |= 1 << i;
        }
        if (subLayers > 0) bits.skip(2 * (8 - subLayers));
        for (int i = 0; i < subLayers; i++) {
            if ((profilePresent & (1 << i)) != 0) bits.skip(88);
            if ((levelPresent & (1 << i)) != 0) bits.skip(8);
        }
    }

    private void skipHevcScalingListData() {
        for (int size = 0; size < 4; size++) {
            for (int matrix = 0; matrix < 6; matrix += size == 3 ? 3 : 1) {
                if (bits.u(1) == 0) {
                    bits.ue();
                } else {
                    int coefs = Math.min(64, 1 << (4 + (size << 1)));
                    if (size > 1) bits.se();
                    for (int i = 0; i < coefs; i++) bits.se();
                }
                if (bits.failed()) return;
            }
        }
    }

    /** st_ref_pic_set(idx) (7.3.7) into {@code s}'s set {@code idx}, with the derivation of 7.4.8. False if invalid. */
    private boolean hevcStRps(HevcSps s, int idx) {
        boolean predicted = idx != 0 && bits.u(1) == 1;
        if (predicted) {
            int deltaIdx = idx == s.numStRps ? bits.ue() + 1 : 1;
            int ref = idx - deltaIdx;
            if (ref < 0 || ref >= idx) return false;
            int sign = bits.u(1);
            int abs = bits.ue() + 1;
            if (abs <= 0 || abs > (1 << 15)) return false;
            int deltaRps = sign == 1 ? -abs : abs;
            int refNeg = s.numNegative[ref], refPos = s.numPositive[ref], refCount = refNeg + refPos;
            for (int j = 0; j <= refCount; j++) {
                rpsUsed[j] = bits.u(1) == 1;
                rpsUseDelta[j] = rpsUsed[j] || bits.u(1) == 1;
            }
            int i = 0;
            int[] d0 = s.deltaS0[idx], d1 = s.deltaS1[idx];
            boolean[] u0 = s.usedS0[idx], u1 = s.usedS1[idx];
            for (int j = refPos - 1; j >= 0; j--) {
                int d = s.deltaS1[ref][j] + deltaRps;
                if (d < 0 && rpsUseDelta[refNeg + j]) { if (i == MAX_DELTAS) return false; d0[i] = d; u0[i++] = rpsUsed[refNeg + j]; }
            }
            if (deltaRps < 0 && rpsUseDelta[refCount]) { if (i == MAX_DELTAS) return false; d0[i] = deltaRps; u0[i++] = rpsUsed[refCount]; }
            for (int j = 0; j < refNeg; j++) {
                int d = s.deltaS0[ref][j] + deltaRps;
                if (d < 0 && rpsUseDelta[j]) { if (i == MAX_DELTAS) return false; d0[i] = d; u0[i++] = rpsUsed[j]; }
            }
            s.numNegative[idx] = i;
            i = 0;
            for (int j = refNeg - 1; j >= 0; j--) {
                int d = s.deltaS0[ref][j] + deltaRps;
                if (d > 0 && rpsUseDelta[j]) { if (i == MAX_DELTAS) return false; d1[i] = d; u1[i++] = rpsUsed[j]; }
            }
            if (deltaRps > 0 && rpsUseDelta[refCount]) { if (i == MAX_DELTAS) return false; d1[i] = deltaRps; u1[i++] = rpsUsed[refCount]; }
            for (int j = 0; j < refPos; j++) {
                int d = s.deltaS1[ref][j] + deltaRps;
                if (d > 0 && rpsUseDelta[refNeg + j]) { if (i == MAX_DELTAS) return false; d1[i] = d; u1[i++] = rpsUsed[refNeg + j]; }
            }
            s.numPositive[idx] = i;
        } else {
            int neg = bits.ue(), pos = bits.ue();
            if (neg < 0 || neg > MAX_DELTAS || pos < 0 || pos > MAX_DELTAS) return false;
            int poc = 0;
            for (int i = 0; i < neg; i++) {
                poc -= bits.ue() + 1;
                s.deltaS0[idx][i] = poc;
                s.usedS0[idx][i] = bits.u(1) == 1;
            }
            poc = 0;
            for (int i = 0; i < pos; i++) {
                poc += bits.ue() + 1;
                s.deltaS1[idx][i] = poc;
                s.usedS1[idx][i] = bits.u(1) == 1;
            }
            s.numNegative[idx] = neg;
            s.numPositive[idx] = pos;
        }
        return !bits.failed();
    }

    private void hevcPps() {
        int id = bits.ue();
        if (id < 0 || id >= HEVC_PPS) return;
        hevcPpsValid[id] = false;
        int sps = bits.ue();
        bits.skip(1); // dependent_slice_segments_enabled_flag: a picture's first segment is never dependent
        boolean outputFlag = bits.u(1) == 1;
        int extraBits = bits.u(3);
        bits.skip(1); // sign_data_hiding_enabled_flag
        boolean cabacInit = bits.u(1) == 1;
        int l0 = bits.ue(), l1 = bits.ue();
        int initQp = 26 + bits.se();
        bits.skip(2); // constrained_intra_pred_flag, transform_skip_enabled_flag
        if (bits.u(1) == 1) bits.ue(); // diff_cu_qp_delta_depth
        bits.se(); bits.se(); // pps_cb_qp_offset, pps_cr_qp_offset
        bits.skip(1); // pps_slice_chroma_qp_offsets_present_flag
        boolean weighted = bits.u(1) == 1, bipred = bits.u(1) == 1;
        bits.skip(1); // transquant_bypass_enabled_flag
        boolean tiles = bits.u(1) == 1;
        bits.skip(1); // entropy_coding_sync_enabled_flag
        if (tiles) {
            int cols = bits.ue(), rows = bits.ue();
            if (cols < 0 || cols > 64 || rows < 0 || rows > 64) return;
            if (bits.u(1) == 0) {
                for (int i = 0; i < cols; i++) bits.ue();
                for (int i = 0; i < rows; i++) bits.ue();
            }
            bits.skip(1);
        }
        bits.skip(1); // pps_loop_filter_across_slices_enabled_flag
        if (bits.u(1) == 1) { // deblocking_filter_control_present_flag
            bits.skip(1);
            if (bits.u(1) == 0) { bits.se(); bits.se(); }
        }
        if (bits.u(1) == 1) skipHevcScalingListData();
        boolean lists = bits.u(1) == 1;
        if (bits.failed() || sps < 0 || sps >= HEVC_SPS || l0 < 0 || l0 > 14 || l1 < 0 || l1 > 14) return;
        hevcPpsSps[id] = sps;
        hevcOutputFlag[id] = outputFlag;
        hevcExtraBits[id] = extraBits;
        hevcCabacInit[id] = cabacInit;
        hevcRefL0Default[id] = l0;
        hevcRefL1Default[id] = l1;
        hevcInitQp[id] = initQp;
        hevcWeightedPred[id] = weighted;
        hevcWeightedBipred[id] = bipred;
        hevcListsModification[id] = lists;
        hevcPpsValid[id] = true;
    }

    private int hevcSlice(int nalType) {
        // Only a picture's first slice segment is read: it is never a dependent one, and it carries the base QP
        if (bits.u(1) == 0) return NO_PICTURE;
        if (nalType >= 16) bits.skip(1); // no_output_of_prior_pics_flag
        int ppsId = bits.ue();
        if (bits.failed() || ppsId < 0 || ppsId >= HEVC_PPS || !hevcPpsValid[ppsId]) return UNKNOWN;
        HevcSps s = hevcSps[hevcPpsSps[ppsId]];
        if (s == null || !s.valid) return UNKNOWN;
        bits.skip(hevcExtraBits[ppsId]);
        int sliceType = bits.ue(); // 0 B, 1 P, 2 I
        if (sliceType < 0 || sliceType > 2) return UNKNOWN;
        if (hevcOutputFlag[ppsId]) bits.skip(1);
        if (s.separateColourPlane) bits.skip(2);
        boolean temporalMvp = false;
        int numPicTotalCurr = 0;
        if (nalType != 19 && nalType != 20) { // not IDR
            bits.skip(s.log2MaxPocLsb);
            int rps;
            if (bits.u(1) == 0) {
                rps = s.numStRps;
                if (!hevcStRps(s, rps)) return UNKNOWN;
            } else {
                if (s.numStRps == 0) return UNKNOWN;
                rps = s.numStRps > 1 ? bits.u(ceilLog2(s.numStRps)) : 0;
                if (rps >= s.numStRps) return UNKNOWN;
            }
            for (int i = 0; i < s.numNegative[rps]; i++) if (s.usedS0[rps][i]) numPicTotalCurr++;
            for (int i = 0; i < s.numPositive[rps]; i++) if (s.usedS1[rps][i]) numPicTotalCurr++;
            if (s.longTermRefs) {
                int fromSps = s.numLongTermSps > 0 ? bits.ue() : 0;
                int pics = bits.ue();
                if (fromSps < 0 || fromSps > s.numLongTermSps || pics < 0 || pics > 32) return UNKNOWN;
                for (int i = 0; i < fromSps + pics; i++) {
                    if (i < fromSps) {
                        int lt = s.numLongTermSps > 1 ? bits.u(ceilLog2(s.numLongTermSps)) : 0;
                        if ((s.longTermUsedSps & (1 << lt)) != 0) numPicTotalCurr++;
                    } else {
                        bits.skip(s.log2MaxPocLsb);
                        if (bits.u(1) == 1) numPicTotalCurr++;
                    }
                    if (bits.u(1) == 1) bits.ue(); // delta_poc_msb_cycle_lt
                }
            }
            if (s.temporalMvp) temporalMvp = bits.u(1) == 1;
        }
        if (s.sao) {
            bits.skip(1);
            if (s.chromaArrayType != 0) bits.skip(1);
        }
        if (sliceType != 2) {
            boolean b = sliceType == 0;
            int l0 = hevcRefL0Default[ppsId], l1 = hevcRefL1Default[ppsId];
            if (bits.u(1) == 1) {
                l0 = bits.ue();
                if (b) l1 = bits.ue();
                if (l0 < 0 || l0 > 14 || l1 < 0 || l1 > 14) return UNKNOWN;
            }
            if (hevcListsModification[ppsId] && numPicTotalCurr > 1) {
                int entryBits = ceilLog2(numPicTotalCurr);
                if (bits.u(1) == 1) bits.skip(entryBits * (l0 + 1));
                if (b && bits.u(1) == 1) bits.skip(entryBits * (l1 + 1));
            }
            if (b) bits.skip(1); // mvd_l1_zero_flag
            if (hevcCabacInit[ppsId]) bits.skip(1);
            if (temporalMvp) {
                boolean fromL0 = !b || bits.u(1) == 1;
                if ((fromL0 && l0 > 0) || (!fromL0 && l1 > 0)) bits.ue(); // collocated_ref_idx
            }
            if ((hevcWeightedPred[ppsId] && !b) || (hevcWeightedBipred[ppsId] && b)) {
                boolean chroma = s.chromaArrayType != 0;
                bits.ue();
                if (chroma) bits.se();
                hevcSkipWeights(l0, chroma);
                if (b) hevcSkipWeights(l1, chroma);
            }
            bits.ue(); // five_minus_max_num_merge_cand
        }
        int qp = hevcInitQp[ppsId] + bits.se();
        if (bits.failed() || qp < -12 || qp > 51) return UNKNOWN;
        return result(qp, nalType >= 16 || sliceType == 2);
    }

    private void hevcSkipWeights(int refsMinus1, boolean chroma) {
        int luma = 0, chromaFlags = 0;
        for (int i = 0; i <= refsMinus1; i++) if (bits.u(1) == 1) luma |= 1 << i;
        if (chroma) for (int i = 0; i <= refsMinus1; i++) if (bits.u(1) == 1) chromaFlags |= 1 << i;
        for (int i = 0; i <= refsMinus1 && !bits.failed(); i++) {
            if ((luma & (1 << i)) != 0) { bits.se(); bits.se(); }
            if ((chromaFlags & (1 << i)) != 0) { bits.se(); bits.se(); bits.se(); bits.se(); }
        }
    }

    // --------------------------------------------------------------------------------------------------------- AV1
    // AV1 bitstream specification 5.3 (OBUs), 5.5 (sequence header), 5.9 (uncompressed frame header)

    private static final int SELECT = 2;
    private boolean seqValid, reducedStill, decoderModelInfo, equalPictureInterval, frameIdNumbers, use128, enableOrderHint,
            enableRefFrameMvs, enableSuperres, disableCdfUpdate;
    private int frameWidthBits, frameHeightBits, maxWidth, maxHeight, idLength, deltaFrameIdLength, orderHintBits,
            forceScreenContentTools, forceIntegerMv, bufferDelayLength, framePresentationLength, bufferRemovalLength,
            operatingPoints;
    private final int[] opIdc = new int[32];
    private int opDecoderModel; // bit per operating point
    /** Per reference slot: the frame's upscaled width and height (0: unknown), its base_q_idx and intra flag. */
    private final int[] slotWidth = new int[8], slotHeight = new int[8], slotQ = new int[8];
    private final boolean[] slotIntra = new boolean[8];
    private final int[] refIdx = new int[7];
    private int frameWidth, upscaledWidth, frameHeight;

    private int parseAv1(byte[] data, int length) {
        int at = 0, shown = NO_PICTURE;
        while (at < length) {
            int header = data[at] & 0xFF;
            int type = (header >> 3) & 15;
            boolean extension = (header & 4) != 0, hasSize = (header & 2) != 0;
            int temporalId = 0, spatialId = 0;
            at++;
            if (extension) {
                if (at >= length) return UNKNOWN;
                temporalId = (data[at] >> 5) & 7;
                spatialId = (data[at] >> 3) & 3;
                at++;
            }
            int size;
            if (hasSize) {
                long value = 0;
                int i = 0;
                for (; i < 8; i++) {
                    if (at >= length) return UNKNOWN;
                    int b = data[at++] & 0xFF;
                    value |= (long) (b & 0x7F) << (7 * i);
                    if ((b & 0x80) == 0) break;
                }
                if (i == 8 || value > length - at) return UNKNOWN;
                size = (int) value;
            } else {
                size = length - at;
            }
            int end = at + size;
            if (type == 1) { // sequence header
                bits.reset(data, at, end, false);
                av1SequenceHeader();
            } else if (type == 3 || type == 6) { // frame header, frame
                bits.reset(data, at, end, false);
                int r = av1FrameHeader(temporalId, spatialId);
                if (r == UNKNOWN) invalidateSlots();
                if (r != NO_PICTURE) shown = r;
            }
            at = end;
        }
        return shown;
    }

    private void invalidateSlots() {
        for (int i = 0; i < 8; i++) slotWidth[i] = 0;
    }

    private void av1SequenceHeader() {
        seqValid = false;
        bits.skip(3); // seq_profile
        bits.skip(1); // still_picture
        reducedStill = bits.u(1) == 1;
        decoderModelInfo = false;
        equalPictureInterval = false;
        opDecoderModel = 0;
        if (reducedStill) {
            operatingPoints = 1;
            opIdc[0] = 0;
            bits.skip(5);
        } else {
            if (bits.u(1) == 1) { // timing_info_present_flag
                bits.skip(64);
                equalPictureInterval = bits.u(1) == 1;
                if (equalPictureInterval) {
                    int zeros = 0;
                    while (bits.u(1) == 0) if (++zeros >= 32 || bits.failed()) return;
                    bits.skip(zeros);
                }
                decoderModelInfo = bits.u(1) == 1;
                if (decoderModelInfo) {
                    bufferDelayLength = bits.u(5) + 1;
                    bits.skip(32);
                    bufferRemovalLength = bits.u(5) + 1;
                    framePresentationLength = bits.u(5) + 1;
                }
            }
            boolean initialDisplayDelay = bits.u(1) == 1;
            operatingPoints = bits.u(5) + 1;
            for (int i = 0; i < operatingPoints; i++) {
                opIdc[i] = bits.u(12);
                if (bits.u(5) > 7) bits.skip(1); // seq_level_idx, seq_tier
                if (decoderModelInfo && bits.u(1) == 1) {
                    opDecoderModel |= 1 << i;
                    bits.skip(2 * bufferDelayLength + 1);
                }
                if (initialDisplayDelay && bits.u(1) == 1) bits.skip(4);
            }
        }
        frameWidthBits = bits.u(4) + 1;
        frameHeightBits = bits.u(4) + 1;
        maxWidth = bits.u(frameWidthBits) + 1;
        maxHeight = bits.u(frameHeightBits) + 1;
        frameIdNumbers = !reducedStill && bits.u(1) == 1;
        if (frameIdNumbers) {
            deltaFrameIdLength = bits.u(4) + 2;
            idLength = bits.u(3) + 1 + deltaFrameIdLength;
        }
        use128 = bits.u(1) == 1;
        bits.skip(2); // enable_filter_intra, enable_intra_edge_filter
        if (reducedStill) {
            enableOrderHint = false;
            enableRefFrameMvs = false;
            forceScreenContentTools = SELECT;
            forceIntegerMv = SELECT;
            orderHintBits = 0;
        } else {
            bits.skip(4); // interintra, masked compound, warped motion, dual filter
            enableOrderHint = bits.u(1) == 1;
            enableRefFrameMvs = false;
            if (enableOrderHint) {
                bits.skip(1); // enable_jnt_comp
                enableRefFrameMvs = bits.u(1) == 1;
            }
            forceScreenContentTools = bits.u(1) == 1 ? SELECT : bits.u(1);
            if (forceScreenContentTools > 0) forceIntegerMv = bits.u(1) == 1 ? SELECT : bits.u(1);
            else forceIntegerMv = SELECT;
            orderHintBits = enableOrderHint ? bits.u(3) + 1 : 0;
        }
        enableSuperres = bits.u(1) == 1;
        seqValid = !bits.failed();
    }

    /** The frame header's result if it shows a frame, {@link #NO_PICTURE} for a hidden one, or {@link #UNKNOWN}. */
    private int av1FrameHeader(int temporalId, int spatialId) {
        if (!seqValid) return UNKNOWN;
        int frameType;
        boolean showFrame, errorResilient;
        if (reducedStill) {
            frameType = 0;
            showFrame = true;
            errorResilient = true;
        } else {
            if (bits.u(1) == 1) { // show_existing_frame
                int slot = bits.u(3);
                if (bits.failed() || slotWidth[slot] == 0) return UNKNOWN;
                return result(slotQ[slot], slotIntra[slot]);
            }
            frameType = bits.u(2);
            showFrame = bits.u(1) == 1;
            if (showFrame && decoderModelInfo && !equalPictureInterval) bits.skip(framePresentationLength);
            if (!showFrame) bits.skip(1); // showable_frame
            errorResilient = frameType == 3 || (frameType == 0 && showFrame) || bits.u(1) == 1;
        }
        boolean intra = frameType == 0 || frameType == 2;
        disableCdfUpdate = bits.u(1) == 1;
        int screenContent = forceScreenContentTools == SELECT ? bits.u(1) : forceScreenContentTools;
        boolean forceInteger = intra;
        if (screenContent != 0) {
            int force = forceIntegerMv == SELECT ? bits.u(1) : forceIntegerMv;
            forceInteger |= force != 0;
        }
        if (frameIdNumbers) bits.skip(idLength);
        boolean sizeOverride = frameType == 3 || (!reducedStill && bits.u(1) == 1);
        bits.skip(orderHintBits);
        if (!intra && !errorResilient) bits.skip(3); // primary_ref_frame
        if (decoderModelInfo && bits.u(1) == 1) { // buffer_removal_time_present_flag
            for (int op = 0; op < operatingPoints; op++) {
                if ((opDecoderModel & (1 << op)) == 0) continue;
                int idc = opIdc[op];
                if (idc == 0 || (((idc >> temporalId) & 1) != 0 && ((idc >> (spatialId + 8)) & 1) != 0)) bits.skip(bufferRemovalLength);
            }
        }
        int refresh = frameType == 3 || (frameType == 0 && showFrame) ? 0xFF : bits.u(8);
        if ((!intra || refresh != 0xFF) && errorResilient && enableOrderHint) bits.skip(8 * orderHintBits);
        if (intra) {
            if (!av1FrameSize(sizeOverride)) return UNKNOWN;
            av1RenderSize();
            if (screenContent != 0 && upscaledWidth == frameWidth) bits.skip(1); // allow_intrabc
        } else {
            boolean shortSignaling = enableOrderHint && bits.u(1) == 1;
            if (shortSignaling) bits.skip(6); // last_frame_idx, gold_frame_idx
            for (int i = 0; i < 7; i++) {
                // With short signalling the references follow from the order hints (7.8); the sizes below then use
                // the first slot's, which is the stream's size in a stream of one resolution
                refIdx[i] = shortSignaling ? 0 : bits.u(3);
                if (frameIdNumbers) bits.skip(deltaFrameIdLength);
            }
            if (sizeOverride && !errorResilient) {
                boolean found = false;
                for (int i = 0; i < 7 && !found; i++) {
                    if (bits.u(1) == 1) {
                        int slot = refIdx[i];
                        if (slotWidth[slot] == 0) return UNKNOWN;
                        upscaledWidth = slotWidth[slot];
                        frameWidth = upscaledWidth;
                        frameHeight = slotHeight[slot];
                        found = true;
                    }
                }
                if (!found) {
                    if (!av1FrameSize(true)) return UNKNOWN;
                    av1RenderSize();
                } else {
                    av1Superres();
                }
            } else {
                if (!av1FrameSize(sizeOverride)) return UNKNOWN;
                av1RenderSize();
            }
            if (!forceInteger) bits.skip(1); // allow_high_precision_mv
            if (bits.u(1) == 0) bits.skip(2); // is_filter_switchable, interpolation_filter
            bits.skip(1); // is_motion_mode_switchable
            if (!errorResilient && enableRefFrameMvs) bits.skip(1); // use_ref_frame_mvs
        }
        if (!reducedStill && !disableCdfUpdate) bits.skip(1); // disable_frame_end_update_cdf
        if (!av1SkipTileInfo()) return UNKNOWN;
        int q = bits.u(8);
        if (bits.failed()) return UNKNOWN;
        for (int i = 0; i < 8; i++) {
            if ((refresh & (1 << i)) != 0) {
                slotWidth[i] = upscaledWidth;
                slotHeight[i] = frameHeight;
                slotQ[i] = q;
                slotIntra[i] = intra;
            }
        }
        return showFrame ? result(q, intra) : NO_PICTURE;
    }

    private boolean av1FrameSize(boolean override) {
        if (override) {
            frameWidth = bits.u(frameWidthBits) + 1;
            frameHeight = bits.u(frameHeightBits) + 1;
        } else {
            frameWidth = maxWidth;
            frameHeight = maxHeight;
        }
        upscaledWidth = frameWidth;
        av1Superres();
        return !bits.failed();
    }

    private void av1Superres() {
        if (enableSuperres && bits.u(1) == 1) {
            int denom = bits.u(3) + 9;
            frameWidth = (upscaledWidth * 8 + denom / 2) / denom;
        }
    }

    private void av1RenderSize() {
        if (bits.u(1) == 1) bits.skip(32);
    }

    /** tile_info() (5.9.15). False if the frame's size does not allow it. */
    private boolean av1SkipTileInfo() {
        int miCols = 2 * ((frameWidth + 7) >> 3), miRows = 2 * ((frameHeight + 7) >> 3);
        int sbCols = use128 ? (miCols + 31) >> 5 : (miCols + 15) >> 4;
        int sbRows = use128 ? (miRows + 31) >> 5 : (miRows + 15) >> 4;
        int sbSize = (use128 ? 5 : 4) + 2;
        int maxTileWidthSb = 4096 >> sbSize;
        int maxTileAreaSb = (4096 * 2304) >> (2 * sbSize);
        int minLog2TileCols = tileLog2(maxTileWidthSb, sbCols);
        int maxLog2TileCols = tileLog2(1, Math.min(sbCols, 64));
        int maxLog2TileRows = tileLog2(1, Math.min(sbRows, 64));
        int minLog2Tiles = Math.max(minLog2TileCols, tileLog2(maxTileAreaSb, sbRows * sbCols));
        int colsLog2, rowsLog2;
        if (bits.u(1) == 1) { // uniform_tile_spacing_flag
            colsLog2 = minLog2TileCols;
            while (colsLog2 < maxLog2TileCols && bits.u(1) == 1) colsLog2++;
            rowsLog2 = Math.max(minLog2Tiles - colsLog2, 0);
            while (rowsLog2 < maxLog2TileRows && bits.u(1) == 1) rowsLog2++;
        } else {
            int widest = 0, start = 0, cols = 0;
            while (start < sbCols) {
                int size = ns(Math.min(sbCols - start, maxTileWidthSb)) + 1;
                widest = Math.max(widest, size);
                start += size;
                if (++cols > 64 || bits.failed()) return false;
            }
            colsLog2 = tileLog2(1, cols);
            int area = minLog2Tiles > 0 ? (sbRows * sbCols) >> (minLog2Tiles + 1) : sbRows * sbCols;
            int maxTileHeightSb = Math.max(area / widest, 1);
            int rows = 0;
            start = 0;
            while (start < sbRows) {
                start += ns(Math.min(sbRows - start, maxTileHeightSb)) + 1;
                if (++rows > 64 || bits.failed()) return false;
            }
            rowsLog2 = tileLog2(1, rows);
        }
        if (colsLog2 > 0 || rowsLog2 > 0) bits.skip(colsLog2 + rowsLog2 + 2);
        return !bits.failed();
    }

    private static int tileLog2(int blockSize, int target) {
        int k = 0;
        while ((blockSize << k) < target) k++;
        return k;
    }

    /** ns(n) (4.10.10): a value below {@code n} in the fewest bits. */
    private int ns(int n) {
        int w = 32 - Integer.numberOfLeadingZeros(n);
        int m = (1 << w) - n;
        int v = bits.u(w - 1);
        return v < m ? v : (v << 1) - m + bits.u(1);
    }

    private static int ceilLog2(long n) {
        return n <= 1 ? 0 : 64 - Long.numberOfLeadingZeros(n - 1);
    }

    /**
     * An MSB-first bit reader over {@code data[pos..end)}, optionally skipping H.264/HEVC emulation prevention bytes
     * (00 00 03). Reads past the end give zeros and set {@link #failed}.
     */
    static final class Bits {
        private byte[] data;
        private int pos, end, zeros, cached;
        private long cache;
        private boolean epb, overrun;

        void reset(byte[] data, int start, int end, boolean emulationPrevention) {
            this.data = data;
            pos = start;
            this.end = end;
            epb = emulationPrevention;
            zeros = 0;
            cache = 0;
            cached = 0;
            overrun = false;
        }

        boolean failed() { return overrun; }

        private int nextByte() {
            if (pos >= end) { overrun = true; return 0; }
            int b = data[pos++] & 0xFF;
            if (epb) {
                if (zeros >= 2 && b == 3) {
                    zeros = 0;
                    if (pos >= end) { overrun = true; return 0; }
                    b = data[pos++] & 0xFF;
                }
                zeros = b == 0 ? zeros + 1 : 0;
            }
            return b;
        }

        /** The next {@code n} bits (0..32) as an unsigned value (n = 32 wraps to an int). */
        int u(int n) {
            if (n <= 0) return 0;
            while (cached < n) {
                cache = (cache << 8) | nextByte();
                cached += 8;
            }
            cached -= n;
            return (int) ((cache >>> cached) & ((1L << n) - 1));
        }

        void skip(int n) {
            while (n > 32) { u(32); n -= 32; }
            u(n);
        }

        /** ue(v), or -1 for a code longer than 31 bits (not valid in the fields read here) or past the end. */
        int ue() {
            int zeros = 0;
            while (u(1) == 0) {
                if (++zeros > 31 || overrun) { overrun = true; return -1; }
            }
            long value = (1L << zeros) - 1 + (zeros == 0 ? 0 : (u(zeros) & 0xFFFFFFFFL));
            return value > Integer.MAX_VALUE ? -1 : (int) value;
        }

        /** se(v). */
        int se() {
            int k = ue();
            if (k < 0) return 0;
            return (k & 1) != 0 ? (k + 1) >>> 1 : -(k >>> 1);
        }
    }
}
