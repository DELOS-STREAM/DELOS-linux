# Phase 2.1 physical retest

Run on the physical KDE Wayland session. No physical success is claimed by the
build or protocol tests. Use the new revision named in PORTING.md; retain older
packages. From the repository root, this finds the exact local source revision's
portable without installing anything:

```sh
revision=$(git log -1 --format=%h -- linux-backend/src/main)
archive=$(find "$PWD/linux-backend/build/distributions" -maxdepth 1 -name "delos-backend-experimental-api2-${revision}*-x86_64.tar.gz" -print -quit)
(cd "$(dirname "$archive")" && sha256sum -c "$(basename "$archive").sha256")
retest=$(mktemp -d /tmp/delos-phase21-physical.XXXXXX)
tar -xzf "$archive" -C "$retest"
backend=$(find "$retest" -path '*/bin/delos-backend' -print -quit)
"$backend" capabilities
"$backend" probe --seconds 3
umask 077
set -o pipefail
"$backend" stream --profile "$HOME/.local/state/delos-backend-experimental/paired.conf" --server-id 7B07F9D9-F6F6-FE2C-7310-325CCFC2A465 --host 192.168.0.42 --app-id 881448767 --title Desktop --width 1920 --height 1080 --fps 60 --bitrate 20000 --codec H264 --decoder AUTO --channels 2 --logs "$retest/native-logs" 2>&1 | tee "$retest/client.jsonl"
status=${PIPESTATUS[0]}
printf 'Client exit: %s; private evidence directory: %s\n' "$status" "$retest"
```

Observe actual moving video, negotiated hardware decoder, sound and input; use
`disconnect` or Ctrl-C for cleanup. Repeat normal and error exits. Keep logs
private: report only fixed startup stages, exit status, failure stage and timing.
Expected native labels: stdin-bootstrap, ipc-connected, start-accepted,
platform-setup, display-egl-detection, sdl-initialization, qt-initialization,
qt-ready, profile-loaded, host-discovery, authenticated-app-discovery.
A missing following label narrows the blocked interval; it does not prove why a
library blocked. Never share profile contents, certificates, tokens or keys.

Save client JSON and exit status as well as the private native log on the next run.
The command above selects Desktop, not a specific game executable. Confirm whether
the Desktop stream appears, then test input/game launch inside it separately. To
test a different Sunshine application, prepare a separate private profile bound to
its authenticated numeric app ID; do not relabel Desktop or silently change its ID.
`start()` returning a handle means admission only. Inspect terminal result/failures.

## Invisible-window investigation (2026-12-04)

Run the commands above from a terminal opened on the physical KDE desktop. Before
starting, record only this display whitelist (never dump `env`):

```sh
printf 'WAYLAND_DISPLAY=%s DISPLAY=%s XDG_RUNTIME_DIR=%s SDL_VIDEODRIVER=%s QT_QPA_PLATFORM=%s\n' "${WAYLAND_DISPLAY-}" "${DISPLAY-}" "${XDG_RUNTIME_DIR-}" "${SDL_VIDEODRIVER-}" "${QT_QPA_PLATFORM-}"
flatpak info com.moonlight_stream.Moonlight
```

First add `--windowed true` to the saved stream command. Observe all KDE desktops,
Activities and task switcher; record whether a DELOS window is listed, mapped or
on another output. Then repeat with `--windowed false` using a fresh evidence
folder. Use the same physical terminal/environment for both. Do not force Qt/SDL
backends or change pairing during this comparison. Launch the working Moonlight
installation manually for the matched Desktop test; note windowed/fullscreen,
monitor and selected resolution/FPS. Its GUI uses saved settings, whereas this
standalone command explicitly requests all options and an isolated private profile.

New private evidence: `DELOS environment` records only set/unset display keys,
endpoint existence and a display identity hash; it never dumps credentials or
paths. `DELOS window` records SDL driver, window ID/flags, shown/hidden/minimized,
focus/fullscreen, display index and geometry (at most 64 changes). First decoded
frame and render-call return have separate fixed startup labels. These prove
native state only; SDL SHOWN/render-call return is not compositor/panel acceptance.
Do not share entire native logs. Report the whitelisted diagnostics, client exit
and terminal result, whether the window was visible, and how it ended. If no window
appears, leave it running briefly to inspect the task switcher, then type
`disconnect` and state that the termination was intentional. This distinguishes
shutdown control error 4 from an earlier remote failure.
