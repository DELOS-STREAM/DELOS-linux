# Not verified on real hardware

## Purpose

What Delos does that has not been tested on a real device, and the devices and hosts it is tested with. The changelog and the
release pages link here instead of repeating it. Updated with every release ([VERSIONING.md](VERSIONING.md), release checklist line 3).

## Test setup

| Part | Tested with |
|---|---|
| Handheld | AYN Odin 2 Portal Max, Android 13 |
| TV | TCL Smart TV Pro, MediaTek with Mali-G52 GPU, Android 14, 4K panel |
| PC host | Vibepollo on Windows |
| Console | One PS5 |

There is no recorded test with Apollo, Sunshine or a Linux host.

## Not verified

| Feature | Why not | Tested instead |
|---|---|---|
| Variable refresh rate | No VRR display available | Not tested |
| Dual-screen handhelds such as the AYN Thor | No device | Emulators and the shape simulator |
| Phase lock frame pacing | Its effect is not measured yet | Not tested |
| The cellular part of the network warning | No device with a SIM | Not tested |
| Android TV and Google TV devices other than the TCL TV | No device; low-power TV boxes (Amlogic class) not tested | The TCL TV above |
| Android TV remotes other than TCL's | No device | TCL remote; RayNeo Pocket TV Pro reported by a contributor |
| PlayStation streams from a PS4 or over the internet (internet play, keeping a home stream going when Wi-Fi drops, the data a metered network uses) | No PS4; no remote network test | PS5 on the local network; internet play only in unit tests with stand-ins for PSN and the network |
| Joy-Con rumble and interface haptics | No Joy-Cons | Not tested |
| Low-latency audio (AAudio) actually lowering the delay | No device here grants a low-latency audio path; the TCL TV refuses it | On the TCL TV: the fallback to normal playback works |
| Android 10, 11 and 12 | No device on these versions | Start, intro, profile and tutorial on an Android 10 emulator (1.6.2) |
| Two wired DualSense controllers at once | One controller | Not tested |
| Select + Start and the tutorial on a TV with a gamepad | No gamepad paired to the TV | Unit tests |
| The Android TV launcher banner | The TCL TV runs Google TV, which shows round app icons | Not tested |
| The TV home screen row of recently played games and its wide cards | Not yet run on a TV | Unit tests against a simulated TV provider and of the cards |
| The Ethernet icon in the status bar | The test devices are on Wi-Fi | Unit tests |
| DELOS Pearl and DELOS Tide on Android graphics chips other than Snapdragon's Adreno (MediaTek's Mali, Exynos, Google Tensor) | No such handheld or phone; the TCL TV (MediaTek, Mali) hides both | The same passes on the Android emulator, on the Mac's OpenGL against DELOS for Apple's Metal, and on the Steam Deck (DELOS for Linux, AMD) |
| Ambient mode (Blur and Glow) and Remove letterboxing during a stream | Not yet run on a device | Unit tests of the Glow math, the edge sampling, the letterbox detection and the settings |
| Camera cutout: the stream picture beside a camera hole or notch | No test device has a cutout | The setting and the stream size on an emulator with a punch-hole overlay; unit tests |
| Kishi V3 Pro XL Sensa HD haptics on Android (PS5 haptics; a PC's DualSense haptics from Vibepollo) | Not yet run with the XL on an Android device; no PC game that sends DualSense haptics to it tested | The same analyser by feel in PS5 games on an iPad (DELOS for Apple) and with a microphone on a Mac; unit tests |
| Razer Kishi V3 Pro (the non-XL model) and a Kishi's own sleep and wake | No such pad; the 15-minute sleep not waited out | The XL; unit tests of the frames and the echo watchdog |
| Surround sound on Auto choosing 7.1 or 5.1 (multichannel HDMI or USB sound, spatial audio) | No spatial-audio device; multichannel output not yet run on the TV | Unit tests of the choice |
