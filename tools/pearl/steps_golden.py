#!/usr/bin/env python3
"""Writes app/src/test/resources/pearl_steps_golden.json: small pictures through each of Pearl's steps in PyTorch
(pearlsteps.py), the ground truth PearlStepsTest checks PearlSteps.java against (tools/pearl/check_glsl.py checks the
shaders against the same PyTorch). The inputs are made from the steps' hash (synthetic), so PearlStepsTest makes the
same ones; only the results are stored.

  build/sr-bench/.venv/bin/python tools/pearl/steps_golden.py
"""
import json, math, pathlib, sys

import torch
import torch.nn.functional as F

HERE = pathlib.Path(__file__).resolve().parent
REPO = HERE.parent.parent
sys.path.insert(0, str(HERE))
import pearlsteps as ps  # noqa: E402
import pearlnet as pn  # noqa: E402

W, H = 32, 24
GAIN, OFFSET = (1., .9, .8), (0., .03, .05)


def synthetic(seed, w=W, h=H):
    """PearlStepsTest.synthetic: an 8-bit RGB picture with an edge, ringing next to it, texture, a ramp and hash noise
    (+-1.5 code values), (1,3,h,w) 0..1."""
    out = torch.zeros(1, 3, h, w)
    for y in range(h):
        for x in range(w):
            base = (.25 if x < .45 * w else .7) + (.04 * math.sin(x * 1.7) if abs(x - .45 * w) < 4 else 0.)
            if x > .7 * w and y > .3 * h: base += .03 * math.sin(x * 2.1) * math.cos(y * 1.3)
            base += .1 * y / h
            for c in range(3):
                noise = (float(ps.unit(ps.hash32(torch.tensor(x), torch.tensor(y), torch.tensor(seed * 3 + c)))) - .5) * 3 / 255
                v = min(max(base * GAIN[c] + OFFSET[c] + noise, 0.), 1.)
                out[0, c, y, x] = math.floor(v * 255 + .5) / 255
    return out


def flat(t):
    return [round(float(v), 6) for v in t.flatten().tolist()]


def main():
    out = {"width": W, "height": H}
    x1 = synthetic(1)
    codes = ps.cdef_codes(x1)
    out["codes"] = [int(v) for v in codes.flatten().tolist()]
    m = torch.tensor([[(.2 + .2 * math.sin((y * W + x) / 7)) for x in range(W)] for y in range(H)]).view(1, 1, H, W)
    out["cdefStrength"] = 6.0
    out["smoothed"] = flat(ps.smooth(x1, codes, 6.0, m))

    prev = synthetic(2)
    now = prev.clone()
    now[:, :, :, 16:] = synthetic(3)[:, :, :, 16:]  # the right half changed
    chg = ps.change(ps.mean4(pn.luma(now)), ps.mean4(pn.luma(prev)))
    out["meanQstep"] = 20.0
    out["change"] = flat(chg)
    out["still"] = flat(ps.still(now, prev, chg, 20.0))

    gate = torch.tensor([[(y * W + x) % 5 / 4 for x in range(W)] for y in range(H)]).view(1, 1, H, W)
    vx = torch.tensor([[x // 8 % 3 - 1 for x in range(W)] for _ in range(H)], dtype=torch.float32)
    vy = torch.tensor([[y // 8 % 2 for _ in range(W)] for y in range(H)], dtype=torch.float32)
    out["carry"] = flat(ps.carry(synthetic(4), gate, synthetic(5), torch.stack([vx, vy])[None], 20.0))

    out["debandThreshold"] = 3 / 255
    out["deband"] = flat(ps.deband(x1, 3 / 255))

    final = synthetic(6)
    smear = ps.grain_smear(*ps.grain_measures(final), 20.0)
    out["smear"] = flat(smear)
    tile = ps.grain_tile()
    out["grainTile"] = flat(tile[0, :64])
    big = F.interpolate(final, (H * 3 // 2, W * 3 // 2), mode="bilinear", align_corners=False)
    out["grained"] = flat(ps.add_grain(big, smear, 3 / 255, 5))
    out["grainOffset"] = list(ps.grain_offset(5))
    pts = [(0, 0, 1), (7, 3, 2), (1919, 1079, 5), (123, 456, 14)]
    signed = lambda v: v - (1 << 32) if v >= 1 << 31 else v  # as Java's int holds it
    out["hashes"] = [[x, y, s, signed(int(ps.hash32(torch.tensor(x), torch.tensor(y), torch.tensor(s))))] for x, y, s in pts]
    path = REPO / "app/src/test/resources/pearl_steps_golden.json"
    path.write_text(json.dumps(out, separators=(",", ":")) + "\n")
    print(f"wrote {path} ({path.stat().st_size} bytes); codes {out['codes']}")


if __name__ == "__main__":
    main()
