#!/usr/bin/env python3
"""Runs DELOS Pearl's GLES shaders on the Mac (OpenGL 4.1 over Metal, the version line swapped) and compares them with
the PyTorch Pearl (pearlnet.py) running the app's weights file: the golden pictures of the tests (each at its bit rate
and scale), a larger synthetic picture at three bit rates and two scales, and the same picture stored upside down (the
stream copy's usual orientation). Optionally times the passes.

  build/sr-bench/.venv/bin/python tools/pearl/check_glsl.py [--time]

Precision: "float" runs every texture as 32-bit float (the arithmetic alone); "device" as the app stores them on an
SDR stream (RGBA8 stream pictures, RGB10_A2 deblock mix, RGBA16F net textures, R16F local means).
"""
import json, pathlib, sys

import moderngl
import numpy as np
import torch

HERE = pathlib.Path(__file__).resolve().parent
REPO = HERE.parent.parent
sys.path.insert(0, str(HERE))
import pearlnet as pn  # noqa: E402

ASSETS = REPO / "app/src/main/assets/delos"
WEIGHTS = json.loads((ASSETS / "pearl_net.json").read_text())
GOLDEN = json.loads((REPO / "app/src/test/resources/pearl_golden.json").read_text())
MARKER = "// PEARL_NET_WEIGHTS"
VS = "#version 410 core\nvoid main(){ vec2 p=vec2(float(gl_VertexID&1),float(gl_VertexID>>1)); gl_Position=vec4(p*2.0-1.0,0,1); }"


def glsl_constants(w):
    """PearlNet.glsl's text (the float literals may differ in form, not in value): layer 1's weight without the q and
    scale columns, and no layer 1 bias (the l1Bias uniform, l1_bias)."""
    heads = 5 + (4 if w["residual"] else 0)
    out = [f"const int CHANNELS = {w['channels']};", f"const int HEADS = {heads};"]
    for name in ("l1", "dw2", "pw2", "dw3", "head"):
        parts = [("WEIGHT", [r[:pn.NFEAT] for r in w[name]["weight"]])] if name == "l1" else \
            [("WEIGHT", w[name]["weight"]), ("BIAS", [w[name]["bias"]])]
        for part, rows in parts:
            v = [repr(float(np.float32(x))) for r in rows for x in r]
            out.append(f"const float {name.upper()}_{part}[{len(v)}] = float[{len(v)}]({', '.join(v)});")
    return "\n".join(out) + "\n"


def l1_bias(w, bpp, ow, oh, h):
    """PearlNet.l1Bias in float32: layer 1's bias with qn and sn folded in, as the app sets the l1Bias uniform."""
    qn = float(pn.qn(torch.tensor(bpp, dtype=torch.float32)))
    sn = float(pn.sn(torch.tensor(oh / h, dtype=torch.float32)))
    f = np.float32
    return [f(b) + f(r[pn.NFEAT]) * f(qn) + f(r[pn.NFEAT + 1]) * f(sn) for b, r in zip(w["l1"]["bias"], w["l1"]["weight"])]


def torch_net(w):
    net = pn.PNet(w["channels"], w["residual"], 3).eval()
    with torch.no_grad():
        for name in ("l1", "dw2", "pw2", "dw3", "head"):
            conv = getattr(net, name)
            conv.weight.copy_(torch.tensor(w[name]["weight"]).view(conv.weight.shape))
            conv.bias.copy_(torch.tensor(w[name]["bias"]))
    return net


ctx = moderngl.create_standalone_context(require=410)
CONSTS = glsl_constants(WEIGHTS)


def program(name):
    src = (ASSETS / name).read_text().split("\n", 1)[1].replace(MARKER, CONSTS)
    return ctx.program(vertex_shader=VS, fragment_shader="#version 410 core\n" + src)


P = {n: program(f"pearl_{n}.frag") for n in ("deblock", "mean", "net_features", "net_context", "net_heads", "mix",
                                              "smooth", "detail", "upscale")}


def texture(w, h, dtype, data=None, linear=False, components=4, internal_format=None):
    t = ctx.texture((w, h), components, data, dtype=dtype, internal_format=internal_format)
    t.repeat_x = t.repeat_y = False
    t.filter = (moderngl.LINEAR, moderngl.LINEAR) if linear else (moderngl.NEAREST, moderngl.NEAREST)
    return t


class Pearl:
    """The app's passes (Pearl.render) for one stream size."""

    def __init__(self, w, h, ow, oh, device):
        sd, nd = ("f1", "f2") if device else ("f4", "f4")
        hw, hh = (w + 1) // 2, (h + 1) // 2
        self.w, self.h, self.ow, self.oh, self.hw, self.hh = w, h, ow, oh, hw, hh
        self.deblocked, self.smoothed = texture(w, h, sd, linear=True), texture(w, h, sd, linear=True)
        # The deblock mix: RGB10_A2 on an SDR device (GL_RGB10_A2)
        self.mixed = texture(w, h, "f1", linear=True, internal_format=0x8059) if device else texture(w, h, nd, linear=True)
        self.detailed = texture(w, h, sd)
        self.mw, self.mh = max(1, max(1, w // 2) // 2), max(1, max(1, h // 2) // 2)
        self.mean = texture(self.mw, self.mh, nd, linear=True, components=1)
        self.f = [texture(hw, hh, nd) for _ in range(2)]
        self.c = [texture(hw, hh, nd) for _ in range(2)]
        self.params, self.clarity = texture(hw, hh, nd, linear=True), texture(hw, hh, nd, linear=True)
        self.residual = texture(hw, hh, nd)
        self.out = texture(ow, oh, "f4")
        self.fbo = {k: ctx.framebuffer(v) for k, v in (("deblock", [self.deblocked]), ("mean", [self.mean]),
                                                         ("features", self.f), ("context", self.c),
                                                         ("heads", [self.params, self.clarity, self.residual]),
                                                         ("mix", [self.mixed]), ("smooth", [self.smoothed]),
                                                         ("detail", [self.detailed]), ("upscale", [self.out]))}
        self.sd = sd

    def draw(self, name, size, textures, **uniforms):
        self.fbo[name].use()
        ctx.viewport = (0, 0) + size
        prog = P["net_" + name] if name in ("features", "context", "heads") else P[name]
        for i, (sampler, t) in enumerate(textures.items()):
            t.use(i)
            if sampler in prog: prog[sampler].value = i
        for k, v in uniforms.items():
            if k not in prog: continue
            if k == "l1Bias": prog[k].write(np.array(v, np.float32).tobytes())
            else: prog[k].value = v
        ctx.vertex_array(prog, []).render(moderngl.TRIANGLE_STRIP, vertices=4)

    def passes(self, source, flipped, hdr, sharpness, bpp):
        full, half, quarter = (self.w, self.h), (self.hw, self.hh), (self.mw, self.mh)
        return [lambda: self.draw("deblock", full, {"source": source}, topRowLast=flipped),
                lambda: self.draw("mean", quarter, {"picture": self.deblocked}),
                lambda: self.draw("features", half, {"deblocked": self.deblocked, "mean": self.mean}, topRowLast=flipped,
                                  hdr=float(hdr), l1Bias=l1_bias(WEIGHTS, bpp, self.ow, self.oh, self.h)),
                lambda: self.draw("context", half, {"layer0": self.f[0], "layer1": self.f[1]}),
                lambda: self.draw("heads", half, {"layer0": self.c[0], "layer1": self.c[1]}),
                lambda: self.draw("mix", full, {"source": source, "deblocked": self.deblocked, "parameters": self.params},
                                  topRowLast=flipped),
                lambda: self.draw("smooth", full, {"mixed": self.mixed, "parameters": self.params}, topRowLast=flipped),
                lambda: self.draw("mean", quarter, {"picture": self.smoothed}),
                lambda: self.draw("detail", full, {"source": self.smoothed, "parameters": self.params,
                                                "clarity": self.clarity, "residual": self.residual, "mean": self.mean},
                                  topRowLast=flipped, sharpness=float(sharpness)),
                lambda: self.draw("upscale", (self.ow, self.oh), {"source": self.detailed},
                                  scale=(self.w / self.ow, self.h / self.oh))]

    def run(self, img, hdr, sharpness, bpp, flipped=False):
        """img: HxWx3 float 0..1, top row first. Returns the detailed picture and the output, top row first."""
        h, w = img.shape[:2]
        rows = img[::-1] if flipped else img
        data = np.dstack([rows, np.ones((h, w))]).astype(np.float32)
        src = texture(w, h, self.sd, (np.round(data * 255).astype(np.uint8) if self.sd == "f1" else data).tobytes())
        for p in self.passes(src, int(flipped), hdr, sharpness, bpp): p()
        kinds = {"f1": np.uint8, "f2": np.float16, "f4": np.float32}
        read = lambda t, ww, hh: np.frombuffer(t.read(), kinds[t.dtype]).reshape(hh, ww, 4)[..., :3]
        det = read(self.detailed, w, h).astype(np.float32) / (255 if self.sd == "f1" else 1)
        out = read(self.out, self.ow, self.oh).astype(np.float32)
        src.release()
        return (det[::-1], out[::-1]) if flipped else (det, out)


@torch.no_grad()
def torch_run(net, img, hdr, sharpness, ow, oh, bpp):
    x0 = torch.tensor(np.ascontiguousarray(img), dtype=torch.float32).permute(2, 0, 1)[None]
    h, w = img.shape[:2]
    xdb = pn.deblock(x0)
    P_ = pn.params_from(net(pn.features(xdb, torch.tensor([bool(hdr)]), torch.tensor([bpp]), torch.tensor([oh / h]))),
                        (h, w))
    P_["s"] = (P_["s"] + 0.3 * sharpness).clamp(max=1.4)
    P_["c"] = P_["c"] + 0.15 * sharpness
    xd = pn.pearl_stream(x0, P_, xdb)
    return xd[0].permute(1, 2, 0).numpy(), pn.easu(xd, oh, ow)[0].permute(1, 2, 0).numpy()


def synthetic(w, h, seed=116):
    rng = np.random.default_rng(seed)
    y, x = np.mgrid[0:h, 0:w].astype(np.float64)
    base = 0.45 + 0.2 * np.sin(x / 7) * np.cos(y / 11) + 0.08 * ((x // 8 + y // 8) % 2)
    base = np.where((x > w / 2) & (y < h / 3), 0.05, base)  # a dark box with a hard border
    img = np.stack([base, base * 0.9 + 0.05, base * 0.8], -1) + rng.normal(0, 2 / 255, (h, w, 3))
    return np.clip(np.round(np.clip(img, 0, 1) * 255) / 255, 0, 1).astype(np.float32)


def check():
    net = torch_net(WEIGHTS)
    for c in GOLDEN["cases"]:
        img = np.array(c["input"], np.float32).reshape(c["height"], c["width"], 3) / 255
        ow, oh = c["outWidth"], c["outHeight"]
        det, out = Pearl(c["width"], c["height"], ow, oh, False).run(img, c["hdr"], c["sharpness"], c["bpp"])
        gd = np.array(c["detailed"], np.float32).reshape(det.shape)
        go = np.array(c["output"], np.float32).reshape(out.shape)
        print(f"golden '{c['name']}' {c['width']}x{c['height']} -> {ow}x{oh} at {c['bpp']} bpp, float: detailed "
              f"{np.abs(det - gd).max():.1e}, output {np.abs(out - go).max():.1e} (max |GLSL - PyTorch|)")
    sizes = (((256, 144, 384, 216), False, 0.0), ((256, 144, 512, 288), True, 1.0))
    for ((w, h, ow, oh), hdr, sharpness), bpp in ((s, b) for s in sizes for b in (0.01, 0.16, 0.3)):
        img = synthetic(w, h)
        td, to = torch_run(net, img, hdr, sharpness, ow, oh, bpp)
        for device in (False, True):
            for flipped in (False, True):
                det, out = Pearl(w, h, ow, oh, device).run(img, hdr, sharpness, bpp, flipped)
                print(f"synthetic {w}x{h} -> {ow}x{oh} {'HDR' if hdr else 'SDR'} S{int(sharpness * 100)} {bpp} bpp "
                      f"{'device' if device else 'float'}{' upside down' if flipped else ''}: detailed max "
                      f"{np.abs(det - td).max() * 255:.3f} cv, mean {np.abs(det - td).mean() * 255:.4f} cv; output max "
                      f"{np.abs(out - to).max() * 255:.3f} cv")


def timing():
    rng = np.random.default_rng(1)
    for (w, h), (ow, oh) in (((1920, 1080), (2752, 1548)), ((1920, 1080), (3840, 2160)), ((1280, 720), (1920, 1080))):
        p = Pearl(w, h, ow, oh, True)
        src = texture(w, h, "f1", (rng.random((h, w, 4)) * 255).astype(np.uint8).tobytes())
        passes = p.passes(src, 0, False, 0.0, 0.16)
        q = ctx.query(time=True)

        def median(fs, n=200):
            ts = []
            for i in range(n + 20):
                with q:
                    for f in fs: f()
                if i >= 20: ts.append(q.elapsed / 1e6)
            return float(np.median(ts))
        names = ("deblock", "deblock mean", "net features", "net context", "net heads", "mix", "smooth", "smooth mean",
                 "detail", "upscale")
        each = ", ".join(f"{n} {median([f]):.3f}" for n, f in zip(names, passes))
        print(f"{w}x{h} -> {ow}x{oh}: all {median(passes):.3f} ms; {each}")


if __name__ == "__main__":
    timing() if "--time" in sys.argv else check()
