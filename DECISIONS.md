# Linux technical decisions

Current constraints and rationale; dated implementation evidence remains in
[PORTING.md](PORTING.md). Change a decision only with evidence and within the
assigned scope. This register records existing choices, not new feature approval.

| Decision | Reason and consequence |
| --- | --- |
| Preserve Android; independent desktop Gradle build | Reuse explicit Kotlin/Compose source and asset allowlists without requiring Android SDK/NDK for desktop work. Generated copies have one maintained original. |
| Preserve DELOS UI | Android is the appearance/behavior reference. Match console navigation, focus, motion, art, fonts and blur; missing capabilities stay explicit rather than being simulated. |
| Backend Phase 2 preparation | Explicit user request relocates the local worktree permanently and authorizes interface review/planning only. API 1 remains implemented; API 2/IPC 1 are proposals, not approval. No GUI change, protected worker rebuild, push or publication. [Plan](docs/backend/PHASE2_PLAN.md). |
| Local backend Phase 1 | Explicit 2026-12-02 user assignment permits a separate local branch, GUI-free orchestration extraction and a proposed versioned interface. No worker rebuild, official push or release before interface agreement. [Specification](docs/backend/ARCHITECTURE.md). |
| Separate worker process | The pinned Moonlight-derived worker isolates native presentation/audio/input lifetime from Compose/Skiko. Earlier JNI/Compose experiments did not prove sustained visible playback. Preserve both native implementations; the sibling Moonlight checkout is reference only. |
| Reuse verified Preview 26 worker | Physical baseline and reproducible packaging outweigh speculative media changes. Exact SHA and rebuild authorization rule are in [AGENTS.md](AGENTS.md); provenance in [worker source record](linux-desktop/native/MOONLIGHT_WORKER_SOURCE.md). |
| One owner for fullscreen intent | F11, Settings and session launch must share the saved preference. Compositor observations, minimization and handoff are transient. Reapply saved mode after normal/error worker exits; maximization is not fullscreen. Preview 29 uses shared settings and EWMH; see [window mode](linux-desktop/package/linux/WINDOW_MODE.md). |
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
