package com.limelight.binding.video;

/**
 * DELOS Tide's own motion (docs/FRAME_GENERATION.md, "Own motion"), apart from its GL calls: the stand-in for the Adreno driver's
 * motion estimation (`glTexEstimateMotionQCOM`) on GPUs without it, and on DELOS for Linux. It is DELOS for Apple's motion
 * (MetalTide.swift `TideMotion`, TideShaders.metal `tideLumaPyramid` and `tideFlow`) with the same constants and arithmetic:
 * a pyramidal Lucas-Kanade flow at the luma size giving one vector per 8 × 8 luma px block, the Odin driver's grid. The GL
 * passes are [TideShaders#MOTION_BLUR], [TideShaders#MOTION_LEVEL] and [TideShaders#MOTION_FLOW]; [Reference] runs the same
 * arithmetic on the CPU (the GPU checks compare against it). Shared with DELOS for Linux (`shell-desktop/shared-sources.txt`).
 */
final class TideFlow {
    private TideFlow() {}

    /** The pyramid's levels (TideMotion.levels): level 3 is an eighth of the luma size. */
    static final int LEVELS = 4;
    /** The block (luma px) one vector stands for: the Odin driver's search block (TideMotion.block). */
    static final int BLOCK = 8;
    /** The flow's vectors point back to the older picture (MetalTide.sign): the passes after it read them with this orientation. */
    static final float SIGN = -1f;

    /** The luma width: half the picture's, rounded down to whole blocks (Tide.allocateWarp). */
    static int lumaWidth(int width) { return Math.max(BLOCK, width / 2 / BLOCK * BLOCK); }

    /** The luma height: half the picture's, rounded down to whole blocks. */
    static int lumaHeight(int height) { return Math.max(BLOCK, height / 2 / BLOCK * BLOCK); }

    /** The size of a pyramid level of [size] luma px. */
    static int levelSize(int size, int level) { return Math.max(1, size >> level); }

    /** The flow field's size at a level of [levelSize] px: one cell per 8 px, the last one partial. */
    static int cells(int levelSize) { return (levelSize + 7) / 8; }

    /**
     * The passes on the CPU, as the GPU stores their results: the pyramid in 8-bit (R8), the flow in half floats (RGBA16F). Bilinear
     * samples are exact here; a GPU's own filter precision makes its vectors differ by a few hundredths of a pixel.
     */
    static final class Reference {
        private Reference() {}

        /** A luma pyramid ([LEVELS] levels, values 0-1, rows from the first texture row) of the R8 luma [sharp] ([w] × [h]). */
        static float[][] pyramid(float[] sharp, int w, int h) {
            float[][] levels = new float[LEVELS][];
            float[] blurred = new float[w * h];
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    float v = 0f;
                    for (int j = -1; j <= 1; j++) {
                        for (int i = -1; i <= 1; i++) {
                            v += at(sharp, w, h, x + i, y + j) * ((2 - Math.abs(i)) * (2 - Math.abs(j)));
                        }
                    }
                    blurred[y * w + x] = r8(v / 16f);
                }
            }
            levels[0] = blurred;
            for (int level = 1; level < LEVELS; level++) {
                int fw = levelSize(w, level - 1), fh = levelSize(h, level - 1), lw = levelSize(w, level), lh = levelSize(h, level);
                float[] finer = levels[level - 1], out = new float[lw * lh];
                for (int y = 0; y < lh; y++) {
                    for (int x = 0; x < lw; x++) {
                        int px = x * 2, py = y * 2;
                        float v = at(finer, fw, fh, Math.min(px, fw - 1), Math.min(py, fh - 1))
                                + at(finer, fw, fh, Math.min(px + 1, fw - 1), Math.min(py, fh - 1))
                                + at(finer, fw, fh, Math.min(px, fw - 1), Math.min(py + 1, fh - 1))
                                + at(finer, fw, fh, Math.min(px + 1, fw - 1), Math.min(py + 1, fh - 1));
                        out[y * lw + x] = r8(0.25f * v);
                    }
                }
                levels[level] = out;
            }
            return levels;
        }

        /**
         * The flow from [newer] back to [older] (pyramids of a [w] × [h] luma): level 0's field, x and y per cell, row by row
         * ([cells] of the luma size each way), in luma px, pointing where a cell's content was in the older picture.
         */
        static float[] estimate(float[][] newer, float[][] older, int w, int h) {
            float[] coarse = null;
            for (int level = LEVELS - 1; level >= 0; level--) {
                int lw = levelSize(w, level), lh = levelSize(h, level), cw = cells(lw), ch = cells(lh);
                int coarseW = level == LEVELS - 1 ? 0 : cells(levelSize(w, level + 1)), coarseH = level == LEVELS - 1 ? 0 : cells(levelSize(h, level + 1));
                float[] field = new float[cw * ch * 2];
                for (int cy = 0; cy < ch; cy++) {
                    for (int cx = 0; cx < cw; cx++) {
                        float[] v = flow(newer[level], older[level], lw, lh, cx, cy, coarse, coarseW, coarseH);
                        field[(cy * cw + cx) * 2] = half(v[0]);
                        field[(cy * cw + cx) * 2 + 1] = half(v[1]);
                    }
                }
                coarse = field;
            }
            return coarse;
        }

        private static float[] flow(float[] cur, float[] prev, int w, int h, int cx, int cy, float[] coarse, int coarseW, int coarseH) {
            int centerX = Math.min(cx * 8 + 4, w - 1), centerY = Math.min(cy * 8 + 4, h - 1);
            int[] tx = new int[16], ty = new int[16];
            float[] values = new float[16];
            for (int i = 0; i < 16; i++) {
                tx[i] = clamp(centerX + (i & 3) * 2 - 3, w);
                ty[i] = clamp(centerY + (i >> 2) * 2 - 3, h);
                values[i] = cur[ty[i] * w + tx[i]];
            }
            float mx = 0f, my = 0f;
            if (coarse != null) {
                float parentX = (centerX + 0.5f) * 0.5f - 0.5f, parentY = (centerY + 0.5f) * 0.5f - 0.5f;
                // texture(coarse, gridUv) with gridUv = (parent / 8) / size: texel coordinates gridUv · size − 0.5
                float[] c = bilinear2(coarse, coarseW, coarseH, parentX / 8f - 0.5f, parentY / 8f - 0.5f);
                mx = c[0] * 2f;
                my = c[1] * 2f;
                if (cost(values, tx, ty, prev, w, h, 0f, 0f) < cost(values, tx, ty, prev, w, h, mx, my)) mx = my = 0f;
            } else {
                float best = 0f;
                for (int i = 0; i < 16; i++) best += Math.abs(values[i] - prev[ty[i] * w + tx[i]]);
                search:
                for (int y = -3; y <= 3; y++) {
                    for (int x = -3; x <= 3; x++) {
                        if (best <= 0f) break search;
                        float c = 0f;
                        for (int i = 0; i < 16; i++) {
                            c += Math.abs(values[i] - prev[clamp(ty[i] + y, h) * w + clamp(tx[i] + x, w)]);
                            if (c >= best) break;
                        }
                        if (c < best) {
                            best = c;
                            mx = x;
                            my = y;
                        }
                    }
                }
            }
            float[] gx = new float[16], gy = new float[16];
            float m0 = 0f, m1 = 0f, m2 = 0f;
            for (int i = 0; i < 16; i++) {
                int x = tx[i], y = ty[i];
                gx[i] = 0.5f * (cur[y * w + clamp(x + 1, w)] - cur[y * w + clamp(x - 1, w)]);
                gy[i] = 0.5f * (cur[clamp(y + 1, h) * w + x] - cur[clamp(y - 1, h) * w + x]);
                m0 += gx[i] * gx[i];
                m1 += gx[i] * gy[i];
                m2 += gy[i] * gy[i];
            }
            float determinant = m0 * m2 - m1 * m1;
            if (determinant >= 1e-8f) {
                for (int iteration = 0; iteration < 6; iteration++) {
                    float rx = 0f, ry = 0f;
                    for (int i = 0; i < 16; i++) {
                        float d = bilinear(prev, w, h, tx[i] + mx, ty[i] + my) - values[i];
                        rx += gx[i] * d;
                        ry += gy[i] * d;
                    }
                    float dx = (m2 * rx - m1 * ry) / determinant, dy = (m0 * ry - m1 * rx) / determinant;
                    float limit = Math.max(1f, (float) Math.sqrt(dx * dx + dy * dy) / 2f);
                    mx -= dx / limit;
                    my -= dy / limit;
                    if (dx * dx + dy * dy < 0.0001f) break;
                }
            }
            return new float[]{mx, my};
        }

        private static float cost(float[] values, int[] tx, int[] ty, float[] prev, int w, int h, float mx, float my) {
            float c = 0f;
            for (int i = 0; i < 16; i++) c += Math.abs(values[i] - bilinear(prev, w, h, tx[i] + mx, ty[i] + my));
            return c;
        }

        /** A clamp-to-edge bilinear sample at texel coordinates ([x], [y] = a texel's centre). */
        private static float bilinear(float[] p, int w, int h, float x, float y) {
            int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
            float fx = x - x0, fy = y - y0;
            float top = at(p, w, h, x0, y0) * (1f - fx) + at(p, w, h, x0 + 1, y0) * fx;
            float bottom = at(p, w, h, x0, y0 + 1) * (1f - fx) + at(p, w, h, x0 + 1, y0 + 1) * fx;
            return top * (1f - fy) + bottom * fy;
        }

        private static float[] bilinear2(float[] field, int w, int h, float x, float y) {
            int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
            float fx = x - x0, fy = y - y0;
            float[] out = new float[2];
            for (int k = 0; k < 2; k++) {
                float top = field[(clamp(y0, h) * w + clamp(x0, w)) * 2 + k] * (1f - fx) + field[(clamp(y0, h) * w + clamp(x0 + 1, w)) * 2 + k] * fx;
                float bottom = field[(clamp(y0 + 1, h) * w + clamp(x0, w)) * 2 + k] * (1f - fx) + field[(clamp(y0 + 1, h) * w + clamp(x0 + 1, w)) * 2 + k] * fx;
                out[k] = top * (1f - fy) + bottom * fy;
            }
            return out;
        }

        private static float at(float[] p, int w, int h, int x, int y) { return p[clamp(y, h) * w + clamp(x, w)]; }

        private static int clamp(int v, int size) { return Math.max(0, Math.min(size - 1, v)); }

        /** A value as an R8 texture stores it. */
        static float r8(float v) { return Math.round(Math.max(0f, Math.min(1f, v)) * 255f) / 255f; }

        /** A value as a half float stores it (round to nearest, the normal range the vectors use). */
        static float half(float v) {
            if (v == 0f) return 0f;
            float ulp = Math.scalb(1f, Math.max(Math.getExponent(v), -14) - 10);
            return Math.round(v / ulp) * ulp;
        }
    }
}
