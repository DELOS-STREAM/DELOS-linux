package com.limelight.binding.video;

/**
 * {@link TideCamera}'s robust camera fit on the CPU (docs/FRAME_GENERATION.md, "Dense field and fast camera turns"), apart from
 * its GL passes so that every platform running Tide fits the camera with this code.
 */
final class TideCameraFit {
    private TideCameraFit() {}

    /** A pair is fast when its field's mean vector length reaches this (luma px) or this share of its vectors are at the search's edge. */
    static final float FAST_MEAN = 20f, FAST_CAP_SHARE = 0.15f;
    /** A vector at least this long on an axis is at the driver's search edge (luma px). */
    static final float CAP_X = 30f, CAP_Y = 25f;
    /** The search: blocks of 4 × 4 texels at 1/8 size (32 × 32 luma px), full search ±9 × ±7 texels there. */
    static final int BLOCK = 4, RANGE_X = 9, RANGE_Y = 7;
    /** Sampling strides of the search at 1/2 size and at the luma size (64 of a block's 256 and 1024 texels). */
    static final int SPARSE_HALF = 2, SPARSE_LUMA = 4;
    /** A model moving any block farther than this (luma px) is degenerate: the next simpler model is taken. */
    static final double LIMIT_X = 100, LIMIT_Y = 80;

    /**
     * A robust homography fit to vectors ([vx], [vy], luma px, newer(x) ≈ older(x − v)) at points ([x], [y], luma px) with prior
     * weights [w]: started from the weighted median vector, IRLS with Cauchy weights on the vector residual (σ 16, 8, 4, then 2
     * until it settles), on coordinates normalised to the luma width; points without weight are left out. Falls back to an
     * affine, a similarity and a translation model when a fit would move a block farther than the search can reach (few
     * informative blocks, a scene cut). Returned as a homography in normalised coordinates, h0..h7: q = ((h0 p.x + h1 p.y + h2),
     * (h3 p.x + h4 p.y + h5)) / (h6 p.x + h7 p.y + 1), and the motion at p is (p − q) · lw / 2 luma px.
     */
    static double[] fitCamera(double[] vx, double[] vy, double[] x, double[] y, double[] w, double lw, double lh) {
        // The informative points only, in normalised coordinates
        int n = 0;
        for (double weight : w) if (weight > 0) n++;
        final double s = lw / 2;
        final double[] px = new double[n], py = new double[n], ux = new double[n], uy = new double[n], w0 = new double[n];
        for (int i = 0, k = 0; i < w.length; i++) {
            if (!(w[i] > 0)) continue;
            px[k] = (x[i] - lw / 2) / s;
            py[k] = (y[i] - lh / 2) / s;
            ux[k] = vx[i];
            uy[k] = vy[i];
            w0[k] = w[i];
            k++;
        }
        final double[] start = translation(weightedMedian(ux, w0), weightedMedian(uy, w0), s);
        if (n == 0) return start;
        for (char kind : new char[]{'H', 'A', 'S'}) {
            double[] h = fit(ux, uy, px, py, w0, s, kind, start);
            if (h != null && withinReach(h, x, y, lw, lh)) return h;
        }
        double[] h = fit(ux, uy, px, py, w0, s, 'T', start);
        return h != null ? h : start;
    }

    /** The motion at ([x], [y]) luma px under the homography [h] (fitCamera's form), into [out] (luma px). */
    static void motion(double[] h, double x, double y, double lw, double lh, double[] out) {
        final double s = lw / 2, px = (x - lw / 2) / s, py = (y - lh / 2) / s;
        final double d = h[6] * px + h[7] * py + 1;
        out[0] = (px - (h[0] * px + h[1] * py + h[2]) / d) * s;
        out[1] = (py - (h[3] * px + h[4] * py + h[5]) / d) * s;
    }

    private static boolean withinReach(double[] h, double[] x, double[] y, double lw, double lh) {
        final double[] v = new double[2];
        for (int i = 0; i < x.length; i++) {
            motion(h, x[i], y[i], lw, lh, v);
            if (!(Math.abs(v[0]) <= LIMIT_X && Math.abs(v[1]) <= LIMIT_Y)) return false;
        }
        return true;
    }

    private static final double[] SIGMAS = {16, 8, 4, 2, 2, 2, 2};
    // Each kind's unknowns in each axis's row: v.x / q.x rows first, then v.y / q.y rows
    private static final int[][] H_COLUMNS = {{0, 1, 2, 6, 7}, {3, 4, 5, 6, 7}}, A_COLUMNS = {{0, 2, 3}, {1, 4, 5}}, S_COLUMNS = {{0, 2, 3}, {1, 2, 3}};

    /**
     * One model kind ('T', 'S', 'A', 'H') fitted by IRLS from [start], as a homography; null when a solve fails. Points in
     * normalised coordinates ([px], [py]) with vectors ([vx], [vy]) and prior weights [w0]; [s] the normalisation (lw / 2).
     */
    private static double[] fit(double[] vx, double[] vy, double[] px, double[] py, double[] w0, double s, char kind, double[] start) {
        final int n = vx.length;
        final int m = kind == 'T' ? 2 : kind == 'S' ? 4 : kind == 'A' ? 6 : 8;
        final int[][] columns = kind == 'H' ? H_COLUMNS : kind == 'A' ? A_COLUMNS : S_COLUMNS;
        final int width = kind == 'H' ? 5 : 3;
        // The rows do not change between the steps (only the weights do): their values and targets, once
        double[] rows = null, targets = null;
        if (kind != 'T') {
            rows = new double[n * 2 * width];
            targets = new double[n * 2];
            for (int i = 0; i < n; i++) {
                final double a = px[i], b = py[i];
                final int r = i * 2 * width;
                if (kind == 'H') {
                    // q = p − v / s: h0 a + h1 b + h2 − h6 a q.x − h7 b q.x = q.x, and the same for q.y
                    final double qx = a - vx[i] / s, qy = b - vy[i] / s;
                    rows[r] = a; rows[r + 1] = b; rows[r + 2] = 1; rows[r + 3] = -a * qx; rows[r + 4] = -b * qx;
                    rows[r + 5] = a; rows[r + 6] = b; rows[r + 7] = 1; rows[r + 8] = -a * qy; rows[r + 9] = -b * qy;
                    targets[i * 2] = qx;
                    targets[i * 2 + 1] = qy;
                } else if (kind == 'S') {
                    // v.x = t0 + t2 a − t3 b, v.y = t1 + t2 b + t3 a
                    rows[r] = 1; rows[r + 1] = a; rows[r + 2] = -b;
                    rows[r + 3] = 1; rows[r + 4] = b; rows[r + 5] = a;
                    targets[i * 2] = vx[i];
                    targets[i * 2 + 1] = vy[i];
                } else {
                    // v.x = t0 + t2 a + t3 b, v.y = t1 + t4 a + t5 b
                    rows[r] = 1; rows[r + 1] = a; rows[r + 2] = b;
                    rows[r + 3] = 1; rows[r + 4] = a; rows[r + 5] = b;
                    targets[i * 2] = vx[i];
                    targets[i * 2 + 1] = vy[i];
                }
            }
        }
        final double[][] ata = new double[m][m];
        final double[] atb = new double[m];
        double[] h = start;
        for (double sigma : SIGMAS) {
            for (double[] row : ata) java.util.Arrays.fill(row, 0);
            java.util.Arrays.fill(atb, 0);
            double total = 0, sx = 0, sy = 0;
            for (int i = 0; i < n; i++) {
                // The current model's motion at the point and the Cauchy weight of the residual
                final double a = px[i], b = py[i], d = h[6] * a + h[7] * b + 1;
                final double ex = vx[i] - (a - (h[0] * a + h[1] * b + h[2]) / d) * s, ey = vy[i] - (b - (h[3] * a + h[4] * b + h[5]) / d) * s;
                final double weight = w0[i] / (1 + (ex * ex + ey * ey) / (sigma * sigma));
                total += weight;
                if (kind == 'T') { sx += weight * vx[i]; sy += weight * vy[i]; continue; }
                for (int axis = 0; axis < 2; axis++) {
                    final int r = (i * 2 + axis) * width;
                    final int[] cols = columns[axis];
                    final double target = targets[i * 2 + axis];
                    for (int u = 0; u < width; u++) {
                        final double wu = weight * rows[r + u];
                        atb[cols[u]] += wu * target;
                        for (int k = u; k < width; k++) ata[cols[u]][cols[k]] += wu * rows[r + k];
                    }
                }
            }
            if (total < 1e-6) break;
            if (kind == 'T') { h = translation(sx / total, sy / total, s); continue; }
            // The upper triangle was summed (columns ascend within a row): mirror it
            for (int r = 0; r < m; r++) {
                for (int c = 0; c < r; c++) ata[r][c] = ata[c][r];
                ata[r][r] += 1e-9;
            }
            final double[] t = gauss(ata, atb.clone());
            if (t == null) return null;
            final double[] next = kind == 'H' ? t : affine(t, s, kind);
            double change = 0;
            for (int k = 0; k < 8; k++) change = Math.max(change, Math.abs(next[k] - h[k]));
            h = next;
            // Settled at the last σ: the remaining steps would not move it (about 0.01 luma px at the corners)
            if (sigma == 2 && change * s < 0.01) break;
        }
        return h;
    }

    private static double[] translation(double tx, double ty, double s) {
        return new double[]{1, 0, -tx / s, 0, 1, -ty / s, 0, 0};
    }

    /** A similarity or affine model's v = a0 + B p (luma px) as a homography: q = p − v / s. */
    private static double[] affine(double[] t, double s, char kind) {
        final double a0 = t[0], a1 = t[1], b00, b01, b10, b11;
        if (kind == 'S') { b00 = t[2]; b01 = -t[3]; b10 = t[3]; b11 = t[2]; }
        else { b00 = t[2]; b01 = t[3]; b10 = t[4]; b11 = t[5]; }
        return new double[]{1 - b00 / s, -b01 / s, -a0 / s, -b10 / s, 1 - b11 / s, -a1 / s, 0, 0};
    }

    /** Gaussian elimination with partial pivoting (in place); null when singular. */
    private static double[] gauss(double[][] a, double[] b) {
        final int m = b.length;
        for (int c = 0; c < m; c++) {
            int pivot = c;
            for (int r = c + 1; r < m; r++) if (Math.abs(a[r][c]) > Math.abs(a[pivot][c])) pivot = r;
            if (Math.abs(a[pivot][c]) < 1e-12) return null;
            double[] tr = a[c]; a[c] = a[pivot]; a[pivot] = tr;
            double tb = b[c]; b[c] = b[pivot]; b[pivot] = tb;
            for (int r = c + 1; r < m; r++) {
                final double f = a[r][c] / a[c][c];
                if (f == 0) continue;
                for (int k = c; k < m; k++) a[r][k] -= f * a[c][k];
                b[r] -= f * b[c];
            }
        }
        final double[] x = new double[m];
        for (int r = m - 1; r >= 0; r--) {
            double sum = b[r];
            for (int k = r + 1; k < m; k++) sum -= a[r][k] * x[k];
            x[r] = sum / a[r][r];
        }
        return x;
    }

    /** The weighted median (robust to half the vectors being wrong), to a quarter luma px; 0 without weight. */
    private static double weightedMedian(double[] values, double[] w) {
        final int bins = 1025;
        final double[] histogram = new double[bins];
        double total = 0;
        for (int i = 0; i < values.length; i++) {
            final int bin = (int) Math.max(0, Math.min(bins - 1, Math.round(values[i] * 4) + bins / 2));
            histogram[bin] += w[i];
            total += w[i];
        }
        if (total <= 0) return 0;
        double sum = 0;
        for (int bin = 0; bin < bins; bin++) {
            sum += histogram[bin];
            if (sum >= total / 2) return (bin - bins / 2) / 4.0;
        }
        return 0;
    }
}
