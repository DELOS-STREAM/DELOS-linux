#!/usr/bin/env python3
"""Turns a trained Pearl net checkpoint into Nacre, DELOS Pearl's weights file, and the golden data the tests check against
(#116).

  build/sr-bench/.venv/bin/python tools/pearl/export_weights.py [--faithful] [checkpoint.pt]

Writes, relative to the repository:
  app/src/main/assets/delos/nacre.json          the weights the app loads (NacreNet.java builds the shaders' constants
                                                from it when Pearl starts; nothing else changes when it is swapped)
  app/src/test/resources/nacre_golden.json      small synthetic pictures run through this file's PyTorch Pearl
                                                (pearlnet.py, the ground truth) at a given bit rate, scale and output
                                                height:
                                                NacreNetTest compares the CPU reference with it, tools/pearl/check_glsl.py
                                                the shaders
With --faithful, Nacre 2's faithful variant for the debug comparison switch instead (default checkpoint u4t):
  app/src/debug/assets/delos/nacre_faithful.json and app/src/test/resources/nacre_faithful_golden.json

The checkpoint is what the training saves: {"args": {"name", "C", "depth", "residual", "cfg", ...}, "state": ...}.
A net trained with the bit-rate, scale and output-height inputs (cfg "q", "scale" and "out", build/pearl-r3/train3.py;
its state dict has pearlnet.PNet's tensor names) is exported as it is. A net of an older layout without some of them
(gq1: no "out"; g6r: none) gets zero weights for the missing inputs, so it runs as it was trained. The app runs the depth-3 net with up to 8 channels, with or without the residual heads, the
clarity bound 0.8 and no other input (docs/PEARL.md).

Format 3 (format 2, gq1, had no output height; format 1 neither q nor scale): "features" is 13 and l1's weight rows have
13 columns, the 10 picture features and then q, scale and out ("inputs" names them). The app folds the last three into
layer 1's bias once per frame. The residual heads' black-level fold (fold_residual_offset) covers the whole bit-rate,
scale and output-height range. The tool
stops without writing anything if black does not stay black.
"""
import json, pathlib, sys

import numpy as np
import torch

HERE = pathlib.Path(__file__).resolve().parent
REPO = HERE.parent.parent
sys.path.insert(0, str(HERE))
import pearlnet as pn  # noqa: E402

WEIGHTS = REPO / "app/src/main/assets/delos/nacre.json"
GOLDEN = REPO / "app/src/test/resources/nacre_golden.json"
DEFAULT = REPO / "build/pearl-r4/runs/n2b/last.pt"
FAITHFUL_WEIGHTS = REPO / "app/src/debug/assets/delos/nacre_faithful.json"
FAITHFUL_GOLDEN = REPO / "app/src/test/resources/nacre_faithful_golden.json"
FAITHFUL_DEFAULT = REPO / "build/pearl-r4/runs/u4t/last.pt"
FORMAT = 3
INPUTS = ["block luma 0 - mean (x16)", "block luma 1 - mean (x16)", "block luma 2 - mean (x16)",
          "block luma 3 - mean (x16)", "block mean", "range5 max (x16)", "|luma - mip2| mean (x16)", "grid column",
          "grid row", "hdr", "q", "scale", "out"]
# The Sharpness setting on top of the net's maps, as NacreNet.java applies them (docs/PEARL.md, "Sharpness")
SHARPNESS_DETAIL, SHARPNESS_CLARITY, DETAIL_CAP = 0.3, 0.15, 1.4
# How far below zero the residual heads stay on black after the offset is folded out (raw head units; 6/255 x 0.01 =
# 0.06 code values of residual)
BLACK_MARGIN = 0.01
# The bits per pixel and scales the black-level fold and the flat check cover: wider than the app feeds the net (it caps
# bpp at 0.01..0.3, NacreNet.Q_MAX_BPP) on purpose
QS = [0.01, 0.03, 0.1, 0.3, 1.0, 3.0]
SCALES = [1.0, 1.333, 1.4333, 1.5, 2.0, 3.0]
# The output heights the fold covers
OUTS = [720, 1080, 1440, 2160]


def floats(t, digits=9):
    return [float(f"{v:.{digits}g}") for v in t.detach().double().flatten().tolist()]


def layer(conv):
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


@torch.no_grad()
def heads(net, x, hdr, bpp, scale, outh):
    """The raw heads on picture x (B,3,h,w) at bpp bits per pixel, upscaled by scale (output / stream height) to an
    output outh pixels tall."""
    return net(pn.features(pn.deblock(x), torch.tensor([hdr]), torch.tensor([bpp]), torch.tensor([scale]),
                           torch.tensor([float(outh)])))


def case(net, name, img, hdr, sharpness, out_scale, bpp):
    h, w = img.shape[:2]
    x0 = torch.tensor(img, dtype=torch.float32).permute(2, 0, 1)[None] / 255
    ow, oh = round(w * out_scale), round(h * out_scale)
    with torch.no_grad():
        z = heads(net, x0, hdr, bpp, oh / h, oh)
        P = pn.params_from(z, (h, w))
        P["s"] = (P["s"] + SHARPNESS_DETAIL * sharpness).clamp(max=DETAIL_CAP)
        P["c"] = P["c"] + SHARPNESS_CLARITY * sharpness
        xd = pn.pearl_stream(x0, P, pn.deblock(x0))
        out = pn.easu(xd, oh, ow)
    return {"name": name, "width": w, "height": h, "hdr": hdr, "sharpness": sharpness, "bpp": bpp, "scale": oh / h,
            "outHeight_on": float(pn.on(torch.tensor(float(oh)))), "input": img.reshape(-1).tolist(), "heads": [floats(z[0, k], 7) for k in range(z.shape[1])],
            "detailed": floats(xd[0].permute(1, 2, 0), 7), "outWidth": ow, "outHeight": oh,
            "output": floats(out[0].permute(1, 2, 0), 7)}


@torch.no_grad()
def fold_residual_offset(net):
    """Removes the residual heads' constant offset: on flat pictures the trained residual is not zero but a near-uniform
    lift (g6r: +1.8 code values on SDR black, +1.5 on PQ black), which would raise the black level. It cannot be folded
    out exactly (it varies with the level, the HDR flag, the bit rate, the scale and the output height through the ReLU layers),
    so each residual head's bias drops by the largest value it takes on black, SDR or PQ, over QS, SCALES and OUTS, plus
    BLACK_MARGIN:
    black then gets a residual below 0 (by more than the float and half-float rounding of the CPU reference and the
    shaders), which the detail pass's clamp keeps at exact black, and the rest of the flat range is left within a few
    tenths of a code value. Returns the amounts taken off."""
    if not net.residual: return []
    x = torch.zeros(1, 3, 64, 64)
    drop = torch.stack([heads(net, x, hdr, b, s, o)[0, 5:].amax((1, 2))
                        for hdr in (False, True) for b in QS for s in SCALES for o in OUTS]).amax(0) + BLACK_MARGIN
    net.head.bias[5:] -= drop
    return drop.tolist()


@torch.no_grad()
def flat_report(net):
    """The whole Pearl on flat pictures, 1.5x: the output's offset from the input in code values (min, max over QS and
    OUTS)."""
    rows = []
    for hdr in (False, True):
        for level in (0.0, 0.05, 0.2, 0.5, 0.8, 1.0):
            x = torch.full((1, 3, 32, 48), level)
            d = torch.stack([pn.run(net, x, torch.tensor([hdr]), 48, 72, torch.tensor([b]), outh=o)[0] - level
                             for b in QS for o in OUTS]) * 255
            rows.append((("PQ" if hdr else "SDR"), level, float(d.min()), float(d.max())))
    return rows


def load(path):
    """The checkpoint as a pearlnet.PNet with the q, scale and out inputs, and its name."""
    ck = torch.load(path, map_location="cpu", weights_only=False)
    a = ck["args"]
    cfg = a.get("cfg", {})
    if a["depth"] != 3 or a["C"] > 8:
        sys.exit(f"the app runs the depth-3 net with up to 8 channels; this one has depth {a['depth']}, C {a['C']}")
    extra = [k for k, v in cfg.items() if v and k not in ("C", "residual", "q", "scale", "out", "cmax")]
    if extra or cfg.get("cmax", .8) != .8:
        sys.exit(f"the app has no {extra or 'clarity bound other than 0.8'}")
    state = dict(ck["state"])
    w = state["l1.weight"]
    if pn.NFEAT <= w.shape[1] < pn.INPUTS:  # an older layout (no out; no q and scale): the missing inputs get no weight
        state["l1.weight"] = torch.cat([w, w.new_zeros(w.shape[0], pn.INPUTS - w.shape[1], 1, 1)], 1)
    elif w.shape[1] != pn.INPUTS:
        sys.exit(f"layer 1 has {w.shape[1]} inputs; the app has {pn.INPUTS} (q, scale and out)")
    net = pn.PNet(a["C"], a["residual"], 3).eval()
    net.load_state_dict(state)
    return net, a["name"]


def main():
    args = sys.argv[1:]
    faithful = "--faithful" in args
    args = [a for a in args if a != "--faithful"]
    weights_file, golden_file = (FAITHFUL_WEIGHTS, FAITHFUL_GOLDEN) if faithful else (WEIGHTS, GOLDEN)
    net, name = load(pathlib.Path(args[0]) if args else FAITHFUL_DEFAULT if faithful else DEFAULT)
    for kind, level, lo, hi in flat_report(net):
        print(f"trained, flat {kind} {level:.2f}: {lo:+.3f} .. {hi:+.3f} code values")
    drop = fold_residual_offset(net)
    print("residual offset taken off the heads' bias:", [round(d, 4) for d in drop])
    for kind, level, lo, hi in flat_report(net):
        print(f"exported, flat {kind} {level:.2f}: {lo:+.3f} .. {hi:+.3f} code values")
        if level == 0.0 and hi > 0.0:
            sys.exit(f"{kind} black does not stay black after the fold")
    weights = {"format": FORMAT, "name": name, "channels": net.C, "features": pn.INPUTS, "inputs": INPUTS,
               "residual": net.residual, "knee": False, "clarityMax": 0.8,
               "qNorm": "qn = clamp((log2(bpp) + 3) / 3, -1.5, 1.5); bpp = bits of the last 30 frames / (30 * stream width * height)",
               "scaleNorm": "sn = clamp((output height / stream height - 1.5) * 2, -1, 3)",
               "outNorm": "on = clamp(2 * log2(output height / 1440), -2, 2); output height = Pearl's output height in "
                          "pixels (the same height sn uses)",
               "residualOffsetRemoved": [float(f"{d:.9g}") for d in drop],
               "l1": layer(net.l1), "dw2": layer(net.dw2), "pw2": layer(net.pw2), "dw3": layer(net.dw3),
               "head": layer(net.head)}
    weights_file.write_text(json.dumps(weights, separators=(",", ":")) + "\n")
    golden = {"net": name,
              "cases": [case(net, "sdr 20 Mbps-like", picture(116), False, 0.0, 1.5, 0.16),
                        case(net, "sdr near clean", picture(118), False, 0.0, 1.4333, 1.2),
                        case(net, "hdr sharpness 100", picture(117), True, 1.0, 2.0, 0.08)]}
    golden_file.parent.mkdir(parents=True, exist_ok=True)
    golden_file.write_text(json.dumps(golden, separators=(",", ":")) + "\n")
    n = sum(p.numel() for p in net.parameters())
    print(f"{name}: {n} weights -> {weights_file.relative_to(REPO)} ({weights_file.stat().st_size} B), "
          f"golden -> {golden_file.relative_to(REPO)} ({golden_file.stat().st_size} B)")


if __name__ == "__main__":
    main()
