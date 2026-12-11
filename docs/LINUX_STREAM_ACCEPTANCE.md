# HD 630 streaming comparison

This procedure requires the maintainer's local desktop and a paired host. No live
stream has been started for this development session. Automated offscreen tests
are separate evidence and cannot establish playback, audio or input acceptance.

Use the HP ProDesk 400 G4, i5-7500, Intel HD 630, 8 GB RAM, CachyOS and KDE Wayland.
Record the current OS, kernel, Mesa, VA-API and client versions without changing
them. Record the display's actual mode and refresh, compositor, decoder and render
path. Record whether remote desktop is connected; perform the primary runs with
remote desktop disconnected by the maintainer. Do not stop desktop services.

Use a continuously moving 60 fps source on the host, not a capture-on-change
static desktop. Verify the source frame rate before assessing the client. Reuse
the fixture and manifest runner in linux-desktop/package/linux/benchmark/.
Use one client connection at a time, end PC sessions with Quit game, and use
identical source, network, display, H.264, SDR, 1920x1080 at 60 fps, 20 Mbps and
stereo settings for DELOS and Moonlight Qt. Verify VA-API is the active decoder;
a preference requesting hardware decoding is insufficient evidence.

Warm each client for 30 seconds, then collect 120 seconds in an A/B/B/A order,
repeating the sequence three times. Compare Lowest latency first, then compare
other modes only where the clients offer equivalent behavior. Measure normal
fullscreen playback and a separate run with the stream menu opened and closed.
Keep menu, focus and remote desktop disturbance intervals separate from steady
playback. Check normal exit and error return to the saved window mode.

For each run record actual received/rendered fps, client drops, decode latency,
render/frame-wait latency, CPU percent and GPU busy percent, including the
measurement tool, sampling interval and unavailable readings. Preserve missing
values as missing; never substitute zero. GPU readings require an already
available permitted monitor; do not install tools or change permissions.
Normalize CPU readings to the same convention (100 percent = one logical CPU).
Record decoder frame loss separately from source delivery gaps and network loss.
Use the benchmark report tooling; keep private host details and logs out of git.

At 100 percent resolution scale, establish the common baseline. Then test DELOS
20, 75, 100, 150 and 200 percent, restarting each stream and reloading preferences
between runs. Confirm the host accepted scaleFactor and observe the host's actual
render dimensions; distinguish the host scale from the 1080p transport dimensions.
Compare Moonlight at 100 percent; compare other scales only if supported with the
same semantics. Verify full-range off/on against host output and a known black/
white reference, keeping SDR/HDR comparisons separate.

For each client test audible stereo channels, crackles, interruptions, gradual
latency drift and audio after menu/return. With the same controller, check sticks,
buttons, rumble, held-button release on focus loss, menu navigation and perceived
response. Record subjective responsiveness separately from measured latency;
objective input/audio latency needs an external timing method. Repeat battery
report on/off with a supported battery-powered pad and confirm host events.

A result is a DELOS regression only after a reproducible comparison under equal
conditions. Source fps limits, remote desktop interference, software raster test
scenes and unavailable GPU presentation are recorded separately. Physical
acceptance requires observed results, not completion of this procedure document.


## 1.7 preparation release boundary (2026-12-11)

Local Preview 35 package and synthetic regression checks are development evidence,
not release acceptance. Rechecked the live Linux issue list: the open release
work includes [#5 packaging](https://github.com/DELOS-STREAM/DELOS-linux/issues/5)
(Arch/AUR and Flatpak, plus the installer Steam option),
[#12 HDR exit portal](https://github.com/DELOS-STREAM/DELOS-linux/issues/12)
(Game Mode specks; the documented failed approaches are still ruled out), and
[#14 Deck checks](https://github.com/DELOS-STREAM/DELOS-linux/issues/14)
(mouse capture, Steam keyboard characters, double input and language).
Local makepkg/runtime success does not close the distribution or Deck requirements.
[#10](https://github.com/DELOS-STREAM/DELOS-linux/issues/10) and
[#16](https://github.com/DELOS-STREAM/DELOS-linux/issues/16) remain open; current
adapter coverage and limits belong in [settings parity](LINUX_STREAM_SETTINGS_PARITY.md).
The GitHub issues remain the task tracker; reread them before acceptance.

Before real streaming, agree exclusive access to the PC with the maintainer.
No real stream has been started for this preparation run. Follow the controlled
moving-source A/B procedure above, then validate normal/error fullscreen return,
audio, input and actual scale/range on HD 630. Present estimates and synthetic
GPU tests do not measure physical input-to-photon latency. Do not change system
configuration or install a new JDK/driver to bypass missing acceptance.
JDK 22+ launcher-exit behavior remains unverified on the available JDK 17.
Coordinate the unresolved model contract with Michal using
[model requirements](LINUX_AI_UPSCALING.md); no runtime selected and no training.
Publish or release only after explicit approval.
