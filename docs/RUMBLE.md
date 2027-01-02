# Rumble feel and the rumble laboratory

## Purpose

Rumble sent by the host is translated so that the small vibration motor of a handheld can reproduce it. This
document specifies the Rumble feel setting and its presets, the translation parameters, what ends a rumble, the
rumble diagnostics and the rumble laboratory of the Debug info screen.

## Scope

| Covered here | Specified elsewhere |
|---|---|
| The Rumble feel row, the presets, the translator and playback | A vibration that never stops while the gyro is on: [CONTROLLER_STATE.md](CONTROLLER_STATE.md) |
| What ends a rumble, the `RumblePlayback` diagnostic lines | The Settings screen: [SETTINGS.md](SETTINGS.md) |
| The laboratory in Debug info | |

A vibration that never stops while the gyro is on is not caused by the translator or by Delos: the host's emulated
DualSense does not forward the stop. Select a DualShock 4 profile on the host until the host is fixed
([CONTROLLER_STATE.md](CONTROLLER_STATE.md) has the evidence, the upstream reports and the `ControllerSend` /
`MotionSend` diagnostics).

## Rumble feel (Settings)

**Settings → Controls → Rumble** (next to *Enable Rumble*) has a **Rumble feel** row with four choices.
On Android it is shown only where the other vibration settings are (not on a device without a vibration motor); DELOS for
Linux shows it once SDL reads the controllers, whose motors play it (`DesktopControllers.rumble`). It is
dimmed while *Enable Rumble* is off. It applies from the next stream, is profile-scoped like the rumble
keys and has **no per-app override** (the other rumble settings have none either).

| Choice | What it does | Parameters |
| --- | --- | --- |
| Original | The game's rumble exactly as it sends it (translator off) | gain 1.0, curve 1.0, floor 0, kick 0 ms, low/high 0.80 / 0.33 |
| Soft | A weaker, rounded rumble | gain 0.7, curve 1.3, floor 0, kick 0 ms, low/high 0.80 / 0.33 |
| Kick-start | A strong short kick at the start of each rumble, then the normal level | gain 1.0, curve 1.0, floor 0, kick 100 ms, low/high 0.80 / 0.33 |
| Pulsing | A slow pulsed rumble that feels deeper | gain 1.0, curve 0.8, floor 50, no kick, low/high 1.00 / 0.35, pulse 20 ms on / 20 ms off |

The row has no value of its own: it shows `RumblePreferences.feelValue` of the saved rumble keys and writes
through `RumblePreferences.applyPreset`, so it always agrees with the laboratory and the stream menu. It
shows **Custom** (not selectable) after an Advanced edit in the laboratory, or when a profile was saved under a
preset that no longer exists; picking a choice replaces it. The stored identities are the enum names of
`RumblePresets` (`ORIGINAL`, `GENTLE`, `KICK_ONLY`, `PULSE_25`) and must not be renamed.

## Rumble laboratory

In a debug build open **Settings → About → Debug info**, then scroll to **Rumble laboratory**.
Use up/down to focus a preset and A to select it; B returns. Touch works through the
same setting rows. Selection saves all parameters, marks the active row, and immediately
plays the same short **Test** sample: a 60 ms tap, 1 second of steady 50% input, a ramp,
and an explosion decay (about 2.8 seconds including pauses). **Replay Test sample** repeats
it without changing the selection. The laboratory lists the same four presets as Settings.

The translator is **off by default**. Off plays the game's rumble with the Original mapping (the values the legacy code
computed, kept bit for bit by the tests); lab patterns use the Original mapping. Turning it on applies the saved tuning to Android
single/dual/quad vibrator paths on the next stream. USB-driver and Shield-specific rumble
remain unchanged. This device's motor plays player 1's rumble for the touch
controls (DELOS Geranos, Game vibration) and in place of a gamepad that cannot rumble; Device rumble strength scales it
before translation. This is a user-profile setting, not automatic device detection or
a per-app override. It also affects external pads using those Android paths when enabled.

## Rumble feel in Settings and in the stream

**Settings:** Controls > Rumble > **Rumble feel** (see [SETTINGS.md](SETTINGS.md)).

The touch controls list the same row among their own, in Settings and in the stream menu ([gui/GERANOS.md](gui/GERANOS.md)).

**Stream menu:** open the stream menu (**More** tile) and choose **Rumble feel**; the row sits after
**Touch sensitivity** and shows the active name; it is not the last row of More. Brightness on PC or the
PlayStation controls and gyro rows follow it. The page lists the same four presets (Original, Soft,
Kick-start, Pulsing). A preset the hardware cannot run is marked **Problem** with the reason in the help line and does
nothing; if the active preset's technique fails during the stream the row shows **Problem** too, with the reason.
A on a preset applies and saves it exactly like the laboratory (same `RumblePreferences.applyPreset`), marks it
**Active**, plays no sample and leaves the menu open so presets can be tried back to back. B returns to More.
`ControllerHandler` follows `PreferenceConfiguration.rumbleTranslatorEnabled`/`rumbleProfile` at every rumble
event, so the new preset is used from the next rumble the game sends (the previous output is canceled
when the preset changes; a rumble the game keeps holding stays silent until its next update).

The Debug laboratory (debug builds: Settings > About > Debug info) stays as a developer tool for tuning the parameters.

## Presets

The four presets are the ones chosen on the Odin out of eighteen comparison candidates; their values are unchanged
(see the table above). **Original** disables the translator and restores the original parameter values; the others
enable it. **Current preset** and the **Active** marker identify the selection.

The Odin 2 Portal Max has **one** vibrator with amplitude control but no frequency control, so the amplitude presets
all share the same high buzz. **Pulsing** changes the *technique*: a repeating on/off amplitude waveform
(`VibrationEffect.createWaveform`, repeating from index 0) whose on and off durations are part of the profile
(`pulseOnMs`, `pulseOffMs`; saved as `pref_rumble_pulse_on_ms`/`pref_rumble_pulse_off_ms`). The on phase plays the translated
amplitude (never below the floor), the off phase amplitude 0; the waveform is replaced when the amplitude changes (also at the end
of a start kick) and canceled at zero. It applies to the single-vibrator path (the Odin); dual/quad vibrators keep the
amplitude path and record that as a problem.

**Removed presets:** Stronger, Always felt, Deep rumble, Sharp impacts, Smooth deep, Max immersion, Everything felt and
the pulse variants (kick, 20/15/60/40 Hz, gentle, heavy) were not chosen and are gone. A profile saved under one of them
loads with its saved values and shows as **Custom**. The PULSE technique stays (Pulsing needs it); a profile saved by an
earlier build under `PULSE_40`/`PULSE_60` without on/off keys keeps its timings (13/12, 8/8).

**Removed techniques:** the Thud burst and Low-tick burst presets (compositions of 12 `PRIMITIVE_THUD`/`PRIMITIVE_LOW_TICK`) were
tried on the Odin and did nothing the user could feel, so the code, the primitive capability probe and the presets are gone.
Profiles saved under those names load as the plain amplitude path and show as Custom; `HAPTIC_WAVE` and unknown names load the same
way.

**Removed technique:** a haptic audio channel (`AudioTrack` with `CHANNEL_OUT_HAPTIC_A`, the old Deep wave 40/60/80 Hz presets) was
tried and removed because it cannot work here: on the Odin (Android 13, API 33) `AudioTrack` rejects haptic channel masks for apps
("Channel configuration features unsupported channels"), so those presets silently played the plain amplitude path.

**Problems are never silent:** if a technique cannot run (no amplitude control, dual/quad vibrators, an
exception from the vibrator service), the plain amplitude path is used for that output **and** the reason is recorded
(`RumblePlayback.getProblem`). The lab's **Device haptic capabilities** block shows it in **Last problem** (plus vibrator count
and amplitude control), the preset row says `Problem: <reason>` in its help text and the stream menu's preset row says
**Problem** with `Problem: <reason>` in its help line. Presets the device cannot run at all (checked from the capability block) are listed
as **Problem** and cannot be selected.

The names describe the intent, not a guarantee: a floor of 50 is well below the
previously observed Odin interface-haptic threshold of about 220/255. Low/high weights change the host-motor mix on a single vibrator;
they do not change the physical frequency of the motor or promise PXPlay equivalence.

## What ends a rumble

The host sends a rumble packet only when the game changes the motors and never repeats it, and the client keeps no clock that
ends a rumble of its own. On the device a host value plays like this:

- **Amplitude path** (every feel but Pulsing, and the fallback of a feel that cannot run): each host value is a one-shot of
  **60 s** at the translated amplitude; the next host value replaces it. A translated amplitude of 0 (a host zero, or a value
  below one amplitude step) cancels instead.
- **Pulse path** (Pulsing) and the PWM path of a vibrator without amplitude control: a waveform that **repeats until it is
  canceled**.
- Besides the next host value only `RumblePlayback.stop` (the stream ends, the feel is switched live) and a destroyed controller
  context (a device change) end it. Both cancel through the vibrator object that played the effect: the system compares the
  binder token of that object (`VibratorManagerService.cancelVibrate(usageFilter, token)`), so a `cancel()` through another
  vibrator object does not reach it.
- An input device without a stick and without a gamepad's buttons (the phone's volume keys, a remote) is no controller: it never plays the game's rumble,
  and player 1 is not taken for a gamepad because of it.
- What this device plays for player 1 (touch play, or in place of a pad that cannot rumble) also ends when player 1's last pad is
  removed, or when a pad takes over from the touch controls, then before the pad's own value starts.

`ControllerHandler.stop()` stops the playback for good: a rumble event that races it can no longer vibrate, because the playback
checks its stopped flag under the lock that also covers the vibrate call, and `stopped` is volatile (the native rumble thread
reads it while the UI thread writes it). USB pads stop their own rumble in their drivers' `stop()`.

The Debug laboratory's Continuous tests and the pad test start repeating waveforms, so they cancel the very vibrator objects they
started (an input device's vibrator object is replaced when the system refreshes the device) and stop when the app goes to the
background.

## Rumble diagnostics

Every rumble decision is one line that starts with `RumblePlayback` (`LimeLog.info`: logcat and the app's diagnostic log, Debug
info → Share diagnostic log). The host event itself is the line `Rumble on gamepad N: low high` (hex, `DelosStreamActivity`)
that comes first. A game sends its rumble many times a second, so the diagnostic log keeps only a rumble's start (zero to
non-zero) and end (back to zero) line by line, per gamepad and per vibrator output; the values between are counted, and while a
rumble goes on a summary such as `Rumble on gamepad 0: 287 more event(s) in 5000 ms, max 65535` or `RumblePlayback single#1a2b3c
id=0: 287 more event(s) in 5000 ms, max 200` follows every 5 s and at its end (`RumbleLogGate`). A debug build writes every line
to logcat as before (`adb logcat -s Rumble RumblePlayback`). Read the lines of one stream like this:

| Line | Meaning |
| --- | --- |
| `RumblePlayback started: translator on, profile technique=PULSE pulse on/off=20/20 ms gain=1.0 ...` | The profile in effect for the stream, and again after each live feel switch. Shows whether the translator was really on. |
| `RumblePlayback system: media vibration intensity 1 (0 off, 1 low, 2 medium, 3 high, -1 not set)` | The system setting that scales a MEDIA vibration before it plays: `dumpsys vibrator_manager` shows the scaled amplitude in `effect:` and the app's own in `originalEffect:`; compare with the `amp` of the host lines using `originalEffect:`. |
| `RumblePlayback route: controller context 'name' (input device 7, external=false, enableDeviceRumble=false) rumbles via the device vibrator (single#1a2b3c)` | Once per controller: which vibrator object its rumble goes to. `single#` / `manager#` and the hash are the labels of the outputs below. |
| `RumblePlayback output single#1a2b3c id=0 created: amplitudeControl=true requested=PULSE using=PULSE` | A vibrator that rumble reached for the first time, and the technique that really runs (a fallback is logged as `falls back from PULSE to AMPLITUDE`). |
| `RumblePlayback host 1400 0000 -> single#1a2b3c id=0 translated amp 16: vibrate one-shot 60000 ms amp 16 via Vibrator.vibrate(VibrationEffect, VibrationAttributes) [VibrationAttributes usage MEDIA]` | One host event: the raw motors, the translated amplitude (one per channel for a dual or quad manager: `translated amps [64,128]`) and the call that was made. |
| `... vibrate pulse waveform on/off 20/20 ms amp 50 repeating until cancelled ...` / `... no vibrator call, the pulse waveform at amp 50 is already playing ...` | The Pulsing feel: a new waveform, or an event at the same amplitude that changed nothing. |
| `RumblePlayback host 0000 0000 -> single#1a2b3c id=0 translated amp 0: cancel via Vibrator.cancel() requested by host zero` | A cancel and who asked: `host zero`, `host value translated to zero` (the motors were not 0 but the mix is below one step), `settling tick reached zero` (kick or smoothing), `technique ... failed`. |
| `RumblePlayback stop requested by stream teardown (ControllerHandler.stop): cancelling 1 output(s)` and `RumblePlayback cancel single#1a2b3c via Vibrator.cancel() requested by ...` | The stream ended (`stream teardown`) or the feel was switched (`rumble preset changed`); one `cancel` line per output. |
| `RumblePlayback teardown: controller context 'name' is destroyed, its vibrator single#1a2b3c is cancelled` and `... requested by output discarded (device context destroyed)` | A device change or removal canceled the vibrator. |
| `RumblePlayback host 0000 0000 for controller 0 drove no output: matching context false, input contexts 1, USB contexts 0` | The event reached no vibrator at all (no controller context with that number, or one without a vibrator), a host zero included. |
| `RumblePlayback host 8000 0000 -> single#1a2b3c: ignored, the playback is stopped` | An event that arrived after the stop. |

A vibration that goes on after the game let go is one of three things, and the lines tell which: the last `Rumble on gamepad`
line before it is not zero and no zero follows (the host never cleared the value, so nothing on the client ends it); a zero
arrived but is followed by `drove no output` (it reached no vibrator); or a `cancel ... requested by host zero` line is there
but `dumpsys vibrator_manager` still shows the effect (the cancel did not reach it). The native layer logs `Failed to queue async
callback` when its queue of 30 pending host callbacks overflows and drops the newest packet: that is where a host zero could be
lost before it reaches Java.

`RumblePlaybackTest` runs random host sequences (seeded, every feel, single/dual/quad) against a model of the system's
vibrator service and checks that a final host zero always leaves nothing vibrating and no timer restarts it.

## Advanced parameters

**Advanced** is collapsed whenever this screen opens. A expands/collapses it; the
existing left/right slider controls remain available inside. Editing any parameter,
the enable switch, or resetting parameters marks the selection **Custom**, even when
the resulting numbers match a named preset. A named preset becomes active again only
when explicitly selected.

| Parameter | Range | Original | Meaning |
| --- | --- | --- | --- |
| Gain | 50–300% | 100% | Multiplies the shaped amplitude, capped at 255. |
| Curve | 50–300% | 100% | Exponent applied to normalized amplitude: below 100% boosts weak rumble, above 100% softens it. |
| Minimum amplitude | 0–255 | 0 | Floor for any nonzero raw request, even values in the discarded low byte. Raw zero always stops immediately. |
| Start kick | 0–120 ms | 0 ms | Full amplitude 255 on a transition from raw zero, then settle; another nonzero packet does not restart it. A zero packet cancels it immediately. |
| Low motor weight | 0–100% | 80% | Low-frequency motor contribution to a single vibrator. |
| High motor weight | 0–100% | 33% | High-frequency motor contribution to a single vibrator. |
| Smoothing | 0–100% | 0% | Zero responds immediately. Otherwise limits amplitude change to 255 / smoothing units per second, with smoothing expressed as 0–1; 100% takes one second for a full-scale change. Initial nonzero input starts immediately. |

Original drops each host motor's low byte, then computes
`min(255, (int)(lowMSB * 0.80 + highMSB * 0.33))` for a single vibrator.
Dual/quad motors independently use `raw >> 8`; mix weights do not apply there.
Gain/curve/floor shape these amplitudes before kick/smoothing. Scheduled updates finish a
kick or slew even when no further host packet arrives. Each physical output/channel has
independent reusable state. A kick with smoothing enabled slews down from 255 after its deadline.
The weights preserve the original double-literal math even after loading float preferences.

The Advanced **Reset parameters to Original** action restores parameters as Custom
without changing the enable switch; this differs from selecting **Original**.
Changes are saved immediately in the current profile (`checkbox_rumble_translator`,
`pref_rumble_preset`, `pref_rumble_gain`, `pref_rumble_curve`, `pref_rumble_min_amplitude`,
`pref_rumble_kick_ms`, `pref_rumble_low_weight`, `pref_rumble_high_weight`, `pref_rumble_smoothing`).
The preset identity and all parameter values are saved together. A stale identity whose
parameters or enable state no longer match is displayed as Custom. Existing installations
without a saved preset show Original when translation is off and Custom when it is on.
Streaming reads the saved values at connection setup; the stream menu's live switch (above) overrides them for the running stream. Lab edits still need a reconnect.

## Comparing patterns

The original eleven comparison patterns remain below the preset list and always use
the current selection. They send the same raw percentage to both host motors: steady 25/50/75/100%
for two seconds, acceleration ramp, four 30/60/100 ms taps, heartbeat pairs, explosion
decay, and rapid flutter. Their labels describe the simulated event, not guaranteed feel.
**Live amplitude** and pattern details show the computed 0–255 output, including kick
and smoothing; input percentage is not output percentage.

The laboratory uses the same `RumblePlayback` single-vibrator path as translated streaming,
with the device vibrator as the target. It does not launch a game or send host input.
Selecting another pattern replaces the current one. Parameter changes stop the pattern.
Stop vibration, screen disposal and controller destruction cancel scheduled work so no
settling tick can restart a stopped output. Existing continuous tests and patterns are
mutually exclusive. The laboratory does not change the separate interface-haptic setting.

The Odin's existing interface-haptic tuning indicates a high perceptibility threshold
(about 86% amplitude and 60 ms), but no new threshold/default is selected here. This layer
adjusts amplitude and onset timing, not the hardware's physical resonant frequency.

## Wired DualSense

`binding/input/driver/DualSenseController.java` drives USB rumble and adaptive trigger effects.
`ControllerHandler` routes the host trigger effects to that driver; USB motor output is separate from
the handheld vibration translator. `binding/audio/DualSenseHaptics.kt` plays waveform haptics on the
controller voice coils through its four-channel USB audio output.

Vibepollo waveform packets (`0x5601`) enter `ControllerHandler.handleControllerHaptics`, which opens
the audio haptics output on the first supported packet and closes it with the stream. Unplugging a wired
DualSense closes it too, so the controller plugged in next opens a fresh output.

The Haptic rumble feel on a PC stream without native packets synthesizes voice-coil waveforms from motor
rumble (`binding/audio/RumbleVoiceCoils.kt`, writing through its `VoiceCoilOutput`: `DualSenseHaptics` here). One wired
DualSense owns that synthesis at a time: a second one keeps its motor rumble until the first stops (feel changed,
unplugged, native haptics arrived). Taking the voice coils over first sends a motor stop
(`DualSenseController.selectAudioHaptics`), so motor rumble still running at the switch does not keep going.

`binding/audio/VolumeController.kt` keeps the controller media volume at maximum when Android 13+
reports that route, so the voice coils are not attenuated; app sound remains on the selected device output.

PlayStation haptics enter the same voice-coil output through `PsConnection`. When that output does not
consume the PCM, `ps/PsStream.kt` converts its per-channel strength into rumble and clears it after silence.
`ps/PsPrefs.kt` initializes `list_device_vibration` to `fallback` when unset, allowing device vibration
when controller motors are unavailable. The PlayStation USB setting is `ps_dualsense_usb`; the PC
setting is `checkbox_dualsense_usb`. See [PS_REMOTE_PLAY.md](PS_REMOTE_PLAY.md).

**DELOS for Linux** follows the same rules (`linux-desktop/.../input/PadVoiceCoils.kt`, a port of the
`ControllerHandler` parts above, with the shared `RumbleVoiceCoils.kt` and `DualSenseSamples.kt`). SDL drives the
DualSense; a pad has voice coils when it is a DualSense (Edge) on USB with a sound card on the same USB device
(sysfs, `usbAudioBehind` in `sdl_controller.cpp`), and only such a pad is announced with `LI_CCAP_HAPTICS_PCM`
(not while the DualSense USB setting is off). The output is the DualSense's four-channel sink as PipeWire or
PulseAudio lists it (`LinuxDualSenseHaptics.kt`; the PlayStation stream uses the same class). A pad is known by its
SDL instance, so a replugged DualSense gets a fresh output. The motor stop on takeover is an SDL rumble of zero, which
hands the actuators back to the audio. Known limits: when the sound server offers the DualSense only as a stereo
sink (no four-channel profile), the output does not open and the motors keep the rumble; a DualSense that reaches
DELOS only as Steam Input's virtual pad (its path is no USB device) has no voice coils.

**DELOS for Apple** has no voice-coil path: GameController gives no PCM output to a DualSense's actuators
(DELOS-apple `docs/PLAYSTATION.md`). Vibepollo waveforms there drive a Razer Kishi V3 Pro XL's Sensa haptics instead.

Hardware behavior across USB controllers, host waveform sources and trigger effects is not verified
by this document; these statements describe the routing in code.

## Wired Switch Pro Controller

`binding/input/driver/ProConController.java` sends the strong motor as the low band of both sides and the weak one as the high band of
the right side. The pad's strength steps are logarithmic and end at the step its actuators take safely (`strengthCode`); they follow
the table of dekuNukem's Nintendo_Switch_Reverse_Engineering, which Linux's `hid-nintendo` uses too. Tested in `SwitchProControllerTest`,
not on a pad.

## Razer Kishi haptics

The Razer Kishi V3 Pro (1532:0724) and V3 Pro XL (1532:0729 on Android and Linux, 1532:0728 on an Apple host) have no
rumble on their gamepad interface: Android drives the gamepad with `xpad` and lists no vibrator. Their motors sit on a
separate USB HID interface, "Razer HD Haptics Specifications" (usage page 0x0E; interface 4, or 2 on an Apple host), that
plays Razer's own 30 ms frames. The protocol comes from [Mokomis/rumblebridge](https://github.com/Mokomis/rumblebridge)
(MIT), first measured on the V3 Pro (firmware 2.0.0.0), and was checked on the XL on the Odin and on a Mac (2026-12-13).

- **Frame** (`binding/input/razer/RazerHaptics.java`): output report 2, 64 bytes, `02 13 00 01 0E` and a 15-byte
  bit-packed frame: 30 ms, then per channel four bands of a 6-bit amplitude and a 7-bit frequency index. The host's
  low-frequency motor plays on the left (heavy) channel at index 10 (about 59 Hz), the high-frequency motor on the right
  (light) channel at index 35 (about 132 Hz). When only one motor is set, both channels play it, so one-motor games shake
  both hands.
- **Device rules** (`RazerHapticsStream.java`): only these frames are ever written (anything else silences the pad until
  it is replugged); one frame every 30 ms while the rumble is audible, one silent frame when it stops, nothing while idle
  (idle frames kept the pad awake through its 15-minute sleep and it then stopped vibrating). The pad echoes every frame
  on input report 1. Ten frames in a row without an echo are logged as a silence and the frames go on: the pad pauses by
  itself (after a few changes of its own vibration strength it stops answering everything until a stick moves), and its
  next echo ends the silence. A pad still silent after 10 s of rumble shows "unplug and replug" once per silence.
- **Android** (`RazerHapticsOutput.kt`): one output for the app, held by a stream (unless Device rumble is on), the rumble
  laboratory and the interface haptics (while the shell or the stream menu is in front and Interface haptics is on, each feel
  of a cue plays as its clicks, `CueHaptics.kishiClicks`: each click one or more frames back to back, then the silent
  frame, the same on both grips (`RazerHaptics.clickFrames`); on both Kishis a tick two full keyframes in two bands at
  about 187 and 303 Hz (about 15 ms), a click two frames (a full 131 Hz attack fading over a full 59 Hz body that rings
  into the second frame), a soft click three frames at 47 Hz swelling up to code 48 and back, a double two buzzes (one
  full frame of 76 and 131 Hz) 200 ms apart, a swipe two frames rising from 76 to 303 Hz while the strength ramps up;
  `RazerHapticsStream.playOnce`); it watches for
  a Kishi while anything holds it.
  Android's USB permission is asked once per plug-in, after a toast that says why; a refusal is not asked again until the
  pad is replugged. Only the haptics interface is claimed; the gamepad keeps working through Android. The interface is
  released when the last hold goes (the stream ends, the laboratory closes, DELOS goes to the background) and on unplug
  (the pad's own sleep unplugs it too); a replugged pad is opened again. DELOS does not register the Kishi for
  Android's "open DELOS when connected" prompt, so other Kishi apps keep theirs.
- **Routing**: `ControllerHandler` sends the Kishi's rumble through the same `RumblePlayback` as other controllers'
  motors, so the rumble feel and the controller rumble strength apply. PC rumble, a PS5's DualSense rumble and the
  strength of the DualSense haptics (`ps/PsStream.kt` turns them into rumble when no wired DualSense plays them) all
  reach it. A Kishi the USB driver claims (Claim all USB devices) is routed the same way. Trigger rumble is ignored: the pad
  has no trigger motors. The controller reports rumble to the PC.
- **Sensa HD (V3 Pro and V3 Pro XL)**: DualSense haptics play on the wideband actuators as their waveform instead of
  two rumble levels (DELOS-android#284; ported 1:1 from DELOS for Apple, where it was built and tuned first). The V3 Pro
  uses the XL's tuning until a V3 Pro owner checks the strength. Measured on the XL with a microphone (Mac, 2026-12-13):
  the four pairs of a band are four keyframes 7.5 ms apart, the frequency index
  is linear (Hz = 29.49 + 2.912 × index), and amplitude codes 4-40 are useful while 40-63 add only 1-4 dB. The frame's
  "more bands" bit adds a second band per channel that plays at the same time.
  - `SensaAnalyser.java` (pure, shared with Linux) turns 6 kHz stereo PCM into frames: per channel and 30 ms, the four
    keyframes' RMS envelope; the dominant frequency from 32 Goertzel filters (35-400 Hz) on the last 60 ms at 1.5 kHz, with
    1.5× hysteresis and the channel's strongest high point for texture above 400 Hz; onset kicks at the strongest low
    point; the controller rumble strength; a 1 % silence gate; the response correction (`SensaResponse.java`: ten anchors
    per channel from the microphone sweep, half weight, at most ×2); level^0.6 and the amplitude curve. The second band is
    a deep body: the content below 90 Hz (×1.4), at least half the detail, falling by at most ×0.8 per keyframe, at that
    content's own pitch (35-95 Hz) or the channel's strongest point within 40-90 Hz. Late units hold the level for at most
    60 ms, fading. A PC's 48 kHz is low-passed at 2.4 kHz and every 8th sample kept first.
  - `RazerHapticsStream.playWaveform` plays the analyser's two-band frames instead of the levels while they vibrate, with
    the same device rules; the levels play whenever the waveform's frame is silent.
  - Sources: a PS5's haptics units (`PsConnection` gives them to `ControllerHandler.handleSensaHaptics` before they are
    reduced to rumble; a wired DualSense's voice coils still come first) and Vibepollo's 0x5601 waveform from a PC, which
    the XL asks for with `LI_CCAP_HAPTICS_PCM` (the host sends it only for a controller it emulates as a DualSense and a
    game that writes DualSense haptics). Rumble off or Device rumble on turns it off.
  - With an XL plugged in, the Rumble feel row is left out of the PlayStation settings and the console stream menu: the
    presets do not shape the waveform. The controller rumble strength stays. PC streams keep the presets.
- **Laboratory**: patterns and presets play on a connected Kishi too (through the same playback), the Kishi's controller
  row plays one second, and Continuous controller vibration includes it.
- **DELOS for Apple**: the macOS app opens the same interface through IOKit (`IOHIDManager`, non-exclusive) with the same
  encoder and rules, ported 1:1. On an iPad (M-series) DELOS ships its own DriverKit driver that claims the interface; the
  user turns it on once in Settings → DELOS → Drivers. The iPhone cannot run drivers.
- **DELOS for Linux**: the stream writes the same frames to the interface's `hidraw` node (`RazerHaptics.java` and
  `RazerHapticsStream.java` are shared sources); the package's udev rule gives the logged-in user access. The interface
  haptics play each feel as the same Kishi clicks as Android (`LinuxCuePads`, `CueHaptics.kishiClicks`, through
  `RazerHapticsHidraw.playOnce`), and on SDL pads as the same motor pulses (`CueHaptics.buzzFor`, both motors alike).
  Limit: a wired DualSense gets the motor pulses through SDL, not voice-coil tones as on Android.

## Known limit: Xbox controller over Bluetooth on the AYN Odin

On the Odin 2 Portal Max (Android 13, checked 2026-11-29) an Xbox Series controller connected by Bluetooth LE does not
vibrate, neither in a stream nor for the interface haptics; the handheld vibrates instead. The kernel drives the
controller with `hid-generic` (`/dev/hidraw0`, Microsoft 045E:0B13), which has no rumble support, and AYN's
`com.odin.mapping` (system user) reads it and exposes a copy named "Xbox Wireless Controller" (vendor 0x2020) without a
vibrator. An app cannot reach the real controller: `hidraw0` belongs to the `system` group and Android blocks the HID
service over Bluetooth LE for apps. Only a firmware change by AYN can fix it. Workaround: connect the controller by USB
cable; DELOS's USB driver then owns it and rumble works (verified on the Odin). Devices whose kernel has an Xbox driver
report the controller's vibrator, and DELOS uses it.

## Code map

| Path (under `app/src/main/java/com/limelight/`) | Role |
|---|---|
| `utils/RumbleTranslator.java` | Translates the host's motor values into an amplitude and a start kick |
| `utils/RumblePlayback.java` | Plays the result on the device or controller vibrators; pulsing; cancellation |
| `utils/RumblePresets.java`, `utils/RumblePreferences.java` | The presets and the preference keys that store them |
| `binding/input/ControllerHandler.java` | Receives rumble from the stream and calls the playback |
| `binding/input/driver/DualSenseController.java` | Wired DualSense USB input, motors and adaptive triggers |
| `binding/audio/DualSenseHaptics.kt`, `binding/audio/VolumeController.kt` | Voice-coil audio output and controller volume |
| `binding/input/razer/` | Razer Kishi haptics: frame encoder, device rules, Android USB output |
| `ps/PsStream.kt`, `ps/PsConnection.kt`, `ps/PsPrefs.kt` | PlayStation haptics routing, rumble conversion and fallback defaults |
| `shell/screens/DebugInfoScreen.kt` | The laboratory |

## Verification

`RumbleTranslatorTest`, `RumblePlaybackTest`, `RumblePresetsTest` and `RumblePreferencesPresetTest` cover the
translation, the playback decisions, the presets and their storage. `RazerHapticsTest` checks the Kishi frames
against the bytes that vibrated the XL; `RazerHapticsStreamTest` checks the device rules (only frames, silent stop,
nothing while idle, the echo watchdog). The feel itself is checked in the laboratory
(Settings → About → Debug info) and in a stream.

### Not verified

- No vibration was measured with an instrument. The presets were chosen by feel on one handheld with one
  amplitude-only vibrator.
- Devices with two or four vibrators and controllers with their own motors have no recorded run.
- Razer Kishi: the XL's own strongest frequencies (10 and 35 are the non-XL's), the pad's 15-minute sleep and wake, and the
  non-XL V3 Pro on DELOS itself are not tested; the V3 Pro's strength tuning (it uses the XL's) is not verified on hardware.

## Related

- [CONTROLLER_STATE.md](CONTROLLER_STATE.md), [SETTINGS.md](SETTINGS.md).
- Issue [#66](https://github.com/DELOS-STREAM/DELOS-android/issues/66).

## Evidence (2026-11-06)

Checks made when the translation layer and the presets were written (issue #66, closed on that day). They are a record of that day:

- Seventeen translator regressions passed, including the full mixed MSB grid and all 65,536 individual raw values.
- Three offline Robolectric (Android 13) scenarios exercised delayed kick settling, zero/terminal cancellation, independent hardware histories, replacement playback and saved profile values. They were throwaway smoke tests and are not in the repository.
- The preset update passed 27 permanent regressions (17 translator, 3 preset boundary/Original, 7 preference selection/persistence). Two further throwaway Android 13 smoke scenarios exercised every saved preset through scheduled playback and ran the Test sample through Android vibration effects, observing the tap, steady force, rising ramp, decay and final zero amplitude.

None of this is a physical vibration measurement. The presets were chosen by feel on one handheld (see "Presets" above); nothing was measured with an instrument.
