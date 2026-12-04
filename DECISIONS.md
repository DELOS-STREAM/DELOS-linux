# Linux technical decisions

Current constraints and rationale; dated implementation evidence remains in
[PORTING.md](PORTING.md). Change a decision only with evidence and within the
assigned scope. This register records existing choices, not new feature approval.

| Decision | Reason and consequence |
| --- | --- |
| Preserve Android; independent desktop Gradle build | Reuse explicit Kotlin/Compose source and asset allowlists without requiring Android SDK/NDK for desktop work. Generated copies have one maintained original. |
| Preserve DELOS UI | Android is the appearance/behavior reference. Match console navigation, focus, motion, art, fonts and blur; missing capabilities stay explicit rather than being simulated. |
| In-process engine only (2026-12-04, DELOS-linux#6) | The engine matched the official Moonlight Flatpak in the A/B (decode 0.54 vs 0.56 ms, frame wait 0.26 ms vs a 3.4 ms queue, 89.6 of 90 fps drawn, CPU 27 %), so the Moonlight Qt worker of Previews 24–32 was removed. The Flatpak stays the external reference; the worker's history stays in git. |
| One owner for fullscreen intent | F11, Settings and session launch must share the saved preference. Compositor observations are transient. Reapply the saved mode when the window is shown again; maximization is not fullscreen. Preview 29 uses shared settings and EWMH; see [window mode](linux-desktop/package/linux/WINDOW_MODE.md). |
| Selective upstream review | Android updates include platform-specific policy. Fetch/review each preview, port applicable changes deliberately, preserve Linux behavior; never merge/rebase Android main blindly. |
| Bounded, serial builds | An 8 GB target needs headroom for KDE and tests. One wrapper invocation, one release Gradle worker, native jobs ≤2; retain existing heap limits and matching artifacts. |
| Publish completed development previews | Missing physical acceptance must be disclosed, but is not a gate on an otherwise completed pre-release. Never overwrite a release or claim headless output establishes physical acceptance. |
| Documentation has named owners | AGENTS is policy/index, PROJECT_STATE is current readiness, BUGS is active defects, TESTING is procedures/environment, HANDOVER is session continuation, RELEASE_PROCESS is distribution guidance. PORTING remains the dated evidence ledger; other files link to it. |

The maintainer's explicit Linux workflow authorizes tracked state/handover notes
and development pre-releases with physical tests pending. Those instructions
take precedence for this branch over Android engineering rules that prohibit
tracked internal work notes or require Android-device release validation. Keep
the notes concise, free of credentials and consistent with actual evidence.

No cache/daemon defaults are changed by the 2026-12-02 audit. Measurements and
candidate improvements are in [the build audit](docs/LINUX_BUILD_PERFORMANCE.md).
