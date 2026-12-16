# HD 630 streaming comparison

## Current blocker matrix — 2026-12-11

Recovery is **No deliberate change / unsure**. Controlled overlay-on/off testing
will happen later; do not attribute the observed recovery to a particular action.
For this discrepancy, use the reported HEVC 1920x1080, SDR, 60 fps, nominal 10 Mbps
configuration in place of the older H.264/20 Mbps baseline below. Confirm both
clients actually negotiate equivalent codec, resolution, frame rate and bitrate.

Compare preserved Preview 34, Preview 35, the new candidate and installed
Moonlight 6.2.0, each with statistics enabled and disabled. Warm up 30 seconds and
measure 120 seconds in A/B/B/A order, repeated three times. Record actual display
refresh/scale, source motion/FPS, decoder and render route, pacing, audio,
fullscreen, menu/focus state and remote desktop presence for every run. Any
intentional remote desktop change must be agreed and recorded, never inferred.
Use identical conditions within a comparison; a different remote desktop state
is a separate controlled condition. Record raw submitted/decoded/delivered/drawn
counts and sequence gaps alongside CPU/GPU use and pacing. Separate timing
boundaries before comparing values. The monitor cannot provide HDR acceptance.

No live streaming was initiated by the agent. Keep the release acceptance blocker
open until the discrepancy is explained and resolved; see
[the owning audit](LINUX_PERFORMANCE_DISCREPANCY.md).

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


## Display idle inhibition

The Linux stream acquires a session idle inhibitor on connection. The lease
remains active during gameplay and while the stream menu is open. The desktop
ScreenSaver service is preferred, with the XDG Desktop Portal's idle-only
request as fallback. A private session bus connection owns the lease so desktop
cleanup also applies if the application exits unexpectedly. Failure to acquire
the lease leaves streaming available and is recorded in the client log.
GIO failures log the operation, desktop error text and domain/code, including
ScreenSaver failures before the Portal fallback. Native GError memory is released
after logging. Portal refusal codes and response timeouts are logged too. This
does not change lease scope or turn an inhibition failure into a stream failure.
Focused coverage: LinuxIdleInhibitionTest and StreamIdleInhibitorTest.

Support depends on the running desktop or compositor. SteamOS Gaming Mode
requires a separate check from Desktop Mode.

On CachyOS, use the physical monitor with KDE Remote Desktop disconnected.
Record the configured display idle timeout and automatic locking policy. Start
a 720p30 H.264 SDR stream at 20 Mbps and 100% scale. Leave GPU admission enabled
and use Pearl only if admitted. Use the Xbox controller exclusively and play
past the display timeout by at least 30 seconds. Open the stream menu with the
controller and leave it open past the same timeout in a separate interval.
Check that the physical display stays on and lock does not activate on a session
where idle locking is enabled.

Capture the application's acquisition and release log lines. With a separate
local session that does not generate desktop input, KDE's PowerDevil PolicyAgent
`ActiveInhibitions` property can corroborate acquisition, menu hold and release.
Confirm the inhibitor disappears and the normal idle policy takes effect after
Quit game, Disconnect and a supported way to end the connection from the host.
Check application exit with a stream active, then launch DELOS again and verify
that merely showing the library leaves the idle policy active. Use the installed
policy for these tests.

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
Coordinate the unresolved model contract with the DELOS lead using
[model requirements](LINUX_AI_UPSCALING.md); no runtime selected and no training.
Publish or release only after explicit approval.
