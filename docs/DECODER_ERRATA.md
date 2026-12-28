# MediaCodec decoder errata

The numbered notes are inherited from [Moonlight Android](https://github.com/moonlight-stream/moonlight-android) and kept unchanged: notes
of the Moonlight authors on hardware decoders of older devices, which explain the workarounds in
`MediaCodecHelper.java` and `MediaCodecDecoderRenderer.java`. DELOS has not re-tested any of them. What DELOS itself found and does about
it is under [What DELOS offers](#what-delos-offers).

This file serves to document some of the decoder errata when using MediaCodec hardware decoders on certain devices.

1. num_ref_frames is set to 16 by NVENC which causes decoders to allocate 16+ buffers. This can cause an error or lag on some devices.
	- Affected decoders: TI OMAP4 crashes, Allwinner A20, MT8176 lags (HEVC not affected)
	
2. Some H.264 decoders have a huge per-frame latency with the unmodified SPS sent from NVENC. Setting max_dec_frame_buffering=1 fixes this latency issue.
	- Affected decoders: NVIDIA Tegra 3 and 4, Broadcom VideoCore IV

3. Some decoders strictly require that you pass BUFFER_FLAG_CODEC_CONFIG and crash upon the IDR frame if you don't
	- Affected decoders: TI OMAP4

4. Some decoders require num_ref_frames=1 and max_dec_frame_buffering=1 to avoid crashing on SPS on first I-frame
	- Affected decoders: Qualcomm in GS3 on 4.3+, Exynos 4 at 1080p only

5. Some decoders will hang or crash if max_dec_frame_buffering is not present and level_idc is >= 50
	- Affected decoders: MediaTek decoder in Fire HD 6/7 (2014)
	
6. Some decoders will hang if max_dec_frame_buffering IS present
	- Affected decoders: Exynos 5 in Galaxy Note 10.1 (2014)

7. Some decoders will not enter low latency mode if adaptive playback is enabled
	- Affected decoders: Intel decoder in Nexus Player

8. Some decoders will not enter low latency mode if the profile isn't baseline in the first SPS because B-frames may be present.
	- Affected decoders: Intel decoder in Nexus Player (prior to Android 6.0)

9. Some decoders will not enter low latency mode if the profile isn't constrained high profile because B-frames may be present.
	- Affected decoders: Intel decoder in Nexus Player (after Android 6.0)

10. Some decoders actually suffer increased latency when max_dec_frame_buffering=1
	- Affected decoders: MediaTek decoder in Fire TV 2015

11. Attempting to use reference picture invalidation at 1080p causes the decoder to crash on low-end Snapdragon SoCs. 720p is unaffected.
	- Affected decoders: Snapdragon 200, 410, 415, 430, 435, 616

12. Enabling adaptive playback causes H.265 1080p and 4K playback to fail on some MediaTek SoCs.
	- Affected decoders: MT5832 in Sony BRAVIA 4K GB (BRAVIA_ATV2) and MT5890 in Phillips 55PUS6501

13. Some HEVC decoders hang when receiving a stream with 16 reference frames
	- Affected decoders: Amlogic S905Z in Fire TV 3

14. Some HEVC decoders lag when receiving a stream with 16 reference frames
	- Affected decoders: Tegra X1 in Pixel C (but NOT in SHIELD TV darcy)

15. Some devices that support Android 11's FEATURE_LowLatency don't support it on their first compatible H.264/HEVC decoder. It is important to examine *all* decoders for FEATURE_LowLatency before deciding on one.
    - Affected devices: Pixel 4 (c2.qti.avc.decoder.low_latency vs c2.qti.avc.decoder) and Galaxy S21 Exynos (OMX.Exynos.avc.dec [FEATURE_LowLatency] vs C2.Exynos.avc.decoder [no FEATURE_LowLatency])

16. Some decoder have magic undocumented MediaFormat options to enable low latency prior to the introduction of KEY_LOW_LATENCY in Android 11. See MediaCodecHelper.java for info.
    - Affected devices: MediaTek, Amlogic, Amazon, Qualcomm, Exynos, Huawei

17. Fire TV 3's Amlogic HEVC decoder doesn't produce any output frames without setting the magic "vdec-lowlatency" MediaFormat option
    - Affected devices: Fire TV 3

## What DELOS offers

`DecoderLimits` (`shell/settings/DecoderLimits.kt`) is the one source for the video modes Settings offers and a stream starts in
(DELOS-android#340). A mode is a codec, 8 or 10 bits, a size and a frame rate.

### The case behind it

MediaTek MT9689 (TCL Smart TV Pro, Google TV, Android 14, 32-bit): `c2.mtk.av1.decoder` takes 3840 × 2160 at 120 fps with HDR in
`configure()` and refuses it in `start()` with `NO_MEMORY`; the driver logs "resolution/framerate exceeds capability" and "Device or
resource busy". Every low-latency format fails the same way. Its performance point at 3840 × 2160 is 60 fps.

### The rule

| Outcome | When | Settings | Start of a stream |
|---|---|---|---|
| Works | A performance point holds the mode, or a trial or a stream started it (or a larger one) and the maker's measured frame rate is not below it | Offered | As asked |
| Cannot | A trial or a stream start was refused (this mode or a smaller one), the device has no such decoder or HDR10 profile, or it is H.264 above 4096 pixels | Left out | The closest mode that works |
| Unknown | Anything else: not tried yet, or it started but the maker measured less | Offered | As asked; the start steps down if the decoder refuses |

- **A decoder's own figures only prove that a mode works.** Makers report less than their chips do, so a missing performance point never
  hides a mode; it makes the mode worth a trial.
- **A start is no proof of speed.** No frame is decoded in a trial. `getAchievableFrameRatesFor` (what the maker measured) can only keep a
  mode Unknown. The device benchmark (`GpuFit`) measures the graphics chip for DELOS Pearl and DELOS Tide, not the decoder, and never runs on a TV,
  so it has no result to use here.
- **A refusal may be a shortage**, for example while a TV's HDMI input holds a decoder. The same error is reported for both. After a refused
  trial the same decoder has to take 1280 × 720 at 60 fps, else nothing is kept. A refusal in a stream is kept only once a lower mode
  ran. Where the mode started before or is reported, one refusal is not enough; two are.
- **No refusal is for ever:** it is tried again after 10 minutes, then after a day, then every 7 days. One successful start clears it.

### Trials

`DecoderTrials` creates, configures (`StreamMediaFormat` and the low-latency options, in the stream's order), starts and releases the decoder, on a
background thread and one at a time, never while a stream (`GpuBenchmarkGate`) or a trailer (`TrailerDecoders`) runs. Tried are only modes
the decoder does not report; without any performance points only those above 1080p at 60 fps. The shell tries the current
profile's and the consoles' mode 4 seconds after its start; Settings, a game's settings and the PlayStation settings try the frame
rates at the chosen resolution and the resolutions at 30 fps, 24 trials at most.

Results are kept in `delos_decoder_limits` per decoder name and mode. Another system build (`Build.FINGERPRINT`) or `DecoderLimits.REVISION` forgets
them all; raise the revision when the configured format changes. A trial that takes the app down counts as refused at the next start.

### The start of a stream

`DecoderFallback` changes the stream's own configuration, never the saved profile. The order is: another codec, a lower frame rate (120, 60),
a lower resolution of the same shape (2160, 1440, 1080, 720 lines). HDR is kept as long as any mode with it is left. 30 fps comes after all of
these. A toast names the mode used. Automatic uses HEVC, then H.264 (not with HDR), and AV1 only when neither works.

If the decoder refuses all the same, the start goes on once more in a lower mode, preferring a proven one of the same size: a PC resumes the app
with the new mode in a new session (`NvConnection.startOnce`), a PlayStation gets a new session (`PsConnection.startAgain`). After three
such steps the start fails as before.

An XBOX (off in releases) sends H.264 alone, so only the frame rate and the size can go down. It changes its size inside a session, so the session stays
(`XboxConnection.refused`): it is asked for the lower mode, and `XboxVideo` lets go every larger picture until one that fits comes, for 10 seconds
at most. The console begins with its own size before it takes the one asked for, so a refusal of a picture larger than that size is not
counted. "Automatic" is judged as 2560 × 1440, the most a console sends by itself.
