#!/usr/bin/env python3
"""Turns a trained PearlNet checkpoint into DELOS Pearl's weights file and the golden data the tests check against (#116).

  build/sr-bench/.venv/bin/python tools/pearl/export_weights.py [checkpoint.pt]

Writes, relative to the repository:
  app/src/main/assets/delos/pearl_net.json      the weights the app loads (PearlNet.java builds the shaders' constants
                                                from it when Pearl starts; nothing else changes when it is swapped)
  app/src/test/resources/pearl_golden.json      small synthetic pictures run through this file's PyTorch Pearl
                                                (pearlnet.py, the ground truth): PearlNetGoldenTest compares the CPU
                                                reference with it, tools/pearl/check_glsl.py the shaders

The checkpoint is what build/pearl-net/train.py saves: {"args": {"name", "C", "depth", "residual", ...}, "state": ...}.
The app runs the depth-3 net with up to 8 channels, with or without the residual heads (docs/PEARL.md).
"""
import json, pathlib, sys

import numpy as np
import torch

HERE = pathlib.Path(__file__).resolve().parent
REPO = HERE.parent.parent
sys.path.insert(0, str(HERE))
import pearlnet as pn  # noqa: E402

WEIGHTS = REPO / "app/src/main/assets/delos/pearl_net.json"
GOLDEN = REPO / "app/src/test/resources/pearl_golden.json"
DEFAULT = REPO / "build/pearl-net/runs/g6r/best.pt"
FORMAT = 1
# The Sharpness setting on top of the net's maps, as PearlNet.java applies them (docs/PEARL.md, "Sharpness")
SHARPNESS_DETAIL, SHARPNESS_CLARITY, DETAIL_CAP = 0.3, 0.15, 1.4
# How far below zero the residual heads stay on black after the offset is folded out (raw head units; 6/255 x 0.01 =
# 0.06 code values of residual)
BLACK_MARGIN = 0.01


def floats(t, digits=9):
    return [float(f"{v:.{digits}g}") for v in t.detach().double().flatten().tolist()]


def layer(conv, depthwise=False):
    w = conv.weight.detach()
    rows = w.reshape(w.shape[0], -1)  # [out][in] for 1x1, [channel][ky * 3 + kx] for the depthwise 3x3
    return {"weight": [floats(r) for r in rows], "bias": floats(conv.bias)}


def picture(seed, w=24, h=16):
    """A small 8-bit test picture with what the net reacts to: a blocky gradient on the 8 px grid, fine texture, soft
    blobs, a hard edge, a thin bright line and colour, plus a little noise."""
    rng = np.random.default_rng(seed)
    y, x = np.mgrid[0:h, 0:w].astype(np.float64)
    img = np.zeros((h, w, 3))
    blocks = 70 + 9 * (x // 8) + 6 * (y // 8)
    texture = 120 + np.where(((x // 2) + (y // 2)) % 2 == 0, 6, -6) + 14 * np.sin(x * np.pi / 4) * np.sin(y * np.pi / 4)
    edge = np.where(y < h / 2, 30, 215) + np.where(np.abs(x - 19) < 0.5, 35, 0)
    base = np.where(x < 8, blocks, np.where(x < 16, texture, edge))
    for c, tint in enumerate((1.0, 0.92, 0.8)):
        img[..., c] = base * tint + rng.integers(-2, 3, (h, w))
    return np.clip(np.round(img), 0, 255).astype(np.uint8)


def case(net, name, img, hdr, sharpness, out_scale, full):
    h, w = img.shape[:2]
    x0 = torch.tensor(img, dtype=torch.float32).permute(2, 0, 1)[None] / 255
    with torch.no_grad():
        xdb = pn.deblock(x0)
        z = net(pn.features(xdb, torch.tensor([hdr])))
        P = pn.params_from(z, (h, w))
        P["s"] = (P["s"] + SHARPNESS_DETAIL * sharpness).clamp(max=DETAIL_CAP)
        P["c"] = P["c"] + SHARPNESS_CLARITY * sharpness
        xd = pn.pearl_stream(x0, P, xdb)
        ow, oh = round(w * out_scale), round(h * out_scale)
        out = pn.easu(xd, oh, ow)
    c = {"name": name, "width": w, "height": h, "hdr": hdr, "sharpness": sharpness,
         "input": img.reshape(-1).tolist(),
         "heads": [floats(z[0, k], 7) for k in range(z.shape[1])],
         "detailed": floats(xd[0].permute(1, 2, 0), 7)}
    if full:
        c.update(outWidth=ow, outHeight=oh, output=floats(out[0].permute(1, 2, 0), 7))
    return c


@torch.no_grad()
def flat_heads(net, level, hdr, size=64):
    """The residual heads (raw) on a flat picture of one level: the offset they add where there is nothing to correct."""
    x = torch.full((1, 3, size, size), float(level))
    return net(pn.features(pn.deblock(x), torch.tensor([hdr])))[0, 5:]


@torch.no_grad()
def fold_residual_offset(net):
    """Removes the residual heads' constant offset: on flat pictures the trained residual is not zero but a near-uniform
    lift (g6r: +1.8 code values on SDR black, +1.5 on PQ black), which would raise the black level. It cannot be folded
    out exactly (it varies with the level and the HDR flag through the ReLU layers), so each residual head's bias drops
    by the largest value it takes on black, SDR or PQ, plus BLACK_MARGIN: black then gets a residual below 0 (by more
    than the float and half-float rounding of the CPU reference and the shaders), which the detail pass's clamp keeps at
    exact black, and the rest of the flat range is left within a few tenths of a code value. Returns the amounts taken
    off."""
    if not net.residual: return []
    drop = torch.stack([flat_heads(net, 0.0, hdr).amax((1, 2)) for hdr in (False, True)]).amax(0) + BLACK_MARGIN
    net.head.bias[5:] -= drop
    return drop.tolist()


@torch.no_grad()
def flat_report(net):
    """The whole Pearl on flat pictures: the output's offset from the input, in code values (min, max)."""
    rows = []
    for hdr in (False, True):
        for level in (0.0, 0.05, 0.2, 0.5, 0.8, 1.0):
            x = torch.full((1, 3, 32, 48), level)
            o = pn.run(net, x, torch.tensor([hdr]), 48, 72)[0]
            d = (o - level) * 255
            rows.append((("PQ" if hdr else "SDR"), level, float(d.min()), float(d.max())))
    return rows


def main():
    path = pathlib.Path(sys.argv[1]) if len(sys.argv) > 1 else DEFAULT
    ck = torch.load(path, map_location="cpu", weights_only=False)
    a = ck["args"]
    if a["depth"] != 3 or a["C"] > 8:
        sys.exit(f"the app runs the depth-3 net with up to 8 channels; this one has depth {a['depth']}, C {a['C']}")
    net = pn.PNet(a["C"], a["residual"], a["depth"]).eval()
    net.load_state_dict(ck["state"])
    for kind, level, lo, hi in flat_report(net):
        print(f"trained, flat {kind} {level:.2f}: {lo:+.3f} .. {hi:+.3f} code values")
    drop = fold_residual_offset(net)
    print("residual offset taken off the heads' bias:", [round(d, 4) for d in drop])
    for kind, level, lo, hi in flat_report(net):
        print(f"exported, flat {kind} {level:.2f}: {lo:+.3f} .. {hi:+.3f} code values")
        if level == 0.0 and hi > 0.0:
            sys.exit(f"{kind} black does not stay black after the fold")
    weights = {"format": FORMAT, "name": a["name"], "channels": a["C"], "features": pn.NFEAT, "residual": a["residual"],
               "residualOffsetRemoved": [float(f"{d:.9g}") for d in drop],
               "l1": layer(net.l1), "dw2": layer(net.dw2), "pw2": layer(net.pw2), "dw3": layer(net.dw3),
               "head": layer(net.head)}
    WEIGHTS.write_text(json.dumps(weights, separators=(",", ":")) + "\n")
    golden = {"net": a["name"],
              "cases": [case(net, "sdr", picture(116), False, 0.0, 1.5, True),
                        case(net, "hdr sharpness 100", picture(117), True, 1.0, 1.5, False)]}
    GOLDEN.parent.mkdir(parents=True, exist_ok=True)
    GOLDEN.write_text(json.dumps(golden, separators=(",", ":")) + "\n")
    n = sum(p.numel() for p in net.parameters())
    print(f"{a['name']}: {n} weights -> {WEIGHTS.relative_to(REPO)} ({WEIGHTS.stat().st_size} B), "
          f"golden -> {GOLDEN.relative_to(REPO)} ({GOLDEN.stat().st_size} B)")


if __name__ == "__main__":
    main()
