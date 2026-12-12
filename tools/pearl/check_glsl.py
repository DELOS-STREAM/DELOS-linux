#!/usr/bin/env python3
"""Runs DELOS Pearl's GLES shaders on the Mac (OpenGL 4.1 over Metal, the version line swapped) and compares them with
the PyTorch Pearl (pearlnet.py) running the app's weights file: the golden pictures of the tests, a larger synthetic
picture, and the same picture stored upside down (the stream copy's usual orientation). Optionally times the passes.

  build/sr-bench/.venv/bin/python tools/pearl/check_glsl.py [--time]

Precision: "float" runs every texture as RGBA32F (the arithmetic alone); "device" as the app stores them on an SDR
stream (RGBA8 stream pictures, RGBA16F net textures).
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
    """PearlNet.glsl's text (the float literals may differ in form, not in value)."""
    heads = 5 + (4 if w["residual"] else 0)
    out = [f"const int CHANNELS = {w['channels']};", f"const int HEADS = {heads};"]
    for name in ("l1", "dw2", "pw2", "dw3", "head"):
        for part, rows in (("WEIGHT", w[name]["weight"]), ("BIAS", [w[name]["bias"]])):
            v = [repr(float(np.float32(x))) for r in rows for x in r]
            out.append(f"const float {name.upper()}_{part}[{len(v)}] = float[{len(v)}]({', '.join(v)});")
    return "\n".join(out) + "\n"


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


P = {n: program(f"pearl_{n}.frag") for n in ("deblock", "net_features", "net_context", "net_heads", "smooth", "detail",
                                              "upscale")}


def texture(w, h, dtype, data=None, linear=False, mips=False):
    t = ctx.texture((w, h), 4, data, dtype=dtype)
    t.repeat_x = t.repeat_y = False
    t.filter = (moderngl.LINEAR, moderngl.LINEAR) if linear else (moderngl.NEAREST, moderngl.NEAREST)
    if mips:
        t.build_mipmaps(0, 2)
        t.filter = (moderngl.LINEAR_MIPMAP_NEAREST, moderngl.LINEAR)
    return t


class Pearl:
    """The app's passes (Pearl.render) for one stream size."""

    def __init__(self, w, h, ow, oh, device):
        sd, nd = ("f1", "f2") if device else ("f4", "f4")
        hw, hh = (w + 1) // 2, (h + 1) // 2
        self.w, self.h, self.ow, self.oh, self.hw, self.hh = w, h, ow, oh, hw, hh
        self.deblocked, self.smoothed, self.detailed = (texture(w, h, sd) for _ in range(3))
        self.f = [texture(hw, hh, nd) for _ in range(2)]
        self.c = [texture(hw, hh, nd) for _ in range(2)]
        self.params, self.clarity = texture(hw, hh, nd, linear=True), texture(hw, hh, nd, linear=True)
        self.residual = texture(hw, hh, nd)
        self.out = texture(ow, oh, "f4")
        self.fbo = {k: ctx.framebuffer(v) for k, v in (("deblock", [self.deblocked]), ("features", self.f),
                                                         ("context", self.c),
                                                         ("heads", [self.params, self.clarity, self.residual]),
                                                         ("smooth", [self.smoothed]), ("detail", [self.detailed]),
                                                         ("upscale", [self.out]))}
        self.sd = sd

    def draw(self, name, size, textures, **uniforms):
        self.fbo[name].use()
        ctx.viewport = (0, 0) + size
        prog = P["net_" + name] if name in ("features", "context", "heads") else P[name]
        for i, (sampler, t) in enumerate(textures.items()):
            t.use(i)
            if sampler in prog: prog[sampler].value = i
        for k, v in uniforms.items():
            if k in prog: prog[k].value = v
        ctx.vertex_array(prog, []).render(moderngl.TRIANGLE_STRIP, vertices=4)

    def passes(self, source, flipped, hdr, sharpness):
        full, half = (self.w, self.h), (self.hw, self.hh)
        mips = lambda t: (t.build_mipmaps(0, 2), setattr(t, "filter", (moderngl.LINEAR_MIPMAP_NEAREST, moderngl.LINEAR)))
        return [lambda: self.draw("deblock", full, {"source": source}, topRowLast=flipped),
                lambda: mips(self.deblocked),
                lambda: self.draw("features", half, {"deblocked": self.deblocked}, topRowLast=flipped, hdr=float(hdr)),
                lambda: self.draw("context", half, {"layer0": self.f[0], "layer1": self.f[1]}),
                lambda: self.draw("heads", half, {"layer0": self.c[0], "layer1": self.c[1]}),
                lambda: self.draw("smooth", full, {"source": source, "deblocked": self.deblocked, "parameters": self.params},
                                  topRowLast=flipped),
                lambda: mips(self.smoothed),
                lambda: self.draw("detail", full, {"source": self.smoothed, "parameters": self.params,
                                                "clarity": self.clarity, "residual": self.residual},
                                  topRowLast=flipped, sharpness=float(sharpness)),
                lambda: self.draw("upscale", (self.ow, self.oh), {"source": self.detailed},
                                  scale=(self.w / self.ow, self.h / self.oh))]

    def run(self, img, hdr, sharpness, flipped=False):
        """img: HxWx3 float 0..1, top row first. Returns the detailed picture and the output, top row first."""
        h, w = img.shape[:2]
        rows = img[::-1] if flipped else img
        data = np.dstack([rows, np.ones((h, w))]).astype(np.float32)
        src = texture(w, h, self.sd, (np.round(data * 255).astype(np.uint8) if self.sd == "f1" else data).tobytes())
        for p in self.passes(src, int(flipped), hdr, sharpness): p()
        kinds = {"f1": np.uint8, "f2": np.float16, "f4": np.float32}
        read = lambda t, ww, hh: np.frombuffer(t.read(), kinds[t.dtype]).reshape(hh, ww, 4)[..., :3]
        det = read(self.detailed, w, h).astype(np.float32) / (255 if self.sd == "f1" else 1)
        out = read(self.out, self.ow, self.oh).astype(np.float32)
        src.release()
        return (det[::-1], out[::-1]) if flipped else (det, out)


@torch.no_grad()
def torch_run(net, img, hdr, sharpness, ow, oh):
    x0 = torch.tensor(np.ascontiguousarray(img), dtype=torch.float32).permute(2, 0, 1)[None]
    h, w = img.shape[:2]
    xdb = pn.deblock(x0)
    P_ = pn.params_from(net(pn.features(xdb, torch.tensor([bool(hdr)]))), (h, w))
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
        ow, oh = c.get("outWidth", c["width"] * 3 // 2), c.get("outHeight", c["height"] * 3 // 2)
        det, out = Pearl(c["width"], c["height"], ow, oh, False).run(img, c["hdr"], c["sharpness"])
        gd = np.array(c["detailed"], np.float32).reshape(det.shape)
        msg = f"golden '{c['name']}' {c['width']}x{c['height']}, float: detailed {np.abs(det - gd).max():.1e}"
        if "output" in c:
            msg += f", output {np.abs(out - np.array(c['output'], np.float32).reshape(out.shape)).max():.1e}"
        print(msg + " (max |GLSL - PyTorch|)")
    for (w, h, ow, oh), hdr, sharpness in (((256, 144, 384, 216), False, 0.0), ((256, 144, 512, 288), True, 1.0)):
        img = synthetic(w, h)
        td, to = torch_run(net, img, hdr, sharpness, ow, oh)
        for device in (False, True):
            for flipped in (False, True):
                det, out = Pearl(w, h, ow, oh, device).run(img, hdr, sharpness, flipped)
                print(f"synthetic {w}x{h} -> {ow}x{oh} {'HDR' if hdr else 'SDR'} S{int(sharpness * 100)} "
                      f"{'device' if device else 'float'}{' upside down' if flipped else ''}: detailed max "
                      f"{np.abs(det - td).max() * 255:.3f} cv, mean {np.abs(det - td).mean() * 255:.4f} cv; output max "
                      f"{np.abs(out - to).max() * 255:.3f} cv")


def timing():
    rng = np.random.default_rng(1)
    for (w, h), (ow, oh) in (((1920, 1080), (2752, 1548)), ((1920, 1080), (3840, 2160)), ((1280, 720), (1920, 1080))):
        p = Pearl(w, h, ow, oh, True)
        src = texture(w, h, "f1", (rng.random((h, w, 4)) * 255).astype(np.uint8).tobytes())
        passes = p.passes(src, 0, False, 0.0)
        q = ctx.query(time=True)

        def median(fs, n=200):
            ts = []
            for i in range(n + 20):
                with q:
                    for f in fs: f()
                if i >= 20: ts.append(q.elapsed / 1e6)
            return float(np.median(ts))
        names = ("deblock", "mips", "net features", "net context", "net heads", "smooth", "mips", "detail", "upscale")
        each = ", ".join(f"{n} {median([f]):.3f}" for n, f in zip(names, passes))
        print(f"{w}x{h} -> {ow}x{oh}: all {median(passes):.3f} ms; {each}")


if __name__ == "__main__":
    timing() if "--time" in sys.argv else check()
