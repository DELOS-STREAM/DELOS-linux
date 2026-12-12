"""NacreNet: the tiny network that steers DELOS Pearl's filter per pixel (#116), and the differentiable PyTorch copy of
Pearl it was trained through. This file is the ground truth the app's net (NacreNet.java, PearlFilter.java and the
pearl_*.frag shaders) is checked against; export_weights.py turns a trained checkpoint into the app's weights file.

Pearl: deblock (8 px grid) -> detail at stream size (Sharpen only's CAS at
strength s behind the 1..6/255 5-tap luma range gate, clarity c * d / (1 + |d| / 0.06), d = luma - mip level 2 of the
smoothed picture) -> FSR 1 EASU 12-tap upscale with the 2x2 clamp.

The network runs at half the stream size on features of the deblocked picture, plus two inputs constant over a frame
(the stream's bit rate, qn, and the upscale's scale, sn; see features), and outputs bounded per-pixel parameters, read
bilinearly at the stream size:
  kdb   deblock strength      x1 = x0 + kdb (deblock(x0) - x0)        [0, 2]      Pearl: 1
  m     smoothing             x2 = x1 + m (blur3x3(x1) - x1)           [0, 1]      Pearl: 0
  s     detail strength       CAS strength                             [0, 1.4]    Pearl: 0.7 + 0.3 t
  gam   gate scale            gate = smoothstep(gam/255, 6 gam/255, r)  [1/4, 4]    Pearl: 1
  c     clarity gain                                                   [0, 0.8]    Pearl: 0.3 + 0.15 t
and in the residual variant a luma residual rho in [-6/255, 6/255] per stream pixel (4 channels at half size, pixel
shuffle), added after the detail pass. With zero head weights the network reproduces today's Pearl S0 exactly.
"""
import math
import torch, torch.nn as nn, torch.nn.functional as F

WL = torch.tensor([.2126, .7152, .0722]).view(1, 3, 1, 1)
DB = (.06, .012, .03)
GATE = (1 / 255, 6 / 255)
KNEE = .06


def luma(x): return (x * WL.to(x)).sum(1, keepdim=True)


def q8(t): return (t.clamp(0, 1) * 255).round() / 255


def shift(x, dx, dy):
    p = F.pad(x, (1, 1, 1, 1), mode="replicate")
    return p[:, :, 1 + dy:1 + dy + x.shape[2], 1 + dx:1 + dx + x.shape[3]]


def cross(x): return x, shift(x, 0, -1), shift(x, -1, 0), shift(x, 1, 0), shift(x, 0, 1)


def smooth(v, t0, t1):
    t = ((v - t0) / (t1 - t0)).clamp(0, 1)
    return t * t * (3 - 2 * t)


def range5(x):
    t = torch.stack(cross(luma(x)))
    return t.amax(0) - t.amin(0)


@torch.no_grad()
def deblock(lr, alpha=DB[0], beta=DB[1], tc=DB[2], grid=8):
    x = lr.clone()
    for dim in (3, 2):
        n = x.shape[dim]; idx = torch.arange(grid, n - 1, grid, device=x.device)
        sel = lambda o: x.index_select(dim, idx + o)
        p1, p0, q0, q1 = sel(-2), sel(-1), sel(0), sel(1)
        lp1, lp0, lq0, lq1 = luma(p1), luma(p0), luma(q0), luma(q1)
        on = ((lp0 - lq0).abs() < alpha) & ((lp1 - lp0).abs() < beta) & ((lq1 - lq0).abs() < beta)
        delta = (((q0 - p0) * 4 + (p1 - q1)) / 8).clamp(-tc, tc) * on
        x.index_copy_(dim, idx - 1, p0 + delta); x.index_copy_(dim, idx, q0 - delta)
    return x


def cas(x, s):
    """Sharpen only's filter (SharpenOnly.channel / casFragment) with a per-pixel strength s (B,1,H,W)."""
    e, b, d, f, h = cross(x)
    mn = torch.minimum(torch.minimum(torch.minimum(d, e), torch.minimum(f, b)), h)
    mx = torch.maximum(torch.maximum(torch.maximum(d, e), torch.maximum(f, b)), h)
    amp = ((torch.minimum(mn, 1 - mx) / mx.clamp_min(1e-4)).clamp(0, 1) + 1e-8).sqrt()
    w = -amp * (.2 * (s + 1e-6).sqrt())
    return (((b + d + f + h) * w + e) / (1 + 4 * w)).clamp(0, 1)


def mip_up(y, level=2):
    h, w = y.shape[2:]
    for _ in range(level): y = F.avg_pool2d(y, 2, ceil_mode=True)
    return F.interpolate(y, (h, w), mode="bilinear", align_corners=False)


def blur3(x):
    k = torch.tensor([1., 2., 1.], device=x.device, dtype=x.dtype) / 4
    k = (k[:, None] * k[None]).view(1, 1, 3, 3).repeat(x.shape[1], 1, 1, 1)
    return F.conv2d(F.pad(x, (1, 1, 1, 1), mode="replicate"), k, groups=x.shape[1])


def easu(lr, H, W, clamp=True):
    """FSR 1 EASU (fsr1.easu, exact reciprocals), batched: lr (B,3,h,w) -> (B,3,H,W). The kernel's direction and length
    analysis is computed on the detached input (its reciprocals have no useful gradient); gradients flow through the
    12 taps and the clamp."""
    B, C, h, w = lr.shape
    dev = lr.device
    ppx = (torch.arange(W, device=dev, dtype=torch.float32) + 0.5) * (w / W) - 0.5
    ppy = (torch.arange(H, device=dev, dtype=torch.float32) + 0.5) * (h / H) - 0.5
    fx = torch.floor(ppx); fy = torch.floor(ppy)
    px = (ppx - fx)[None, :].expand(H, W); py = (ppy - fy)[:, None].expand(H, W)
    fx = fx.long(); fy = fy.long()
    rcp = lambda x: 1.0 / torch.where(x == 0, torch.full_like(x, 1e-30), x)

    def tap(dx, dy):
        return lr.index_select(2, (fy + dy).clamp(0, h - 1)).index_select(3, (fx + dx).clamp(0, w - 1))

    OFF = {"b": (0, -1), "c": (1, -1), "e": (-1, 0), "f": (0, 0), "g": (1, 0), "h": (2, 0),
           "i": (-1, 1), "j": (0, 1), "k": (1, 1), "l": (2, 1), "n": (0, 2), "o": (1, 2)}
    T = {n: tap(*o) for n, o in OFF.items()}
    L = {n: (v[:, 2] * 0.5 + (v[:, 0] * 0.5 + v[:, 1])).detach() for n, v in T.items()}
    acc = {"dirx": 0., "diry": 0., "ln": 0.}

    def setf(wgt, lA, lB, lC, lD, lE):
        dc = lD - lC; cb = lC - lB
        lenX = rcp(torch.maximum(dc.abs(), cb.abs()))
        dX = lD - lB
        acc["dirx"] = acc["dirx"] + dX * wgt
        lenX = (dX.abs() * lenX).clamp(0, 1); acc["ln"] = acc["ln"] + lenX * lenX * wgt
        ec = lE - lC; ca = lC - lA
        lenY = rcp(torch.maximum(ec.abs(), ca.abs()))
        dY = lE - lA
        acc["diry"] = acc["diry"] + dY * wgt
        lenY = (dY.abs() * lenY).clamp(0, 1); acc["ln"] = acc["ln"] + lenY * lenY * wgt

    setf((1 - px) * (1 - py), L["b"], L["e"], L["f"], L["g"], L["j"])
    setf(px * (1 - py), L["c"], L["f"], L["g"], L["h"], L["k"])
    setf((1 - px) * py, L["f"], L["i"], L["j"], L["k"], L["n"])
    setf(px * py, L["g"], L["j"], L["k"], L["l"], L["o"])
    dirx, diry, ln = acc["dirx"], acc["diry"], acc["ln"]
    dirR = dirx * dirx + diry * diry
    zro = dirR < 1.0 / 32768.0
    dirR = torch.where(zro, torch.ones_like(dirR), torch.rsqrt(dirR.clamp_min(1e-30)))
    dirx = torch.where(zro, torch.ones_like(dirx), dirx)
    dirx = dirx * dirR; diry = diry * dirR
    ln = ln * 0.5; ln = ln * ln
    stretch = (dirx * dirx + diry * diry) * rcp(torch.maximum(dirx.abs(), diry.abs()))
    len2x = 1.0 + (stretch - 1.0) * ln; len2y = 1.0 - 0.5 * ln
    lob = 0.5 + ((1.0 / 4.0 - 0.04) - 0.5) * ln
    clp = rcp(lob)
    aC = 0.; aW = 0.
    for n, (ox, oy) in OFF.items():
        offx = ox - px; offy = oy - py
        vx = (offx * dirx + offy * diry) * len2x
        vy = (offx * -diry + offy * dirx) * len2y
        d2 = torch.minimum(vx * vx + vy * vy, clp)
        wB = 0.4 * d2 - 1.0; wA = lob * d2 - 1.0
        wB = wB * wB; wA = wA * wA
        wB = 25.0 / 16.0 * wB - (25.0 / 16.0 - 1.0)
        wgt = wB * wA
        aC = aC + T[n] * wgt[:, None]; aW = aW + wgt
    o = aC / aW[:, None]
    if not clamp: return o
    near = torch.stack([T["f"], T["g"], T["j"], T["k"]])
    return torch.minimum(near.amax(0), torch.maximum(near.amin(0), o))


# ---------------- the parameter network ----------------
NAMES = ("kdb", "m", "s", "gam", "c")
NFEAT = 10
# Layer 1's inputs: the NFEAT picture features, then the stream's bit rate (q), the scale and the output height (out),
# constant over a frame (Nacre, format 3; gq1, format 2, had no output height: it runs with a zero weight for it)
INPUTS = NFEAT + 3


def qn(bpp):
    """The bit-rate input: bpp = bits per stream pixel, averaged over the last 30 frames (0.125 bpp -> 0, 1 bpp -> 1)."""
    return ((torch.log2(bpp.clamp_min(1e-4)) + 3) / 3).clamp(-1.5, 1.5)


def sn(scale):
    """The scale input: scale = output height / stream height (1.5 -> 0, 2 -> 1; 1:1 and downscales as 1)."""
    return ((scale - 1.5) * 2).clamp(-1, 3)


def on(outh):
    """The output-height input: outh = Pearl's output height in pixels (1440 -> 0, 1080 -> -0.83, 2160 -> 1.17)."""
    return (2 * torch.log2(outh / 1440)).clamp(-2, 2)


def features(xdb, hdr, bpp, scale, outh):
    """(B,13,h/2,w/2): the 2x2 luma block minus its mean (x16), the mean, the 5-tap range (2x2 max, x16), |luma - mip 2|
    (2x2 mean, x16), the 8 px grid's border columns/rows (half-size index mod 4 in {0, 3}), the HDR flag, qn(bpp),
    sn(scale) and on(outh). The last three are constant per frame: the app folds them into layer 1's bias."""
    Y = luma(xdb)
    U = F.pixel_unshuffle(Y, 2)
    mu = U.mean(1, keepdim=True)
    r = F.max_pool2d(range5(xdb), 2) * 16
    dm = F.avg_pool2d((Y - mip_up(Y)).abs(), 2) * 16
    B, _, h, w = U.shape
    gx = ((torch.arange(w, device=xdb.device) % 4) % 3 == 0).to(xdb.dtype).view(1, 1, 1, w).expand(B, 1, h, w)
    gy = ((torch.arange(h, device=xdb.device) % 4) % 3 == 0).to(xdb.dtype).view(1, 1, h, 1).expand(B, 1, h, w)
    const = lambda v: v.to(xdb.dtype).view(B, 1, 1, 1).expand(B, 1, h, w)
    return torch.cat([(U - mu) * 16, mu, r, dm, gx, gy, const(hdr), const(qn(bpp)), const(sn(scale)),
                      const(on(outh))], 1)


class PNet(nn.Module):
    """1x1 (13->C) -> depthwise 3x3 + 1x1 -> depthwise 3x3 dilation 2 [+ 1x1 -> depthwise 3x3 for depth 4] -> 1x1 heads,
    ReLU between, replicate padding (texture clamp), all at half the stream size."""

    def __init__(self, C=6, residual=False, depth=3):
        super().__init__()
        self.C, self.residual, self.depth = C, residual, depth
        self.l1 = nn.Conv2d(INPUTS, C, 1)
        self.dw2 = nn.Conv2d(C, C, 3, padding=1, groups=C, padding_mode="replicate"); self.pw2 = nn.Conv2d(C, C, 1)
        self.dw3 = nn.Conv2d(C, C, 3, padding=2, dilation=2, groups=C, padding_mode="replicate")
        if depth == 4:
            self.pw3 = nn.Conv2d(C, C, 1)
            self.dw4 = nn.Conv2d(C, C, 3, padding=1, groups=C, padding_mode="replicate")
        self.K = 5 + (4 if residual else 0)
        self.head = nn.Conv2d(C, self.K, 1)
        nn.init.zeros_(self.head.weight)
        with torch.no_grad():
            self.head.bias.zero_()
            self.head.bias[1] = -6.0  # m ~ 0
            self.head.bias[4] = math.log(.375 / .625)  # c = 0.3

    def macs_per_half_px(self):  # q, scale and out fold into layer 1's bias: no MAC
        C = self.C
        m = NFEAT * C + 9 * C + C * C + 9 * C + C * self.K
        if self.depth == 4: m += C * C + 9 * C
        return m

    def forward(self, f):
        a = F.relu(self.l1(f))
        a = F.relu(self.pw2(self.dw2(a)))
        a = self.dw3(a)
        if self.depth == 4: a = self.dw4(F.relu(self.pw3(a)))
        return self.head(F.relu(a))


def params_from(z, size):
    """Head outputs at half size -> bounded parameter maps at the stream size."""
    up = F.interpolate(z[:, :5], size, mode="bilinear", align_corners=False)
    P = {"kdb": 2 * torch.sigmoid(up[:, 0:1]), "m": torch.sigmoid(up[:, 1:2]), "s": 1.4 * torch.sigmoid(up[:, 2:3]),
         "gam": torch.exp(math.log(4) * torch.tanh(up[:, 3:4])), "c": .8 * torch.sigmoid(up[:, 4:5])}
    if z.shape[1] > 5:
        P["rho"] = 6 / 255 * torch.tanh(F.pixel_shuffle(z[:, 5:9], 2))
    return {k: v.contiguous() for k, v in P.items()}


def const_params(x, s=.7, c=.3):
    o = torch.ones_like(x[:, :1])
    return {"kdb": o, "m": 0 * o, "s": s * o, "gam": o, "c": c * o}


def pearl_stream(x0, P, xdb=None, quant=False):
    """The stream-size part of Pearl with parameter maps P (each (B,1,h,w))."""
    if xdb is None: xdb = deblock(x0)
    x = x0 + P["kdb"] * (xdb - x0)
    if "m" in P: x = x + P["m"] * (blur3(x) - x)
    g = smooth(range5(x), GATE[0] * P["gam"], GATE[1] * P["gam"])
    xd = x + (cas(x, P["s"]) - x) * g
    D = luma(xd) - mip_up(luma(x))
    xd = xd + P["c"] * D / (1 + D.abs() / KNEE) * g
    if "rho" in P: xd = xd + P["rho"]
    xd = xd.clamp(0, 1)
    return q8(xd) if quant else xd


def run(net, x0, hdr, H, W, bpp, quant=False, P=None, outh=None):
    """Full learned Pearl: (B,3,h,w) decoded stream at bpp bits per pixel (B,) -> (B,3,H,W), plus the parameter maps.
    net None = today's Pearl. outh: the whole output's height for the output-height input (default H; a tile's H is
    not the picture's)."""
    xdb = deblock(x0)
    if P is None:
        scale = torch.full((x0.shape[0],), H / x0.shape[2])
        oh = torch.full((x0.shape[0],), float(H if outh is None else outh))
        P = const_params(x0) if net is None else params_from(net(features(xdb, hdr, bpp, scale, oh)), x0.shape[2:])
    xd = pearl_stream(x0, P, xdb, quant)
    o = easu(xd, H, W)
    return (q8(o) if quant else o), P
