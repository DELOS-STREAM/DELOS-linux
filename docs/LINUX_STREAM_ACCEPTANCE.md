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

### Limited physical gate — 2026-12-15

Use the currently installed/sealed test build; record its source revision/package
hash before testing. The #42 source fix is not in the sealed Preview 40 artifacts:
those validate existing behavior only. Retest new diagnostic text when Lee has a
build containing the fix. No Preview 41 build/package/release is requested here.
Run commands in the physical desktop's Konsole; disconnect RDP and other remote
input before each timed interval. Never stream to the same host from two clients.

```sh
command -v delos-linux-preview
printf 'session=%s desktop=%s\n' "$XDG_SESSION_TYPE" "$XDG_CURRENT_DESKTOP"
loginctl show-session "$XDG_SESSION_ID" -p Type -p IdleHint
lspci -nnk | rg -A3 'VGA|Display'
pacman -Q mesa libva intel-media-driver 2>/dev/null
DELOS_HDR=off delos-linux-preview
```

1. **Idle/sleep:** record KDE's configured display-off timeout and lock policy.
   Use 720p30 H.264 SDR, 20 Mbps, 100% scale. Play controller-only longer than
   the full timeout plus 30 s; repeat with the stream menu held open. Observe the
   physical display. End with Quit game (PC) / Disconnect (PS); leave all input
   idle for another full timeout plus 30 s and verify normal display sleep/lock.
   Repeat host-ended connection and app exit while streaming. A fresh library-only
   launch must not inhibit. A D-Bus list alone is not acceptance.
2. **GUI/controller:** resize through 1280×800, 1920×1080 and the available narrow
   window; navigate library, game info, Settings/help, tutorial and stream menu
   with D-pad/stick/A/B, shoulders, mouse and keyboard. Check clipping, focus
   visibility/return, scrolling, glyphs, menu exit and fullscreen normal/error
   return. Record the installed tutorial revision; the remaster is still deferred.
3. **HD 630:** moving TestUFO/Lee fixture; DELOS and Moonlight Flatpak at matching
   1080p60 HEVC SDR, 10 Mbps, display rate, pacing, audio and fullscreen. No build
   or benchmark in parallel. Warm up 30 s, sample 120 s, A/B/B/A, overlay off/on.
   Record actual decoder/render route, GPU/CPU fallback, delivered/drawn FPS,
   drops, render/decode/total latency, CPU load, RDP state and slowdown/recovery.
   A static desktop or synthetic benchmark is insufficient. Never force Pearl/Tide
   past admission for the baseline. Retain the old rollback packages.
4. **GPU classification:** Settings → Display → Device benchmark; run once with
   no stream/build active. Record GPU/driver, display Hz, resolution, warm-up,
   completion, measured costs and green/yellow/red results. Check Settings dots,
   reasons and red-option gating with Ignore benchmark limits off; restart and
   confirm results persist. B must cancel cleanly. Test SDR/HDR only where offered;
   HD 630's current SDR monitor cannot accept HDR.

Diagnostics (native install; Flatpak uses its own app data directory):

```sh
rg 'idle inhibition|GPU benchmark|decoder|fallback|A/B native' \
  ~/.local/share/delos/files/diagnostics/diag-0.log
journalctl --user --since '-20 min' --no-pager | rg 'DELOS|PowerDevil|portal'
# Optional read-only desktop-service inspection; service availability varies.
gdbus introspect --session --dest org.kde.Solid.PowerManagement \
  --object-path /org/kde/Solid/PowerManagement/PolicyAgent
```

For each Steam Deck **Desktop and Gaming Mode**, use the existing native Steam
shortcut or the installed Flatpak identity/branch shown below. No reinstall,
system override or new package is required. Repeat idle/release and benchmark
checks independently; Desktop ScreenSaver success does not prove gamescope/Portal
success. Confirm graceful playback plus useful errors when inhibition is denied.

```sh
flatpak list --app --columns=application,branch | rg -i delos
# For an installed preview identity, use its actual branch from the preceding output:
flatpak run --user --branch=preview-40 io.github.delos_stream.DelosPreview
# Native alternative:
delos-linux-preview --fullscreen
```

In Gaming Mode launch the existing shortcut through Steam. Check built-in pad,
trackpads, touch, Steam keyboard, R4 menu, focus after Steam overlay, AMD hardware
decode, 1280×800 60 fps (OLED 90 fps if admitted), reconnect and suspend/resume.
On OLED test HDR in Gaming Mode only when offered; record Pearl/Tide admission
and picture/exit behavior separately. End PC tests with Quit game, PS with
Disconnect. Report package/hash, mode, settings, elapsed timeout, observations
and diagnostic timestamps; every physical result remains pending until observed.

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
