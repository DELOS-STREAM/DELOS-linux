"""DELOS Pearl's steps around the net (#116, 2026-12-12, docs/PEARL.md "Steps"): the PyTorch ground truth of
PearlSteps.java and of the step shaders (pearl_cdef_dir.frag, the CDEF part of pearl_smooth.frag, pearl_change.frag,
the still blend and deband of pearl_detail.frag, pearl_carry.frag, pearl_grain_*.frag and the grain of
pearl_upscale.frag). Ported from the bench (build/sr-bench/pearl-steps/steps.py) in the form the GPU runs it.

All pictures are (B,C,h,w) in the stream's encoding, 0..1, row 0 the picture's top row; reads outside a picture repeat
its edge pixel. The quantiser input is the stream's mean Qstep (StreamQp.meanQstep, 8-bit code values; 0 = unknown,
which turns every QP-driven step off).
"""
import math
import torch
import torch.nn.functional as F

import pearlnet as pn

# sigma(Q) = SIGMA_Q_SCALE * Q ^ SIGMA_Q_POWER code values: the decoded picture's RMS error a quantiser step stands for
SIGMA_Q_SCALE, SIGMA_Q_POWER = .4, .65
# Per-frame QP scaling of the deblocking limits and the gate (f = clamp((Qstep / meanQstep) ^ EXP, 0.5, 2)): off
PEARL_QP_GATE_EXP = 0.0
QP_SCALE_MIN, QP_SCALE_MAX = .5, 2.
# CDEF-like smoothing next to edges: primary strength 4 sqrt(Q / 16) code values (at most 15), secondary a quarter
CDEF_STRENGTH, CDEF_SECONDARY, CDEF_DAMPING, CDEF_MAX = 4., .25, 4., 15.
CDEF_EDGE_LO, CDEF_EDGE_HI = .08, .2
CDEF_BLOCK, CDEF_APRON = 8, 4
# The eight directions (dy, dx) at distance 1 and 2, picture coordinates (AV1's 8 directions, 22.5 degrees apart)
CDEF_DIRS = (((-1, 1), (-2, 2)), ((0, 1), (-1, 2)), ((0, 1), (0, 2)), ((0, 1), (1, 2)),
             ((1, 1), (2, 2)), ((1, 0), (2, 1)), ((1, 0), (2, 0)), ((1, 0), (2, -1)))
# Still-area blend with the previous Pearl picture: half, where the deblocked 4 px means changed less than t..2t,
# t = STILL_T sigma(Q)
STILL_BLEND, STILL_T = .5, .75
# Detail carry from the motion-aligned previous Pearl picture: weight, limit per pixel, agreement threshold
# (x sigma(Q)), the energy ratio's fade
CARRY_WEIGHT, CARRY_LIMIT, CARRY_AGREE = .85, 8 / 255, 1.
CARRY_ENERGY_LO, CARRY_ENERGY_HI, CARRY_FLOOR = 1.1, 1.6, 1e-4
# Smear-targeted grain (off): amplitude in code values (bench 1.5/255), detector fades
GRAIN_AMPLITUDE = 0.
GRAIN_MID_LO, GRAIN_MID_HI = 1.5 / 255, 5 / 255
GRAIN_RATIO_LO, GRAIN_RATIO_HI = .35, .75
GRAIN_EDGE_LO, GRAIN_EDGE_HI = .08, .2
GRAIN_Q_MIN, GRAIN_Q_MAX = .5, 1.5
GRAIN_DARK_LO, GRAIN_DARK_HI = .03, .15
GRAIN_FLOOR = 1e-4
GRAIN_TILE = 64
# Deband (off): threshold DEBAND_K Q / 16 code values within DEBAND_MIN..DEBAND_MAX, radius 8..16 px then half
DEBAND_K = 0.
DEBAND_MIN, DEBAND_MAX = 1., 4.
DEBAND_RADIUS, DEBAND_DITHER = 8., .5 / 255


def sigma_q(q):
    return SIGMA_Q_SCALE * q ** SIGMA_Q_POWER / 255 if q > 0 else 0.


def qp_scale(qstep, mean_qstep, exp=PEARL_QP_GATE_EXP):
    if exp == 0 or qstep <= 0 or mean_qstep <= 0: return 1.
    return min(max((qstep / mean_qstep) ** exp, QP_SCALE_MIN), QP_SCALE_MAX)


def cdef_strength(q):
    return min(max(CDEF_STRENGTH * math.sqrt(q / 16), 0.), CDEF_MAX) if q > 0 else 0.


def deband_threshold(q, k=DEBAND_K):
    return min(max(k * q / 16, DEBAND_MIN), DEBAND_MAX) / 255 if k > 0 and q > 0 else 0.


def grain_q(q):
    """The grain detector's quantiser term."""
    return min(max(q / 16, GRAIN_Q_MIN), GRAIN_Q_MAX) if q > 0 else GRAIN_Q_MIN


def sstep(v, a, b):
    t = ((v - a) / (b - a)).clamp(0, 1)
    return t * t * (3 - 2 * t)


def at(img, ys, xs):
    """img (B,C,h,w) at integer picture positions ys (h',w'), xs (h',w'), clamped to the picture."""
    h, w = img.shape[2:]
    return img[:, :, ys.clamp(0, h - 1), xs.clamp(0, w - 1)]


def grid(h, w, dev):
    return torch.meshgrid(torch.arange(h, device=dev), torch.arange(w, device=dev), indexing="ij")


def hash32(x, y, salt):
    """The steps' integer hash of a position (PearlSteps.hash): int64 tensors holding unsigned 32-bit values."""
    m = 0xFFFFFFFF
    h = ((x * 0x8DA6B343) ^ (y * 0xD8163841) ^ (salt * 0xCB1AB31F)) & m
    h = (h ^ (h >> 16)) & m
    h = (h * 0x7FEB352D) & m
    h = (h ^ (h >> 15)) & m
    h = (h * 0x846CA68B) & m
    return (h ^ (h >> 16)) & m


def unit(h):
    """0..1 (below 1) of a hash: its top 24 bits."""
    return (h >> 8).float() / 16777216.


# ---------------------------------------------------------------- CDEF
def cdef_codes(x1):
    """Per 8x8 block (from the picture's top left, the last partial; (B,1,ceil(h/8),ceil(w/8))): 0 where the block and
    a 4 px apron span less than CDEF_EDGE_LO of luma (nothing to do), else 1 + its direction: the one whose doubled
    angle lies closest to minus the block's structure tensor's (Jxx - Jyy, 2 Jxy), from each pixel's gradient at its
    upper left corner (the 2x2 there; the first on a tie), PearlSteps.cdefDirection."""
    B, _, h, w = x1.shape
    dev = x1.device
    y = pn.luma(x1)[:, 0]
    hb, wb = -(-h // 8), -(-w // 8)
    by, bx = grid(hb, wb, dev)
    jj, ii = grid(16, 16, dev)  # apron rows, columns
    ys = (by[..., None, None] * 8 - CDEF_APRON + jj[None, None]).clamp(0, h - 1)
    xs = (bx[..., None, None] * 8 - CDEF_APRON + ii[None, None]).clamp(0, w - 1)
    win = y[:, ys, xs]  # (B, hb, wb, 16, 16)
    rng = win.flatten(-2).amax(-1) - win.flatten(-2).amin(-1)
    inner = win[..., 4:12, 4:12]
    left, up, diag = win[..., 4:12, 3:11], win[..., 3:11, 4:12], win[..., 3:11, 3:11]
    gx, gy = (inner + up - left - diag) / 2, (inner + left - up - diag) / 2
    xx, yy, xy = (gx * gx).sum((-1, -2)), (gy * gy).sum((-1, -2)), (gx * gy).sum((-1, -2))
    best = torch.full((B, hb, wb), -3.4e38, device=dev)
    code = torch.zeros((B, hb, wb), dtype=torch.long, device=dev)
    for k, (_, (dy, dx)) in enumerate(CDEF_DIRS):
        n = float(dx * dx + dy * dy)
        score = -((xx - yy) * (dx * dx - dy * dy) / n + 2 * xy * (2 * dx * dy) / n)
        better = score > best
        best = torch.where(better, score, best)
        code = torch.where(better, torch.full_like(code, k + 1), code)
    return torch.where(rng >= CDEF_EDGE_LO, code, torch.zeros_like(code))[:, None]


def constrain(d, s, damping=CDEF_DAMPING):
    """AV1's constrain in 8-bit code values: d kept while small, faded out above the strength s."""
    if s <= 0: return torch.zeros_like(d)
    shift = max(0., damping - math.floor(math.log2(max(s, 1.))))
    return torch.sign(d) * torch.minimum(d.abs(), (s - d.abs() / 2 ** shift).clamp_min(0))


def cdef(x1, codes, strength):
    """The constrained directional filter of x1 along each block's direction, mixed in by smoothstep(CDEF_EDGE_LO,
    CDEF_EDGE_HI) of the luma range of the pixel and its twelve taps; elsewhere (code 0, strength 0) x1 itself."""
    if strength <= 0: return x1.clone()
    B, C, h, w = x1.shape
    dev = x1.device
    yy, xx = grid(h, w, dev)
    pix = codes[:, 0][:, (yy // 8), (xx // 8)]  # (B, h, w)
    lum = pn.luma(x1)
    xs = x1 * 255
    out = x1.clone()
    sec = strength * CDEF_SECONDARY
    for k in range(8):
        m = (pix == k + 1)[:, None]
        if not bool(m.any()): continue
        acc = torch.zeros_like(xs)
        lo, hi = xs.clone(), xs.clone()
        llo, lhi = lum.clone(), lum.clone()
        taps = [(o, wt, strength) for o, wt in zip(CDEF_DIRS[k], (4, 2))]
        for kk in ((k + 2) % 8, (k - 2) % 8):
            taps += [(o, wt, sec) for o, wt in zip(CDEF_DIRS[kk], (2, 1))]
        for (dy, dx), wt, s in taps:
            for sg in (1, -1):
                t = at(xs, yy + sg * dy, xx + sg * dx)
                tl = at(lum, yy + sg * dy, xx + sg * dx)
                acc = acc + wt * constrain(t - xs, s)
                lo, hi = torch.minimum(lo, t), torch.maximum(hi, t)
                llo, lhi = torch.minimum(llo, tl), torch.maximum(lhi, tl)
        mix = sstep(lhi - llo, CDEF_EDGE_LO, CDEF_EDGE_HI)
        f = torch.minimum(torch.maximum(xs + acc / 16, lo), hi) / 255
        out = torch.where(m, x1 + (f - x1) * mix, out)
    return out


def smooth(x1, codes, strength, m):
    """pearl_smooth.frag with the CDEF: the centre CDEF-filtered, the 3x3 blur of x1 mixed in by the net's m."""
    y = cdef(x1, codes, strength)
    return y + m * (pn.blur3(x1) - y)


# ---------------------------------------------------------------- the 4 px means, the change, the still blend
def mean4(y):
    """pearl_mean.frag: mip level 2 of a luma (B,1,h,w) of at least 4 x 4 px: each texel the mean of the 4 x 4 block
    below it, the size rounded down (the last rows or columns left out)."""
    return F.avg_pool2d(y, 4)


def change(m_now, m_prev):
    """pearl_change.frag: the largest |now - before| of the 4 px means over each quarter-size texel's 3x3."""
    d = (m_now - m_prev).abs()
    return F.max_pool2d(F.pad(d, (1, 1, 1, 1), mode="replicate"), 3, 1)


def upsample(q, h, w):
    """A quarter-size map read bilinearly at the stream pixels' centres (texture read, edge repeated)."""
    return F.interpolate(q, (h, w), mode="bilinear", align_corners=False)


def still(xd, prev, chg, q, blend=STILL_BLEND):
    """xd blended towards the previous Pearl picture where the means hardly changed."""
    t = STILL_T * sigma_q(q)
    if blend <= 0 or t <= 0 or prev is None: return xd
    d = upsample(chg, *xd.shape[2:])
    return xd + blend * (1 - sstep(d, t, 2 * t)) * (prev - xd)


# ---------------------------------------------------------------- deband (static pattern)
def deband(x, thr):
    """Per pixel two rounds of four taps at a fixed random angle (radius 8..16 px, then half), read bilinearly from x:
    where every tap stays within thr of the value so far (per channel), the value becomes their mean; where the last
    round did and changed it (not on a perfectly flat area: black stays black), a fixed +-0.5 code value dither is
    added."""
    if thr <= 0: return x
    B, C, h, w = x.shape
    dev = x.device
    yy, xx = grid(h, w, dev)
    v = x.clone()
    moved = torch.zeros((B, 1, h, w), dtype=torch.bool, device=dev)
    for it in range(2):
        a = unit(hash32(xx, yy, 2 * it + 1)) * (2 * math.pi)
        r = (DEBAND_RADIUS + DEBAND_RADIUS * unit(hash32(xx, yy, 2 * it + 2))) / (2 ** it)
        dx, dy = r * torch.cos(a), r * torch.sin(a)
        taps = [sample(x, xx + ox, yy + oy) for ox, oy in ((dx, dy), (-dx, -dy), (-dy, dx), (dy, -dx))]
        dev_ = torch.stack([(t - v).abs() for t in taps]).amax(0).amax(1, keepdim=True)
        ok = dev_ < thr
        moved = ok & (dev_ > 0)
        v = torch.where(ok, sum(taps) / 4, v)
    dither = (unit(hash32(xx, yy, 5)) - unit(hash32(xx, yy, 6))) * DEBAND_DITHER
    return v + dither * moved


def sample(img, px, py):
    """Bilinear read of img at picture positions (px, py) (pixel centres at integers), the edge repeated."""
    h, w = img.shape[2:]
    gx = (px + .5) / w * 2 - 1
    gy = (py + .5) / h * 2 - 1
    g = torch.stack([gx, gy], -1)[None].expand(img.shape[0], -1, -1, -1)
    return F.grid_sample(img, g, mode="bilinear", padding_mode="border", align_corners=False)


# ---------------------------------------------------------------- the detail pass with its steps
def detail(x, P, scale=1., deband_thr=0., ret_gate=False):
    """pearlnet.pearl_stream's detail step (x: the smoothed picture) with the gate scaled by the per-frame QP scale and
    the deband in the gate's shut share; the gate is returned for the carry."""
    g = sstep(pn.range5(x), pn.GATE[0] * P["gam"] * scale, pn.GATE[1] * P["gam"] * scale)
    base = deband(x, deband_thr)
    xd = base + (pn.cas(x, P["s"]) - base) * g
    D = pn.luma(xd) - pn.mip_up(pn.luma(x))
    xd = xd + P["c"] * D / (1 + D.abs() / pn.KNEE) * g
    if "rho" in P: xd = xd + P["rho"]
    xd = xd.clamp(0, 1)
    return (xd, g) if ret_gate else xd


# ---------------------------------------------------------------- detail carry
def window3(lum, ys, xs):
    """The 3x3 lumas around (ys, xs) (each read clamped): (9, B, 1, h, w), row by row."""
    return torch.stack([at(lum, ys + j, xs + i) for j in (-1, 0, 1) for i in (-1, 0, 1)])


BINOMIAL = torch.tensor([1., 2., 1., 2., 4., 2., 1., 2., 1.]) / 16


def band(win):
    """From a 3x3 window: the 1 2 1 blur G, the fine band H = centre - G and the energy E = mean |y - G|."""
    g = (win * BINOMIAL.to(win).view(9, 1, 1, 1, 1)).sum(0)
    return g, win[4] - g, (win - g).abs().mean(0)


def carry(xd, gate, prev, vectors, q, weight=CARRY_WEIGHT):
    """pearl_carry.frag: per pixel the previous Pearl picture's fine band at x + v (v: integer stream px, (B,2,h,w),
    x then y) where it holds more detail than the current picture's, the coarse bands agree and the gate is open; added
    to R, G and B, at most CARRY_LIMIT."""
    t = CARRY_AGREE * sigma_q(q)
    if weight <= 0 or t <= 0 or prev is None: return xd
    B, C, h, w = xd.shape
    yy, xx = grid(h, w, xd.device)
    lc, lp = pn.luma(xd), pn.luma(prev)
    vx, vy = vectors[:, 0].long(), vectors[:, 1].long()
    gc, hc, ec = band(window3(lc, yy, xx))
    wins = []
    for j in (-1, 0, 1):
        for i in (-1, 0, 1):
            ys = (yy[None] + vy + j).clamp(0, h - 1)
            xs = (xx[None] + vx + i).clamp(0, w - 1)
            wins.append(torch.stack([lp[b, 0][ys[b], xs[b]] for b in range(B)])[:, None])
    gp, hp, ep = band(torch.stack(wins))
    agree = 1 - sstep((gc - gp).abs(), t, 3 * t)
    energy = sstep(ep / (ec + CARRY_FLOOR), CARRY_ENERGY_LO, CARRY_ENERGY_HI)
    dl = (weight * agree * energy * gate * (hp - hc)).clamp(-CARRY_LIMIT, CARRY_LIMIT)
    return (xd + dl).clamp(0, 1)


# ---------------------------------------------------------------- grain
def grain_measures(fin):
    """pearl_grain_measure.frag at half size (rounded up): per 2x2 block of the final picture's luma its mean m, the
    mean |y - m| and its range."""
    y = pn.luma(fin)
    h, w = y.shape[2:]
    hh, hw = -(-h // 2), -(-w // 2)
    yy, xx = grid(hh, hw, fin.device)
    v = torch.stack([at(y, 2 * yy + j, 2 * xx + i) for j in (0, 1) for i in (0, 1)])
    m = v.mean(0)
    return m, (v - m).abs().mean(0), v.amax(0) - v.amin(0)


def grain_smear(m, f, r, q):
    """pearl_grain_detect.frag: smeared texture per half-size pixel: mid-sized structure (mean |m - its 3x3 mean|)
    without a matching fine band (mean |y - m| over the 3x3), away from edges (the 3x3's luma span)."""
    hh, hw = m.shape[2:]
    yy, xx = grid(hh, hw, m.device)
    nb = lambda t: torch.stack([at(t, yy + j, xx + i) for j in (-1, 0, 1) for i in (-1, 0, 1)])
    M, Fm, R = nb(m), nb(f), nb(r)
    B_ = M.mean(0)
    mid = (M - B_).abs().mean(0)
    fine = Fm.mean(0)
    span = (M + R / 2).amax(0) - (M - R / 2).amin(0)
    qt = grain_q(q)
    return sstep(mid, GRAIN_MID_LO, GRAIN_MID_HI) * (1 - sstep(fine / (mid + GRAIN_FLOOR), GRAIN_RATIO_LO, GRAIN_RATIO_HI)) \
        * (1 - sstep(span, GRAIN_EDGE_LO, GRAIN_EDGE_HI)) * qt


def grain_tile():
    """The 64x64 grain tile (PearlSteps.grainTile): white noise (Box-Muller of the hash) minus its 3x3 1 2 1 blur
    (wrapping), scaled to unit RMS."""
    n = GRAIN_TILE
    yy, xx = grid(n, n, torch.device("cpu"))
    u1 = (unit(hash32(xx, yy, 11)) * 16777216 + 1) / 16777217.
    u2 = unit(hash32(xx, yy, 12))
    white = torch.sqrt(-2 * torch.log(u1)) * torch.cos(2 * math.pi * u2)
    k = torch.tensor([1., 2., 1.])
    blur = sum(k[j + 1] * k[i + 1] / 16 * torch.roll(white, (j, i), (0, 1)) for j in (-1, 0, 1) for i in (-1, 0, 1))
    band_ = white - blur
    return (band_ / band_.pow(2).mean().sqrt()).float()


def grain_offset(frame):
    """The tile's offset for picture number frame: a hash of it, 0..63 each way."""
    f = torch.tensor(frame, dtype=torch.long)
    return int(hash32(f, f, 13)) & 63, int(hash32(f, f, 14)) & 63


def add_grain(out, smear, amp, frame):
    """The grain at the output size: amp x the smear map (bilinear) x a fade-in from dark x the tile at the frame's
    offset, added to R, G and B."""
    if amp <= 0: return out
    B, C, H, W = out.shape
    tile = grain_tile().to(out.device)
    ox, oy = grain_offset(frame)
    yy, xx = grid(H, W, out.device)
    n = tile[(yy + oy) % GRAIN_TILE, (xx + ox) % GRAIN_TILE]
    s = F.interpolate(smear, (H, W), mode="bilinear", align_corners=False)
    return (out + amp * s * sstep(pn.luma(out), GRAIN_DARK_LO, GRAIN_DARK_HI) * n).clamp(0, 1)


# ---------------------------------------------------------------- the whole frame
class History:
    """What Pearl keeps from one picture to the next: its stream-size result and the 4 px means of the deblocked one."""

    def __init__(self):
        self.final, self.mean = None, None


def frame(net, x0, hdr, H, W, bpp, q, hist, vectors=None, qstep=0., sharpness=0., strength=1., quant=False,
          cdef_k=CDEF_STRENGTH, still_blend=STILL_BLEND, carry_weight=CARRY_WEIGHT, grain_amp=GRAIN_AMPLITUDE,
          deband_k=DEBAND_K, qp_exp=PEARL_QP_GATE_EXP, picture=0):
    """One Pearl picture with the steps, as Pearl.render draws it: x0 (1,3,h,w) at bpp bits per pixel and mean Qstep q;
    hist: History (updated); vectors: the carry's integer motion (1,2,h,w) or None (no carry). Returns the output
    and the stream-size result. quant: 8-bit intermediates as an SDR device stores them."""
    q8 = pn.q8 if quant else (lambda t: t)
    f = qp_scale(qstep, q, qp_exp)
    a, b, tc = pn.DB
    xdb = pn.deblock(x0, a * f, b * f, tc * f)
    P = pn.params_from(net(pn.features(xdb, torch.tensor([bool(hdr)]), torch.tensor([bpp]), torch.tensor([H / x0.shape[2]]),
                                       torch.tensor([float(H)]))),
                       x0.shape[2:])
    for k in ("s", "c", "rho"):
        if k in P: P[k] = P[k] * strength
    P["s"] = (P["s"] + .3 * sharpness).clamp(max=1.4)
    P["c"] = P["c"] + .15 * sharpness
    x1 = x0 + P["kdb"] * (xdb - x0)
    s = cdef_strength(q) * (cdef_k / CDEF_STRENGTH)
    xs = q8(smooth(x1, cdef_codes(x1), s, P["m"]))
    xd, g = detail(xs, P, f, deband_threshold(q, deband_k), True)
    m_now = mean4(pn.luma(xdb))
    if hist.final is not None and hist.mean is not None:
        xd = still(xd, hist.final, change(m_now, hist.mean), q, still_blend)
    xd = q8(xd)
    if vectors is not None and hist.final is not None:
        xd = q8(carry(xd, g, hist.final, vectors, q, carry_weight))
    hist.final, hist.mean = xd, m_now
    o = pn.easu(xd, H, W)
    if grain_amp > 0:
        m, fm, r = grain_measures(xd)
        o = add_grain(o, grain_smear(m, fm, r, q), grain_amp, picture)
    return (pn.q8(o) if quant else o), xd
