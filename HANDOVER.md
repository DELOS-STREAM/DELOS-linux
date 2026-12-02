# Linux session handover

## 2026-12-02 — Preview 29 publication recovered and verified

Preview 29 was already published when this continuation began; the previous
handover was stale. Release: https://github.com/DELOS-STREAM/DELOS-linux/releases/tag/preview-29
at `b508183fb1e4ae09362429e3cf616e6170c013b3`. Remote linux-native and annotated
tag resolve to that exact commit. Pre-release is public/non-draft. All eight
asset sizes/digests match local bytes; downloaded checksum sidecars verify the
four archives. Source verification records 3,465 exact committed blobs/modes.

Existing evidence rechecked: 163 JUnit tests, zero failures/errors/skips; both
package runtime checks and virtual KWin normal/immediate-error restoration pass.
No repeated build/test run or media/worker changes. See PORTING.md for commands
and PROJECT_STATE.md for current state. Android now has 1.6.2; reviewed delta is
Android shader class loading and Discord/release metadata, with no Linux fix.

Next action is maintainer physical acceptance under TESTING.md: KDE TV/fullscreen,
restart persistence, real disconnect/error return/focus, Xbox navigation, audible
audio and sustained Intel HD 630 VA-API/EGL gameplay. These remain pending; no
physical performance or controller acceptance claimed. Do not begin Preview 30.

Preserve unrelated untracked FINAL_REPORT.md, `treaming diagnostics`, and
`eac0d76f (build(linux): package streaming diagnostics). The working tree is clean.`.
Pinned worker and rollback packages remain untouched.
