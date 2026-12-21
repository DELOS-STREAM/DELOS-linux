# Steam Deck tester guide

Preview 39 is an experimental testing pre-release. It has not been physically
accepted on Steam Deck. Obtain the bundle and matching SHA256 sidecar from the
official DELOS-STREAM/DELOS-linux Preview 39 GitHub release when available. Keep
Preview 34/35 and their sidecars; preserve working installations and their data.

## Install in Desktop Mode

Use Steam → Power → Switch to Desktop. Put these two files in Downloads:

- `delos-linux-1.7.0-x86_64.flatpak`
- `delos-linux-1.7.0-x86_64.flatpak.sha256`

Open Konsole and run:

```sh
cd ~/Downloads
sha256sum -c delos-linux-1.7.0-x86_64.flatpak.sha256
flatpak install --user ./delos-linux-1.7.0-x86_64.flatpak
flatpak run --user --branch=stable io.github.delos_stream.Delos
```

Continue only if the checksum says OK. Accept the runtime download if offered.
The bundle contains DELOS, Java and its media dependencies; the Freedesktop 26.08
runtime and matching graphics extensions are separate downloads. If Flatpak
reports that the runtime is unavailable, run:

```sh
flatpak remote-add --user --if-not-exists flathub https://dl.flathub.org/repo/flathub.flatpakrepo
flatpak install --user flathub org.freedesktop.Platform//26.08
```

Then repeat the application install. No sudo, pacman, distrobox, developer mode,
Proton or `steamos-readonly disable` is needed. Do not update system packages to
make this preview run. Stop and report a missing dependency or failed startup.

This preview uses its own Flatpak identity and data directory; it does not import
native DELOS settings or pairing keys. Pair normally with an agreed test host.
Only one tester/client may stream from that host at a time. Arrange the slot
before connecting; do not stop the host's services or other sessions.

## Add to Gaming Mode

In desktop Steam choose Games → Add a Non-Steam Game → Browse, select
`/usr/bin/flatpak`, and add it. Open the new shortcut's Properties:

| Field | Value |
| --- | --- |
| Name | DELOS Preview 39 |
| Target | `/usr/bin/flatpak` |
| Launch options | `run --user --branch=stable io.github.delos_stream.Delos` |
| Compatibility | Leave Force compatibility tool unchecked; this is a native Linux app |

Return to Gaming Mode and start the shortcut. Use the normal Gamepad controller
layout first. Do not add duplicate back-button mappings or change global Steam
Input settings to mask a failure. Test built-in controls independently in both
modes. The current DELOS mappings are R4 menu, L4 Guide, R5 mouse emulation,
L5 Task View, right trackpad mouse and left trackpad scroll. The Steam button
stays Steam's: it opens Steam's menu and Steam + X its keyboard, and the PC
gets nothing from it. Record missing, doubled or stuck inputs and whether
Steam's own menu had focus.

With DELOS's language left on System default, DELOS uses Steam's own
language when Steam starts it (Game Mode), even when Desktop Mode is in
another language. In a stream in Game Mode, text typed on Steam's keyboard
(Steam + X) reaches the PC exactly as typed, whatever the PC's keyboard
layout: letters, digits, accents and symbols such as `@`. A USB or Bluetooth
keyboard (a docked Deck) still sends keys by their place, so games read them
held; check both on a PC with a non-US layout (see docs/LINUX_CONTROLS.md,
"Text from Steam's on-screen keyboard").

## Test matrix

Record Deck model, SteamOS/Steam versions, mode, display refresh, codec, actual
active decoder/render route, pacing, bitrate, audio and source motion for each
run. Keep the source moving continuously. Compare with Moonlight on the same
Deck/host/network, one client at a time. Use HEVC SDR and 10 Mbps first unless
Lee specifies a different matched configuration. Do not silently change settings
when performance degrades; record the time and any deliberate action.

| Test | Desktop Mode | Gaming Mode | Evidence to record |
| --- | --- | --- | --- |
| Launch, pair, library, exit | Both models | Both models | Window/focus behavior, no crash or lost saved settings |
| Built-in controls | Both models | Both models | D-pad, sticks, ABXY, triggers, back buttons, trackpads, touch, rumble; no duplicates/stuck keys |
| 1280×800 at 60 fps | Both models | Both models | Received/decoded/drawn counts, codec/backend, queue/work/hand-off, CPU/GPU use, pacing |
| 1280×800 at 90 fps | OLED at 90 Hz | OLED at 90 Hz | Same readings; LCD's built-in panel is limited to 60 Hz, so 90 Hz presentation is not applicable |
| AMD hardware decoding | HEVC, optionally H.264 | HEVC, optionally H.264 | Active VAAPI after decoded output; Requested=auto alone is insufficient; distinguish GPU frames from CPU-plane fallback |
| Statistics and total latency | Overlay on and off | Overlay on and off | 30 s warmup + 120 s sample; repeat matched A/B/B/A three times; total is an estimate, unavailable sources remain a dash |
| Top-center alignment | FIT/FILL/STRETCH, setting on/off | Same | Picture, touch/mouse hit points, ambient bars and screenshot crop agree |
| HDR | OLED capability-dependent | OLED primary acceptance | Known HDR source, HEVC Main10, negotiated 10-bit/HDR indication, colours, UI white, menu, screenshot, launch and exit |
| Display idle inhibition | Controller only | Controller only | Keep the panel on during gameplay and in the stream menu beyond the configured idle timeout. Check acquire/release diagnostics, then verify idle behavior resumes after exit. |
| Suspend/resume | Three cycles | Three cycles | Idle, connected stream and open menu; resume, audio/input state, UI return and reconnect without app/host restart |
| Disconnect/reconnect | Normal and network interruption | Same | No hang, held keys released, settings retained, a new connection can start; record whether automatic or manual |
| Battery/charging | Plug/unplug while app runs | Same | Charging icon updates; prior owner acceptance does not validate this candidate |
| Clipboard privacy | Synthetic text only | Where clipboard exists | Hide clipboard content on/off; compatible KDE history respects hint; no sensitive exception text |

OLED HDR must be capability-driven; never force HDR with an environment override.
Desktop Mode may expose EDR rather than full HDR depending on the SteamOS/KDE
version and display. Record that separately. LCD internal-panel HDR is not
applicable. A successful screenshot or HDR flag is not proof of correct HDR on
the physical panel. Check HDR exit effects for the already tracked glow/speck
issue. Do not combine that with SDR acceptance.

For suspend, press the normal power button, wait at least ten seconds, resume,
and observe before changing anything. If a stream ended, try the normal UI
reconnection after recording it; automatic reconnect is not promised by this
preview. Never stop services, alter power management or terminate another app.

## Results and diagnostics

Keep unexpected slowdowns/recoveries, intentional actions and steady intervals
separate. If no deliberate action is remembered, write **No deliberate change /
unsure**. Record overlay visibility and remote desktop presence as observed,
not inferred. Do not assume all clients' Decode, Rendering or loss counters have
the same boundaries. Keep existing performance requirements; unexplained large
differences against Moonlight block release.

For an isolated startup check, without starting a stream:

```sh
flatpak run --user --branch=stable io.github.delos_stream.Delos --bundle-smoke
```

Application diagnostics are under
`~/.var/app/io.github.delos_stream.Delos/data/delos/files/diagnostics/`.
Use the app's diagnostics export if available. Logs can contain host identifiers
and pairing-related information: remove private details before sharing. Send
results to Lee; do not post raw logs or credentials publicly. Include checksum,
mode/model, test settings, sample interval and reproducible steps. Mark tests
not performed as pending; do not report a pass from a build or flag alone.

## Remove or roll back

Quit DELOS normally. To remove only this preview branch while keeping data:

```sh
flatpak uninstall --user io.github.delos_stream.Delos//stable
```

Do not use `--delete-data`. Other preview branches and the native installation
are separate. `flatpak uninstall` keeps the PSN sign-in of internet play with the
data; the installer's `--uninstall` removes it (or use Sign out of PSN first). Keep the original package and sidecar for rollback.

Installation follows [Flatpak single-file bundles](https://docs.flatpak.org/en/latest/single-file-bundles.html).
Steam shortcut setup follows [Valve's Desktop FAQ](https://help.steampowered.com/en/faqs/view/671A-4453-E8D2-323C).
Panel limits follow [Valve's basic guide](https://help.steampowered.com/en/faqs/view/69e3-14af-9764-4c28).
