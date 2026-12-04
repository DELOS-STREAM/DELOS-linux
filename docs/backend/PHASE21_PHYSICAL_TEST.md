# Phase 2.1 physical retest

Run on the physical KDE Wayland session. No physical success is claimed by the
build or protocol tests. Use the new revision named in PORTING.md; retain older
packages. From the repository root, this finds the exact local source revision's
portable without installing anything:

```sh
revision=$(git log -1 --format=%h -- linux-backend/src/main/java/org/delos/backend/v2/BackendService.java)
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
