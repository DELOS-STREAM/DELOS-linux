#!/usr/bin/env python3
"""Runs DELOS Pearl's GLES shaders on the Mac (OpenGL 4.1 over Metal, the version line swapped) and compares them with
the PyTorch Pearl (pearlnet.py) running the app's weights file: the golden pictures of the tests (each at its bit rate
and scale), a larger synthetic picture at three bit rates and two scales, and the same picture stored upside down (the
stream copy's usual orientation); then the steps around the net (pearlsteps.py: CDEF, still blend, detail carry along
a motion field, deband, grain, the QP gate scale) over three pictures in a row, SDR and HDR, upright and upside down.
Optionally times the passes, with every step on.

  build/sr-bench/.venv/bin/python tools/pearl/check_glsl.py [--steps | --time [stream_frame.png]]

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
import pearlsteps as ps  # noqa: E402

ASSETS = REPO / "app/src/main/assets/delos"
WEIGHTS = json.loads((ASSETS / "nacre.json").read_text())
GOLDEN = json.loads((REPO / "app/src/test/resources/nacre_golden.json").read_text())
MARKER = "// PEARL_NET_WEIGHTS"
OPTIONS = "// PEARL_STEP_OPTIONS"
VS = "#version 410 core\nvoid main(){ vec2 p=vec2(float(gl_VertexID&1),float(gl_VertexID>>1)); gl_Position=vec4(p*2.0-1.0,0,1); }"


def glsl_constants(w):
    """NacreNet.glsl's text (the float literals may differ in form, not in value): layer 1's weight without the q, scale
    and out columns, and no layer 1 bias (the l1Bias uniform, l1_bias)."""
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
    """NacreNet.l1Bias in float32: layer 1's bias with qn, sn and on folded in, as the app sets the l1Bias uniform."""
    qn = float(pn.qn(torch.tensor(bpp, dtype=torch.float32)))
    sn = float(pn.sn(torch.tensor(oh / h, dtype=torch.float32)))
    on = float(pn.on(torch.tensor(float(oh), dtype=torch.float32)))
    f = np.float32
    return [f(b) + f(r[pn.NFEAT]) * f(qn) + f(r[pn.NFEAT + 1]) * f(sn) + f(r[pn.NFEAT + 2]) * f(on)
            for b, r in zip(w["l1"]["bias"], w["l1"]["weight"])]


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


def program(name, defines=()):
    """A shader as Pearl builds it: the net's constants at MARKER, the steps that are on defined at OPTIONS."""
    src = (ASSETS / name).read_text().split("\n", 1)[1].replace(MARKER, CONSTS)
    src = src.replace(OPTIONS, OPTIONS + "".join(f"\n#define {d}" for d in defines))
    return ctx.program(vertex_shader=VS, fragment_shader="#version 410 core\n" + src)


P = {n: program(f"pearl_{n}.frag") for n in ("deblock", "mean", "net_features", "net_context", "net_heads", "mix",
                                              "cdef_stats", "cdef_dir", "smooth", "change", "detail", "carry", "grain_measure",
                                              "grain_detect", "upscale")}
# The detail and upscale passes with the deband's and the grain's code, as Pearl builds them while those are on
P["detail deband"] = program("pearl_detail.frag", ("PEARL_DEBAND",))
P["upscale grain"] = program("pearl_upscale.frag", ("PEARL_GRAIN",))


def texture(w, h, dtype, data=None, linear=False, components=4, internal_format=None):
    t = ctx.texture((w, h), components, data, dtype=dtype, internal_format=internal_format)
    t.repeat_x = t.repeat_y = False
    t.filter = (moderngl.LINEAR, moderngl.LINEAR) if linear else (moderngl.NEAREST, moderngl.NEAREST)
    return t


class Frame:
    """Pearl.Frame: one picture's inputs of the steps. motion: a field (cells, 2) of vectors per 8 x 8 stream px in the
    texture's orientation, scaled by motion_scale (None: none)."""

    def __init__(self, mean_qstep=0., qstep=0., tide=False, same=False, motion=None, motion_scale=(1., 1.),
                 cdef=ps.CDEF_STRENGTH, deband=ps.DEBAND_K, grain=ps.GRAIN_AMPLITUDE, qp_exp=ps.PEARL_QP_GATE_EXP):
        self.mean_qstep, self.qstep, self.tide, self.same = mean_qstep, qstep, tide, same
        self.motion, self.motion_scale = motion, motion_scale
        self.cdef, self.deband, self.grain, self.qp_exp = cdef, deband, grain, qp_exp


OFF = Frame()


class Pearl:
    """The app's passes (Pearl.render) for one stream size, with its history."""

    def __init__(self, w, h, ow, oh, device):
        sd, nd = ("f1", "f2") if device else ("f4", "f4")
        hw, hh = (w + 1) // 2, (h + 1) // 2
        self.w, self.h, self.ow, self.oh, self.hw, self.hh = w, h, ow, oh, hw, hh
        self.deblocked, self.smoothed = texture(w, h, sd, linear=True), texture(w, h, sd, linear=True)
        # The deblock mix: RGB10_A2 on an SDR device (GL_RGB10_A2)
        self.mixed = texture(w, h, "f1", linear=True, internal_format=0x8059) if device else texture(w, h, nd, linear=True)
        self.pictures = [texture(w, h, sd) for _ in range(2)]
        self.lumas = [texture(w, h, nd, components=1) for _ in range(2)]
        self.scratch, self.scratch_luma = texture(w, h, sd), texture(w, h, nd, components=1)
        self.codes = texture(-(-w // 8), -(-h // 8), "f1")
        self.cells = texture(2 * -(-w // 8), 2 * -(-h // 8), nd), texture(2 * -(-w // 8), 2 * -(-h // 8), nd, components=1)
        self.mw, self.mh = max(1, max(1, w // 2) // 2), max(1, max(1, h // 2) // 2)
        self.mean = texture(self.mw, self.mh, nd, linear=True, components=1)
        self.means = [texture(self.mw, self.mh, nd, linear=True, components=1) for _ in range(2)]
        self.change = texture(self.mw, self.mh, nd, linear=True, components=1)
        self.f = [texture(hw, hh, nd) for _ in range(2)]
        self.c = [texture(hw, hh, nd) for _ in range(2)]
        self.params, self.clarity = texture(hw, hh, nd, linear=True), texture(hw, hh, nd, linear=True)
        self.residual = texture(hw, hh, nd)
        self.measures, self.smear = texture(hw, hh, nd), texture(hw, hh, nd, linear=True, components=1)
        self.tile = texture(ps.GRAIN_TILE, ps.GRAIN_TILE, "f4", ps.grain_tile().numpy().astype(np.float32).tobytes(),
                            components=1)
        self.out = texture(ow, oh, "f4")
        fb = lambda *t: ctx.framebuffer(list(t))
        self.fbo = {"deblock": fb(self.deblocked), "mean": fb(self.mean), "means0": fb(self.means[0]),
                    "means1": fb(self.means[1]), "features": fb(*self.f), "context": fb(*self.c),
                    "heads": fb(self.params, self.clarity, self.residual), "mix": fb(self.mixed),
                    "cdef_stats": fb(*self.cells), "cdef_dir": fb(self.codes), "smooth": fb(self.smoothed), "change": fb(self.change),
                    "picture0": fb(self.pictures[0]), "picture1": fb(self.pictures[1]),
                    "pictureluma0": fb(self.pictures[0], self.lumas[0]), "pictureluma1": fb(self.pictures[1], self.lumas[1]),
                    "scratch": fb(self.scratch, self.scratch_luma), "grain_measure": fb(self.measures),
                    "grain_detect": fb(self.smear), "upscale": fb(self.out)}
        self.sd = sd
        self.last, self.history, self.history_luma, self.picture = 0, False, False, 0
        self.field = None

    def draw(self, target, prog, size, textures, **uniforms):
        self.fbo[target].use()
        ctx.viewport = (0, 0) + size
        prog = P[prog]
        for i, (sampler, t) in enumerate(textures.items()):
            t.use(i)
            if sampler in prog: prog[sampler].value = i
        for k, v in uniforms.items():
            if k not in prog: continue
            if k == "l1Bias": prog[k].write(np.array(v, np.float32).tobytes())
            else: prog[k].value = v
        ctx.vertex_array(prog, []).render(moderngl.TRIANGLE_STRIP, vertices=4)

    def passes(self, source, flipped, hdr, sharpness, bpp, fr=OFF):
        """Pearl.render's passes for this picture (a list of (name, call)); the history moves on as they are listed."""
        full, half, quarter = (self.w, self.h), (self.hw, self.hh), (self.mw, self.mh)
        nxt, last = 1 - self.last, self.last
        sigma = ps.sigma_q(fr.mean_qstep)
        scale = ps.qp_scale(fr.qstep, fr.mean_qstep, fr.qp_exp)
        cdef = ps.cdef_strength(fr.mean_qstep) * fr.cdef / ps.CDEF_STRENGTH
        still = self.history and sigma > 0 and ps.STILL_BLEND > 0
        carry = fr.tide and self.history and self.history_luma and sigma > 0 and (fr.same or fr.motion is not None)
        if fr.motion is not None:
            if self.field is not None: self.field.release()
            m = np.zeros(fr.motion.shape[:2] + (4,), np.float32)
            m[..., :2] = fr.motion
            self.field = texture(m.shape[1], m.shape[0], "f4", m.tobytes())
        out = [("deblock", lambda: self.draw("deblock", "deblock", full, {"source": source}, topRowLast=flipped,
                                             qpScale=scale)),
               ("deblock mean", lambda: self.draw(f"means{nxt}", "mean", quarter, {"picture": self.deblocked})),
               ("net features", lambda: self.draw("features", "net_features", half,
                                                  {"deblocked": self.deblocked, "mean": self.means[nxt]},
                                                  topRowLast=flipped, hdr=float(hdr),
                                                  l1Bias=l1_bias(WEIGHTS, bpp, self.ow, self.oh, self.h))),
               ("net context", lambda: self.draw("context", "net_context", half, {"layer0": self.f[0], "layer1": self.f[1]})),
               ("net heads", lambda: self.draw("heads", "net_heads", half, {"layer0": self.c[0], "layer1": self.c[1]})),
               ("mix", lambda: self.draw("mix", "mix", full, {"source": source, "deblocked": self.deblocked,
                                                              "parameters": self.params}, topRowLast=flipped))]
        if cdef > 0:
            blocks = (-(-self.w // 8), -(-self.h // 8))
            out += [("cdef cells", lambda: self.draw("cdef_stats", "cdef_stats", (2 * blocks[0], 2 * blocks[1]),
                                                     {"mixed": self.mixed}, topRowLast=flipped)),
                    ("cdef directions", lambda: self.draw("cdef_dir", "cdef_dir", blocks,
                                                          {"stats": self.cells[0], "crossTerm": self.cells[1]}))]
        out += [("smooth", lambda: self.draw("smooth", "smooth", full, {"mixed": self.mixed, "parameters": self.params,
                                                                       "cdef": self.codes},
                                             topRowLast=flipped, cdefStrength=cdef)),
                ("smooth mean", lambda: self.draw("mean", "mean", quarter, {"picture": self.smoothed}))]
        if still:
            out.append(("change", lambda: self.draw("change", "change", quarter,
                                                    {"now": self.means[nxt], "before": self.means[last]})))
        target = "scratch" if carry else (f"pictureluma{nxt}" if fr.tide else f"picture{nxt}")
        out.append(("detail", lambda: self.draw(target, "detail deband" if fr.deband > 0 else "detail", full, {
            "source": self.smoothed, "parameters": self.params, "clarity": self.clarity, "residual": self.residual,
            "mean": self.mean, "previous": self.pictures[last], "change": self.change},
            topRowLast=flipped, sharpness=float(sharpness), netStrength=1.0, qpScale=scale,
            debandThreshold=ps.deband_threshold(fr.mean_qstep, fr.deband), stillBlend=ps.STILL_BLEND if still else 0.,
            stillT=ps.STILL_T * sigma)))
        if carry:
            out.append(("carry", lambda: self.draw(f"pictureluma{nxt}", "carry", full, {
                "detailed": self.scratch, "lumaNow": self.scratch_luma, "lumaBefore": self.lumas[last],
                "motion": self.field if fr.motion is not None else self.scratch_luma},
                motionOn=0 if fr.same or fr.motion is None else 1, motionScale=fr.motion_scale,
                carryWeight=ps.CARRY_WEIGHT, carryT=ps.CARRY_AGREE * sigma)))
        if fr.grain > 0:
            out += [("grain measure", lambda: self.draw("grain_measure", "grain_measure", half,
                                                        {"picture": self.pictures[nxt]})),
                    ("grain detect", lambda: self.draw("grain_detect", "grain_detect", half, {"measures": self.measures},
                                                       grainQ=ps.grain_q(fr.mean_qstep)))]
        picture = self.picture
        out.append(("upscale", lambda: self.draw("upscale", "upscale grain" if fr.grain > 0 else "upscale", (self.ow, self.oh), {
            "source": self.pictures[nxt], "grainTile": self.tile, "smear": self.smear},
            scale=(self.w / self.ow, self.h / self.oh), grainAmplitude=float(fr.grain),
            grainOffset=ps.grain_offset(picture))))

        def advance():
            self.last, self.history, self.history_luma = nxt, True, fr.tide
            self.picture += 1
        out.append(("", advance))
        return out

    def run(self, img, hdr, sharpness, bpp, flipped=False, fr=OFF):
        """img: HxWx3 float 0..1, top row first. Returns the stream-size result and the output, top row first."""
        h, w = img.shape[:2]
        rows = img[::-1] if flipped else img
        data = np.dstack([rows, np.ones((h, w))]).astype(np.float32)
        src = texture(w, h, self.sd, (np.round(data * 255).astype(np.uint8) if self.sd == "f1" else data).tobytes())
        for _, p in self.passes(src, int(flipped), hdr, sharpness, bpp, fr): p()
        kinds = {"f1": np.uint8, "f2": np.float16, "f4": np.float32}
        read = lambda t, ww, hh: np.frombuffer(t.read(), kinds[t.dtype]).reshape(hh, ww, 4)[..., :3]
        det = read(self.pictures[self.last], w, h).astype(np.float32) / (255 if self.sd == "f1" else 1)
        out = read(self.out, self.ow, self.oh).astype(np.float32)
        src.release()
        return (det[::-1], out[::-1]) if flipped else (det, out)


@torch.no_grad()
def torch_run(net, img, hdr, sharpness, ow, oh, bpp):
    x0 = torch.tensor(np.ascontiguousarray(img), dtype=torch.float32).permute(2, 0, 1)[None]
    h, w = img.shape[:2]
    xdb = pn.deblock(x0)
    P_ = pn.params_from(net(pn.features(xdb, torch.tensor([bool(hdr)]), torch.tensor([bpp]), torch.tensor([oh / h]),
                                       torch.tensor([float(oh)]))),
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


def check_steps():
    """The steps over three pictures in a row (a picture; the same with its right half moved 3 px right, which the
    motion field says; a refinement of that one, Tide's same picture): GLSL against pearlsteps.frame."""
    net = torch_net(WEIGHTS)
    w, h, ow, oh = 256, 144, 384, 216
    a = synthetic(w, h)
    b = a.copy()
    b[:, w // 2:] = np.roll(a, 3, axis=1)[:, w // 2:]
    rng = np.random.default_rng(7)
    c = np.clip(np.round((b + rng.normal(0, 1 / 255, b.shape)) * 255) / 255, 0, 1).astype(np.float32)
    cells = np.zeros((h // 8, w // 8, 2), np.float32)
    cells[:, w // 16:, 0] = -3  # the right half's content was 3 px to the left
    vec = torch.tensor(np.repeat(np.repeat(cells, 8, 0), 8, 1)).permute(2, 0, 1)[None]
    cases = [("SDR", False, 0.0, {}), ("HDR S100", True, 1.0, {}),
             ("SDR deband 3, grain 2/255, QP gate 1", False, 0.0, {"deband": 3., "grain": 2 / 255, "qp_exp": 1.})]
    for name, hdr, sharp, extra in cases:
        for device in (False, True):
            for flipped in (False, True):
                if extra.get("grain") and flipped: continue  # the grain's tile is laid in texture rows
                pearl, hist = Pearl(w, h, ow, oh, device), ps.History()
                worst = []
                for k, (img, qstep) in enumerate(((a, 20.), (b, 28.), (c, 14.))):
                    motion = cells[::-1] * np.array([1, -1], np.float32) if flipped else cells
                    fr = Frame(20., qstep, tide=True, same=k == 2, motion=motion if k == 1 else None,
                               deband=extra.get("deband", ps.DEBAND_K), grain=extra.get("grain", ps.GRAIN_AMPLITUDE),
                               qp_exp=extra.get("qp_exp", ps.PEARL_QP_GATE_EXP))
                    det, out = pearl.run(img, hdr, sharp, 0.16, flipped, fr)
                    x0 = torch.tensor(np.ascontiguousarray(img)).permute(2, 0, 1)[None]
                    with torch.no_grad():
                        to, td = ps.frame(net, x0, hdr, oh, ow, 0.16, 20., hist,
                                          vectors=(vec if k == 1 else torch.zeros_like(vec)) if k else None, qstep=qstep,
                                          sharpness=sharp, deband_k=fr.deband, grain_amp=fr.grain, qp_exp=fr.qp_exp,
                                          picture=k)
                    td, to = td[0].permute(1, 2, 0).numpy(), to[0].permute(1, 2, 0).numpy()
                    worst.append((np.abs(det - td).max() * 255, np.abs(det - td).mean() * 255, np.abs(out - to).max() * 255))
                print(f"steps {name} {'device' if device else 'float'}{' upside down' if flipped else ''}: per picture "
                      + "; ".join(f"detailed max {m:.3f} mean {e:.4f}, output max {o:.3f} cv" for m, e, o in worst))


def timing(picture=None):
    """Each pass's GPU time and the frame's, the median of 200 frames, with every step on (a stream at QP 28 with Tide:
    the same picture again, so the still blend and the carry run): on random pixels (the worst case for the CDEF, every
    block an edge), or on a stream frame (an RGB PNG, scaled to each stream size)."""
    rng = np.random.default_rng(1)
    for (w, h), (ow, oh) in (((1920, 1080), (2752, 1548)), ((1920, 1080), (3840, 2160)), ((1280, 720), (1920, 1080))):
        p = Pearl(w, h, ow, oh, True)
        if picture:
            from PIL import Image
            img = np.asarray(Image.open(picture).convert("RGB").resize((w, h), Image.BICUBIC), np.float32) / 255
        else:
            img = rng.random((h, w, 3)).astype(np.float32)
        src = texture(w, h, "f1", np.round(np.dstack([img, np.ones((h, w))]) * 255).astype(np.uint8).tobytes())
        fr = Frame(16., 16., tide=True, same=True)
        p.run(img, False, 0.0, 0.16, fr=fr)  # a history for the still blend and the carry
        names_passes = p.passes(src, 0, False, 0.0, 0.16, fr)
        passes = [f for n, f in names_passes if n]
        q = ctx.query(time=True)

        def median(fs, n=200):
            ts = []
            for i in range(n + 20):
                with q:
                    for f in fs: f()
                if i >= 20: ts.append(q.elapsed / 1e6)
            return float(np.median(ts))
        names = [n for n, f in names_passes if n]
        each = ", ".join(f"{n} {median([f]):.3f}" for n, f in zip(names, passes))
        print(f"{w}x{h} -> {ow}x{oh}: all {median(passes):.3f} ms; {each}")


if __name__ == "__main__":
    if "--time" in sys.argv:
        rest = sys.argv[sys.argv.index("--time") + 1:]
        timing(rest[0] if rest else None)
    elif "--steps" in sys.argv: check_steps()
    else:
        check()
        check_steps()
