# Install and test the experimental backend

Local test packages only. Original DELOS GUI and protected worker remain unchanged.
API 2.0 is a working development contract, provisional pending the original GUI
developer's review. No package has been pushed or published.

## Packages and requirements

Artifacts are under `linux-backend/build/distributions` in the permanent development
worktree `/home/lee/projects/delos-linux/DELOS-linux-backend`:

- `delos-backend-experimental-api2-<commit>-x86_64.tar.gz`: portable CLI/SDK and
  separately named experimental worker, Gson, notices and build/dependency metadata.
- `delos-backend-experimental-0.2.r<epoch>.<commit>-1-x86_64.pkg.tar.zst`: optional
  Arch package with its own `/opt/delos-backend-experimental` and command name.
- Matching `-backend-source.tar.gz` and `-worker-source.tar.gz`, with complete
  corresponding worker sources/dependencies and the Gson 2.11.0 source archive.
- Relative-name SHA256 sidecars for all four archives/packages.

Requires Java 17+ with `jdk.net`, Qt 6 Quick/declarative/SVG/Wayland, SDL2/SDL2_ttf,
FFmpeg, Opus, OpenSSL, VA-API/DRM/EGL/OpenGL and other libraries listed in the package's
`DEPENDENCIES.txt` and Arch metadata. This artifact targets CachyOS/Arch x86-64.
It does not bundle a JRE or GPU drivers. Nothing auto-installs missing dependencies.
The build flags record VA-API/EGL/VDPAU/Vulkan support; optional CUDA interop was not
built. Probe/compilation does not establish any vendor's hardware acceptance.

## Portable installation

In the artifact directory, verify each sidecar you intend to use, then unpack the
portable archive into a separate user directory. Substitute the actual filename:

```sh
sha256sum -c delos-backend-experimental-api2-<commit>-x86_64.tar.gz.sha256
mkdir -p "$HOME/.local/opt"
tar -xzf delos-backend-experimental-api2-<commit>-x86_64.tar.gz -C "$HOME/.local/opt"
"$HOME/.local/opt/delos-backend-experimental-api2-<commit>-x86_64/bin/delos-backend" capabilities
"$HOME/.local/opt/delos-backend-experimental-api2-<commit>-x86_64/bin/delos-backend" probe --seconds 3
```

Use the real commit substring from the filename; angle-bracket names are placeholders.
The launcher resolves its canonical path, so a user-created absolute/relative/PATH
symlink works. No replacement of the normal DELOS launcher is required.

Probe is an offline IPC exercise: it does not pair, discover, stream, decode video,
open an audio device or establish physical presentation. It should report connecting,
zero frame counters, unavailable timing metrics and cancellation/clean exit.

## Optional Arch installation

Verify the `.pkg.tar.zst.sha256` sidecar in its directory. The maintainer may then
install it manually with `sudo pacman -U ./<actual-package>.pkg.tar.zst`.
The separate command is `delos-backend-experimental`; use the same arguments below.
No automatic installation was performed during development. Removing the experimental
Arch package does not remove `delos-linux-preview` or its saved settings.

## Prepare an existing paired identity

The stream client requires an explicitly prepared private profile; it is not a
pairing UI. Reuse the client certificate, PKCS8 RSA key, unique ID and pinned server
certificate from the working DELOS identity. Do not create a replacement identity
and assume the existing host pairing will trust it. The default Linux identity
files are under `${XDG_CONFIG_HOME:-$HOME/.config}/delos/identity/`:
`client.crt`, `client.key` and `uniqueid`. Select the pinned certificate and server
UUID for the intended paired host from the existing host store/export.

Set `backend` to the installed `bin/delos-backend` path (or use the Arch command).
Use a new owner-private directory. This example prepares only the new profile:

```sh
mkdir -p "$HOME/.local/state/delos-backend-experimental"
chmod 700 "$HOME/.local/state/delos-backend-experimental"
"$backend" prepare-profile --output "$HOME/.local/state/delos-backend-experimental/paired.conf" --client-cert /private/client.crt --client-key /private/client.key --client-id-file /private/uniqueid --server-cert /private/paired-host.crt --server-id SERVER_UUID --host HOST_ADDRESS --app-id APP_ID --title "Exact game title"
```

The helper verifies certificate/key correspondence, refuses overwrite and writes
an owner-private one-host/one-app profile with quit-on-disconnect disabled. It
leaves original identity/pairing files untouched. Keep the resulting profile and
raw native logs private; neither belongs in Git or shared benchmark results.

## Real stream and input ownership

Run on the physical KDE session with the intended display, audio route and Xbox
controller. Use a controlled app/host; a real stream can launch or resume that app.
Start with the baseline request:

```sh
"$backend" stream --profile "$HOME/.local/state/delos-backend-experimental/paired.conf" --server-id SERVER_UUID --host HOST_ADDRESS --app-id APP_ID --title "Exact game title" --width 1920 --height 1080 --fps 60 --bitrate 20000 --codec H264 --decoder AUTO --channels 2
```

The server UUID, address/port and app ID must match the private profile. The worker
also fetches the current authenticated app list and resolves the numeric ID before
launch. No automatic termination of a different host app is performed; host conflict
is reported. The profile is a private copy per process and is cleaned after exit.

Ctrl-C or the console line `disconnect` requests stop and cleanup without a host
quit command. `--seconds N` requests a bounded-duration session for testing.
The host application normally remains running. A fresh session can resume it.

Console `gui` requests release of gameplay input. Guide or Ctrl+Alt+F10 requests a
GUI menu, but this standalone package deliberately has no Compose menu/overlay.
To resume, enter `gameplay`, then focus the native window during the client's
2-second delay. Inspect APPLIED versus FOCUS_REQUIRED/CAPTURE_FAILED. Held axes
are resynchronized; held buttons require a new press. Compositor activation cannot
be forced by this API. Actual window/capture/overlay behaviour needs physical tests.

JSON output separates lifecycle and latest metrics. STREAMING means connection +
decode + an upstream rendering submission returned, not measured panel presentation.
Audio readiness means renderer/Opus initialization, not proof of sound. Null metrics
remain unavailable. The full supported/unsupported scope is in
[implementation notes](PHASE2_IMPLEMENTATION.md).

## Developer build and verification

From the permanent repository, with the pinned cached Gson jar in
`linux-backend/build/deps/gson-2.11.0.jar` (or `DELOS_GSON_JAR` set):

```sh
linux-backend/tools/backend test
linux-backend/native/build-worker.sh --approved-experimental-worker-build
linux-backend/tools/backend native-test linux-backend/build/experimental/bin/delos-stream-worker-ipc1
```

Native compilation uses one job (never more than two). The guarded script reuses
matching objects and never writes the protected worker path. It requires the pinned
clean upstream source checkout; the optional second argument supplies its location.
After intended sources are committed, `python3 linux-backend/native/package.py`
builds uniquely named local portable/Arch/source packages and checksums. Existing
artifacts are preserved. No tool in this sequence pushes, publishes or installs.

For a source-only rebuild, the worker source archive is already fully patched and
contains recursive sources: configure it with `qmake6 CONFIG+=release
CONFIG+=disable-prebuilts /absolute/source/moonlight-qt.pro` from a separate build
directory, then `make -j1 release`. The executable is `app/moonlight`; place it under
an experimental name and create a relative-name SHA256 sidecar before SDK use.
Standalone Java sources build with javac `--release 17 --add-modules jdk.net`, the
provided Gson jar on the classpath and no Compose. The Gson source archive is also
provided for rebuilding that dependency. Keep source/build output separate.

## Physical acceptance and rollback

First verify visible moving 1080p60 video, actual hardware decoder/renderer, sound,
controller input and clean disconnect. Exercise host refusal/unreachable host,
remote termination, capture loss/regain and repeated sessions. Then run matched
standard Moonlight Qt/protected worker/experimental runs using the HD 630 procedure.
Do not infer hardware success from probe output or counters alone.

Rollback is simply stopping this client and launching the existing DELOS application
or preserved package. The experimental package never replaces its worker, settings,
launcher or GUI. AMD/NVIDIA, Steam Deck/Gamescope, HDR/AV1 and all physical performance
claims remain unverified.
