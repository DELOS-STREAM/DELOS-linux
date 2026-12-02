# Current Linux project state

Updated 2026-12-02 for Preview 29. Current continuation: [HANDOVER.md](HANDOVER.md).
Dated commands/results: [PORTING.md](PORTING.md); defects: [BUGS.md](BUGS.md).

## Preview 29 development checks complete; publication next

- Branch `linux-native`; official `origin` Android and `linux` Linux remotes
  preserved. Previous public baseline is [Preview 28](https://github.com/DELOS-STREAM/DELOS-linux/releases/tag/preview-28)
  at `ae75b5aab40c524bbe609bcca4507d6e63d792df`.
- Preview 29 retains the existing shared-settings/EWMH/launcher draft. F11 and
  Settings share saved intent; the shell waits for iconify acknowledgement before
  restoring after fast worker failure. Launchers resolve canonical paths.
- Targeted tests: 14 pass. Full Linux suite: 163 pass, no failures/errors/skips.
  Portable and Arch extracted runtime checks pass: executable modes, real Java
  ProcessBuilder, root/bin diagnostics, temporary usr/bin links/PATH, JNI/core/SDL
  and embedded pinned worker checksum. Virtual KWin checks pass against final
  packaged JARs, including immediate return in both modes.
- The old compositor exit `1` lacks stderr and predates the current source/JAR.
  Its exact assertion remains unknown. A control now reproduces immediate
  restore leaving KWin Iconic/HIDDEN; the existing adapter passes that regression.
- Portable, Arch and corresponding worker source archives exist with relative
  SHA256 sidecars. Next: commit reviewed sources/docs, generate and verify the
  exact committed recursive DELOS source archive, publish a new Preview 29
  pre-release and verify remote tag/assets. No release is claimed yet.
- Android refresh reviewed through `b44b1e4a38e35f9dc62683c420206a4cfe230c96`;
  release remains 1.6.1. Discord-only delta has no applicable client fix. See
  [UPSTREAM_SYNC.md](UPSTREAM_SYNC.md).
- All 18 previous rollback/native baseline hashes match. Worker SHA remains
  `620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27`.
  No native/worker rebuild, Android changes or sibling-project changes.

## Pending acceptance and preserved work

Physical KDE/4K TV launch/fullscreen, restart/reboot persistence, real worker
normal/error return and focus, Xbox navigation, pairing/discovery/audio,
GoldenEye/Cemu identity and sustained 1080p60 VA-API/EGL remain pending under
[TESTING.md](TESTING.md#evidence-and-acceptance). Virtual compositor assertions
are not physical gameplay acceptance. Other GPUs/compositors, multi-monitor and
Steam Deck are untested. Stop after publication; no Preview 30 is authorized.

Preserve unrelated untracked root files `FINAL_REPORT.md`, `treaming diagnostics`
and `eac0d76f (build(linux): package streaming diagnostics). The working tree is clean.`.
They are not release inputs and must not be staged. Prior packages remain intact.
