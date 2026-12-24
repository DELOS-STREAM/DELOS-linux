# Architecture overview: a scalable neural video pipeline (VSR + VFI)

> **Origin:** an independent analysis written by Gemini at the owner's request (2026-12-07), translated from Czech.
> It is input for Fable and the lead to weigh when DELOS Tide and DELOS Pearl are redesigned; nothing here is decided or
> verified by DELOS. Numbers and licences are Gemini's claims and must be checked before use.

---

## 1. Executive summary and the key finding

The goal is a scalable neural video pipeline for **super-resolution (upscaling, VSR)** and **frame generation (frame
interpolation, VFI)** that runs in real time from mobile chips (**Qualcomm Snapdragon / Hexagon NPU, Android
handhelds, iPad Pro / Apple Silicon ANE + GPU**) up to **PC GPUs (NVIDIA TensorRT, AMD/Intel Vulkan)**.

### Key input assumption
* **We already have our own algorithm** that extracts **motion vectors (MV)** and **optical flow (OF)** from the video
  stream in real time.
* The neural networks therefore **must not** contain their own heavy motion-estimation blocks (such as `SPyNet` in
  BasicVSR++ or `IFNet` in RIFE).

### Main architectural finding
No single public model under MIT/GPL-3.0 meets every requirement today without changes (unified STVSR models estimate
motion themselves and often need the proprietary CUDA `DCNv2`; the Arm Neural Graphics SDK supports only Vulkan and has
proprietary weights).

The most effective path is to **split the pipeline into GPU prealignment (warping with our external MV/OF) and purely
convolutional NPU/GPU reconstruction heads**:
1. **VSR branch (upscaling):** a causally distilled **BasicVSR++ / `vsr-lite`** (a one-directional recurrent student with
   QAT).
2. **VFI branch (frame generation):** a purely convolutional U-Net in the style of **ANVIL-S / ANVIL-M** (for mobile NPUs)
   or the refinement/fusion decoder of **Practical-RIFE** (for GPUs).

---

## 2. Critical hardware rules (mobile NPU vs. GPU)

1. **No `grid_sample` / warping inside an INT8 NPU graph:** mobile NPUs (Qualcomm Hexagon HTP, MediaTek) do not reach
   real time in FP16 even at 360p, and quantised to **W8A8 INT8**, iterative flow and spatial sampling (`grid_sample`)
   collapse both quality and frame rate.
2. **External GPU prealignment (Vulkan / Metal):**
   * Smoothing and densifying our MV/OF (median and Gaussian filter on CPU/GPU, ~2.9 ms) plus the sub-pixel warp run
     **outside the NPU** in a light GPU compute shader (Vulkan on Android/PC, Metal on iPad Pro, ~3.7 ms).
   * The NPU receives **prealigned frames** (for VFI) and a **prealigned recurrent hidden state** $h_{t-1}$ from the
     previous frame (for VSR).
3. **Purely convolutional NPU backbone:** networks on the NPU should consist only of `Conv 3×3 + ReLU` and
   `PixelShuffle`, to get a 3–5× speed-up when quantised to **W8A8 INT8** (with QAT, quantisation-aware training).
4. **Scene cuts and resolution changes:** on a scene change or a dynamic change of the stream resolution, reset the VSR
   recurrent hidden state, and let VFI fall back safely to repeating the frame.

---

## 3. Recommended hybrid pipeline (CPU + GPU shader + NPU/GPU)

```text
[Video stream]
      │
      ▼
┌──────────────────────────────────────────────────────────┐
│ 1. OUR ALGORITHM (CPU / hardware decoder)                │
│    MV and dense optical flow extraction (~2.9 ms)        │
└───────────────────────────┬──────────────────────────────┘
                            │
                            ▼
┌──────────────────────────────────────────────────────────┐
│ 2. GPU COMPUTE SHADER (Vulkan / Metal, FP16, ~3.7 ms)    │
│    External prealignment:                                │
│    • sub-pixel warp of neighbouring frames (for VFI)     │
│    • sub-pixel warp of the hidden state h_{t-1} (VSR)    │
└─────────────┬─────────────────────────────┬──────────────┘
              │                             │
              ▼                             ▼
┌───────────────────────────┐ ┌────────────────────────────┐
│ 3A. VFI BRANCH            │ │ 3B. VSR BRANCH (upscaling) │
│ • NPU INT8: ANVIL U-Net   │ │ • NPU INT8 / GPU:          │
│   (Conv 3×3 + ReLU)       │ │   causal BasicVSR++        │
│   12.8–16.7 ms (1080p)    │ │   (vsr-lite, 1.9M params)  │
│ • GPU: Practical-RIFE     │ │   21.4 ms (270p → 1080p)   │
│   decoder (MIT)           │ │   30.71 dB PSNR            │
└───────────────────────────┘ └────────────────────────────┘
```

---

## 4. Candidate models and architectures

| Model / project | Task | Licence | Use of external MV/OF | Scalability and speed | Main limits |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **BasicVSR++ + `vsr-mobile` (`vsr-lite`)** *(recommended)* | VSR (upscaling) | Apache-2.0 (BasicVSR++); `vsr-mobile` not verified | **High (code change):** remove the internal `SPyNet` / flow head and inject external OF/MV or a prealigned hidden state | **Wide:** ONNX → Qualcomm QNN (INT8), Core ML (iOS/iPad), TensorRT INT8. **21.4 ms** (270p → 1080p) on SD 8 Gen 3, 30.71 dB PSNR | The original BasicVSR++ is bidirectional (high latency); a stream needs causal distillation (1.9M params) with QAT |
| **ANVIL (`ANVIL-S` / `ANVIL-M`)** *(recommended)* | VFI (frame generation) | Not verified (`NihilDigit/anvil`) | **Native:** designed for external MV from a stream, with prealignment outside the NPU (CPU densification + Vulkan shader) | **Excellent on mobile NPUs:** a plain `Conv 3×3 + ReLU` U-Net (W8A8 INT8). **12.8 ms** (ANVIL-S) / **16.7 ms** (ANVIL-M) at 1080p on Hexagon V75 | No upscaling; for the iPad Pro it needs its own port to Core ML and a Metal compute shader |
| **Practical-RIFE (`IFNet`) / `rife-ncnn-vulkan`** *(recommended)* | VFI (frame generation) | **MIT** (verified by Gemini) | **Medium:** bypass the flow estimation in `IFNet` and feed external OF into the warp and the refinement/fusion decoder | **Excellent on GPUs:** PC, Vulkan/`ncnn`, Apple Silicon MPS; any time step and `--scale=0.5` | Unsuitable for mobile NPUs (FP16 over 33.3 ms even at 360p; INT8 collapses quality and speed) |
| **SAFA (WACV 2024)** | Unified STVSR | Not verified (`WACV2024-SAFA`) | **Medium:** the recurrent `SAFE` blocks must take external OF instead of their own estimate | **Architecturally scalable:** 3 shared branches (`1×`, `1/2×`, `1/4×`), 1/3 of TMNet's FLOPs, +0.5 dB PSNR on Adobe240 | No ready QNN/Core ML exports; warping must leave the INT8 NPU graph |
| **Arm Neural Graphics SDK (`NSS` + `NFRU`)** | Modular VSR + VFI | SDK **MIT**; VGF models under the Arm AI Community licence v1.0 | **Partial:** takes external MV and a depth map, but `NFRU` computes optical flow internally | **Vulkan only** (Windows, Linux, Android AArch64); 2× NSS + NFRU renders only 1/8 of the pixels | No Apple Metal or DirectX (not on the iPad Pro); proprietary weights licence |
| **Zooming-Slow-Mo** | Unified STVSR | **GPL-3.0** | **Low:** deformable convolutions (`DCNv2`) instead of explicit optical flow | PC with an NVIDIA GPU only (CUDA) | Hard dependency on CUDA and `DCNv2` blocks Snapdragon, iPad Pro and AMD/Intel GPUs |
| **Mob-FGSR (SIGGRAPH 2024, reference)** | Analytic VFI + 2× VSR | Not verified (academic code) | **Native** use of external MV and a depth map (no optical flow) | Very fast on Snapdragon 8 Gen 3 (**2.3 ms** at 1080p FG+SR, over 110 FPS) | Not a neural model (analytic motion splatting + LUT warping); needs a depth map |

---

## 5. Runtime mapping across hardware

### Android / handhelds (Qualcomm Snapdragon / Hexagon NPU)
* **Runtime:** Qualcomm QNN (HTP NPU) + Vulkan compute.
* **Warping:** an external Vulkan compute shader before the NPU (avoid `grid_sample` in QNN).
* **NPU precision:** W8A8 INT8 (QAT for VSR as in `vsr-lite`, plain `Conv 3×3 + ReLU` for VFI as in ANVIL).
* **Fallback:** Vulkan / `ncnn` on the Adreno GPU for models the HTP cannot run.

### iPad Pro (Apple Silicon M series: ANE + GPU)
* **Runtime:** Core ML + Metal compute.
* **Warping:** a Metal compute shader (or an FP16 warp layer directly on the Apple GPU).
* **ANE precision:** FP16 or mixed INT8/FP16 through Core ML (shown in the `vsr-mobile` iOS SwiftUI demo).
* **Note:** the Arm Neural Graphics SDK cannot be used here (no Metal API).

### PC desktop / notebook (NVIDIA / AMD / Intel)
* **Runtime:** TensorRT / ONNX Runtime / Vulkan compute.
* **Warping:** a native FP16 GPU warp (in TensorRT for example through a custom CUDA plugin as in `vsr-mobile`).
* **GPU precision:** FP16, or INT8 with the warp kept in FP16; a wider channel profile is possible.
* **Multi-vendor:** Vulkan compute (`ncnn` / own GLSL/HLSL shaders) for AMD and Intel GPUs.

---

## 6. Instructions for Claude (from Gemini)

> When working on this (PyTorch modules, ONNX exports, quantisation scripts, Vulkan/Metal compute shaders):
> 1. **Keep warping strictly apart from the network:** never put `torch.nn.functional.grid_sample` into a subgraph meant
>    for a mobile NPU export (QNN/Core ML). The network's inputs are prealigned tensors (`warped_frame`,
>    `warped_hidden_state`) and possibly an occlusion/motion-reliability mask.
> 2. **Respect INT8 NPU operator support:** for mobile branches use standard `Conv2d` ($3\times 3$, $1\times 1$),
>    `ReLU` / `LeakyReLU`, `PixelShuffle` and element-wise add/multiply. Avoid `DCNv2`, dynamic tensor shapes and
>    unsupported interpolation inside the NPU graph.
> 3. **Scale by channel width (channel multiplier):** make models parameterisable (for example
>    `base_channels = 24 / 32 / 48 / 64`) so one architecture covers *Mobile Lite* (Snapdragon), *Tablet Balanced*
>    (iPad Pro) and *PC Quality* (desktop GPU).
> 4. **Causality and state:** the VSR module must be strictly causal (only the previous hidden state $h_{t-1}$ and the
>    current frame $I_t$), with an explicit `reset_state` input for scene cuts.

---

## Addendum: notes from GPT (owner, 2026-12-07)

### Network inputs: a standard interface

| Input | Format | Purpose |
|---|---|---|
| Frame A | RGB | The earlier frame |
| Frame B | RGB | The next frame |
| Forward flow | 2 channels | Motion A → B |
| Backward flow | 2 channels | Motion B → A |
| Motion vectors | 2 channels | Further motion information |
| Confidence | 1 channel | Reliability of the motion |
| Occlusion mask | 1 channel | Covered and newly uncovered areas |

Keep motion vectors and optical flow as separate inputs: they carry different information and the network can learn how
they relate. Also important:
- one coordinate system for the flow;
- defined units (pixels or normalised coordinates);
- flow scaled correctly when the resolution changes;
- the direction of motion preserved;
- occlusions and areas without a valid motion vector handled explicitly.

This matters most when moving between 720p, 1080p and 4K.

### Multi-platform deployment

Do not build a separate network per platform: one model family with several optimised variants.

| Platform | Recommended backend |
|---|---|
| Android Snapdragon | Qualcomm QNN / AI Engine Direct |
| Android, other SoCs | ONNX Runtime / NNAPI where supported |
| iPad Pro | Core ML / Metal |
| Apple Silicon (Mac) | Core ML / Metal |
| Windows NVIDIA | TensorRT |
| Windows AMD | DirectML |
| Linux NVIDIA | TensorRT / CUDA |
| Universal fallback | ONNX Runtime |

## Addendum: MediaTek (lead, 2026-12-07, not verified)

Expected to work, **not verified** (no MediaTek test device):
- Our own GLES/Vulkan shaders (Pearl, Tide's warp and synthesis, the planned motion core) run on Mali/Immortalis GPUs.
- Tide's driver motion-estimation path is Qualcomm-only; MediaTek uses our own estimator.
- Neural models: MediaTek NeuroPilot or LiteRT (TensorFlow Lite) with its delegate on the APU; Vulkan/OpenCL on the GPU as
  the fallback. Not NNAPI (deprecated since Android 15).
