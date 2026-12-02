# Linux window mode

## Behavior

Fullscreen fills the selected monitor without a title bar or Plasma panel.
The bundled JDK 17 shell runs through XWayland on KDE Wayland. Preview 29 sends
`_NET_WM_STATE_FULLSCREEN` ADD/REMOVE client messages to KWin after the shell
window maps. KWin owns the fullscreen bounds, decorations and restoration of
the floating window. DELOS does not change the monitor's display mode.

Compose/Skiko 0.150.2 delegates Linux fullscreen to AWT's
`GraphicsDevice.fullScreenWindow`. AWT can simulate fullscreen when exclusive
fullscreen is unavailable. The new desktop adapter requests compositor-managed
fullscreen directly instead of treating that AWT flag as proof of fullscreen.
See [Skiko's implementation](https://github.com/JetBrains/skiko/blob/v0.150.2/skiko/src/awtMain/kotlin/org/jetbrains/skiko/PlatformOperations.kt)
and the [EWMH specification](https://specifications.freedesktop.org/wm/latest/ar01s05.html).

F11 toggles the mode on key release. The Display mode setting and F11 update the
same `DesktopSettingsModel`, so an unrelated settings edit cannot overwrite an
F11 choice with an old value. The existing atomic XDG `desktop.properties` store
persists `fullscreen=true/false`. A missing value defaults to fullscreen;
explicit windowed preferences survive upgrades. `--fullscreen` overrides the
saved mode for that launch; it does not save by itself. A subsequent user change
saves the current settings, including the mode.

Once the bundled worker starts, the shell minimizes. After the worker has closed,
the shell restores, requests focus and reapplies its preferred mode, even when
that preference has not changed. The same cleanup handles normal disconnect,
host termination, cancellation and launch errors. Transient minimization and
compositor observations never write preferences. No worker or media code changes.

The launcher resolves its canonical file path before finding `lib/runtime/bin/java`
and `lib/app`. This covers direct portable launch, `/usr/bin/delos-linux-preview`,
user-local symlinks, relative symlink chains and launch through `PATH`.

## Code and dependencies

- `DesktopSettingsModel.kt`: shared preference model.
- `LinuxWindowMode.kt`: mapping, minimization and return lifecycle; bounded
  mapping retries on the AWT event thread.
- `X11Fullscreen.kt`: EWMH client messages through JNA 5.6.0. This desktop-only
  dependency uses the system `libX11` already required by the Arch package.
- `package/linux/delos-linux-preview.sh`: canonical launcher resolution.

JNA's unmodified Maven JARs contain their original license notices and complete
Apache-2.0 text. [JNA_NOTICE.txt](JNA_NOTICE.txt) records provenance and hashes.

## Verification

The Linux suite covers F11/settings persistence across a new store/model,
unrelated settings changes, failed writes, fullscreen/windowed worker returns,
failed launch cleanup and native Xlib message layout. Launcher tests exercise
direct, absolute and relative symlinks, `PATH`, spaces and argument preservation.
The packaged runtime smoke additionally launches real bundled Java through a
temporary `usr/bin` symlink, without installing anything.

With a graphical KDE session and JDK 17, the automated compositor check is:

```sh
java -Xmx256m -Dskiko.library.path="$app/lib/app" -cp "$app/lib/app/*" linux-desktop/tools/FullscreenSmoke.java
```

`app` is an extracted portable image or the extracted Arch image's
`opt/delos-linux-preview`. The tool opens a temporary window, checks KWin's
fullscreen atom, full-monitor bounds, zero decoration extents, return to the
floating size, and simulated worker handoff/return in both modes. It also checks immediate worker failure in both modes, waiting for an actual
deiconify event. `--reproduce-immediate-restore` bypasses the adapter for this
transition and demonstrates the late-iconify race (expected failure). It does not
stream. Recorded results belong in PORTING.md.

### Physical acceptance after publication

1. Launch using the application menu and `/usr/bin/delos-linux-preview`. Confirm
   the bundled-runtime error is gone and fullscreen hides the panel/title bar.
2. Toggle F11, change an unrelated setting, exit normally and restart. Check
   both Windowed and Fullscreen choices; repeat using Settings → Display mode.
3. Start gameplay and disconnect. Confirm the library returns in the chosen
   mode with controller focus. Repeat in both modes, including a failed launch.
4. Check 4K TV scaling, Alt-Tab, multiple monitors if available, and repeated
   connect/disconnect cycles. Verify existing gameplay/audio/controller behavior.

Physical TV/controller/gameplay acceptance, multiple monitors and other
compositors remain pending. An automated KWin state check is not physical
acceptance. Stop development after publishing Preview 29 for these tests.
