# DELOS Linux development workflow and build optimisation — final audit report

Audit date: **2026-12-02**. This report records the completed audit and its
verified results. Saving this report does not resume development, run builds or
change application code. The linked project documents remain the owners of
current instructions and status; this report is a dated snapshot.

## Outcome

The persistent development workflow is established and its documentation was
committed and pushed to the official Linux repository. The audit preserved the
existing Preview 29 draft, identified its remaining verification work, checked
the published release and physical environment, and measured bounded build-cache
probes without compiling or packaging the application.

Preview 29 remains unfinished and unpublished. Preview 30 was not started.
Build defaults, Android sources, native libraries and the pinned streaming
worker were not changed. No system packages were installed or system
configuration changed, and no new physical acceptance test was performed.

## Repository and release status

| Item | Verified audit result |
| --- | --- |
| Development branch | `linux-native`, preserved throughout |
| Application baseline | Preview 28, `ae75b5aab40c524bbe609bcca4507d6e63d792df` |
| Final workflow documentation HEAD | `409f47a72f6caf9da9ee35d0514a0fd79c0f7bf6` |
| Android remote | `origin`: `https://github.com/DELOS-STREAM/DELOS-android.git` |
| Official Linux remote | `linux`: `https://github.com/DELOS-STREAM/DELOS-linux.git` |
| Other local branches | `main` at `64106b84e`; `preview-23-rollback` at `77f1091b2`; neither changed |
| Latest published Linux release | [Preview 28](https://github.com/DELOS-STREAM/DELOS-linux/releases/tag/preview-28), published 2026-12-01 17:44:54 UTC; pre-release, not draft |
| Release identity | Annotated `preview-28` tag resolves to the application baseline above; the release's `target_commitish=main` does not replace tag resolution |

All six Preview 28 assets were marked uploaded: portable package, Arch package,
worker source archive and their three SHA256 sidecars. GitHub's digests matched
all six local files, and the archive sidecars used relative filenames. The audit
did not download those assets again.

The release lacks an explicit DELOS source archive containing recursive
submodule sources. GitHub's automatic source archive does not provide those
contents. The requirement is documented for the next completed preview;
existing releases and assets were not overwritten.

The Linux repository's open-issues API returned only dependency-update PR
[#1](https://github.com/DELOS-STREAM/DELOS-linux/pull/1), with no open bug issues.
No PR was merged. [BUGS.md](../BUGS.md) retains the detailed local defect record.

### Existing work preserved

The audit started with nine modified tracked files and eleven untracked files.
The existing AGENTS.md instructions were retained in the consolidated policy.
The other **19 pre-existing files remained byte-for-byte unchanged** and outside
the documentation commits. These include the Preview 29 implementation, tests,
packaging work, draft UPSTREAM_SYNC.md entry and two unrelated root files.
The checkout therefore remains intentionally dirty; the Git index was empty
after the documentation commits. The path inventory is in [HANDOVER.md](../HANDOVER.md).

All **18** artifacts/native files in the prior Preview 29 baseline matched their
recorded hashes. The reused Preview 26 worker remained:

```text
620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27
```

No reset, destructive cleanup, force push, tag movement or Android upstream
merge/rebase occurred.

### Preview 29 readiness

The uncommitted draft addresses fullscreen preference ownership, compositor
handoff/return and launcher symlink resolution, with related tests and packaging.
Version fields already say 29, but no Preview 29 distribution, tag or release
was found.

- Saved JUnit XML from 2026-12-01 19:17 UTC reports **163 tests, zero failures,
  errors or skips**, including fullscreen and launcher regressions. The audit
  did not rerun these tests or treat their existence as proof of every draft file.
- A saved compositor-smoke result is **exit 1**, with no diagnostic output found
  alongside it. This remains unresolved and must not be recorded as a pass.
- Release notes still lead with Preview 28. Final packaging, extracted-artifact
  verification and physical acceptance remain incomplete.

### Android upstream review

Both official remotes were fetched during the audit. The latest Android release
was [v1.6.1](https://github.com/DELOS-STREAM/DELOS-android/releases/tag/v1.6.1),
commit `05deaf74c04e58781f19933e7859ed03492482d4`.
The existing draft Preview 29 review ended at
`89cd1aff8b3c6e923e6e3b6d1d0bb48555973aa8`; the fetched tip was
`b44b1e4a38e35f9dc62683c420206a4cfe230c96`.
The intervening commit changed Discord-bot issue tracking and its tests only.
Its diff was reviewed and no Linux integration applied. The draft synchronization
entry was preserved. Resume the required fetch/review process before any future
preview fix or compilation; this audit did not create a new preview.

## Persistent documentation delivered

Existing documentation was reviewed before creating the new guides. Information
ownership and links reduce the need to reread the historical PORTING ledger.

| File | Change and purpose |
| --- | --- |
| [AGENTS.md](../AGENTS.md) | Consolidated permanent constraints, task-specific reading map and mandatory workflow |
| [ARCHITECTURE.md](../ARCHITECTURE.md) | Created component map and boundaries between Android, Compose shell, protocol, persistence, worker and native adapters |
| [PROJECT_STATE.md](../PROJECT_STATE.md) | Created current readiness, published baseline, upstream audit and priorities |
| [BUGS.md](../BUGS.md) | Added current triage, reproductions and failed approaches; explicitly distinguished historical native experiments from default-worker results |
| [DECISIONS.md](../DECISIONS.md) | Created concise decision register with reasoning and consequences |
| [TESTING.md](../TESTING.md) | Created targeted procedures, verified environment, evidence standards and physical acceptance list |
| [HANDOVER.md](../HANDOVER.md) | Created session continuation, preserved-work inventory and next assigned steps |
| [RELEASE_PROCESS.md](../RELEASE_PROCESS.md) | Created build/publication guidance linked to the existing checklist, including source assets and upload verification |
| [docs/LINUX_BUILD_PERFORMANCE.md](LINUX_BUILD_PERFORMANCE.md) | Created detailed build findings, measurements, limitations and ranked recommendations |
| [PORTING.md](../PORTING.md) | Added dated audit evidence, validation and verified documentation delivery |
| [linux-desktop/README.md](../linux-desktop/README.md) | Added current-state entry points and replaced duplicated build commands with procedure links |

Future agents start with AGENTS, PROJECT_STATE and HANDOVER, then read only the
sections and source files relevant to their assignment. The permanent sequence
is: read relevant guidance; inspect repository/build state; establish scope and
acceptance; investigate root cause; review failed approaches; implement focused
changes; run relevant regressions; update documentation; update handover; review,
commit and push authorized changes; publish completed previews; identify pending
physical tests and stop after publication for maintainer testing.

## Hardware and software context

These are dated observations from the audit, not a new streaming benchmark.

| Item | Recorded evidence |
| --- | --- |
| Computer | DMI confirmed HP ProDesk 400 G4 SFF |
| CPU | Intel Core i5-7500 @ 3.40 GHz |
| Memory | 8 GB physical-machine context; `/proc/meminfo` reported 8,012,744 KiB usable |
| Graphics | Intel HD Graphics 630, PCI `8086:5912`, kernel driver `i915`; no NVIDIA display device found |
| OS | CachyOS rolling, x86_64, kernel `7.3.5-2-cachyos` |
| Desktop | KDE Wayland session; installed Plasma/kwin `6.8.3-1.1` |
| Graphics packages | Mesa `3:26.3.1-5`, libva `2.24.1-1.1`, intel-media-driver `26.3.5-1.1` |
| Java | OpenJDK 17 package `17.0.21.1.u2-1`; default Java resolves to JDK 17 |
| Controller/display | Maintainer's Xbox Elite Series 2 and 4K TV; no Xbox device enumerated during the audit; connection, panel mode and refresh were not verified |
| Streaming reference | Installed system/stable Moonlight Flatpak 6.2.0, KDE runtime 6.11; smooth playback is maintainer-reported, not newly measured |

Standard Moonlight Flatpak remains the streaming-performance reference. Android
DELOS remains the reference for UI appearance and behavior.

## Build performance findings

The desktop build is independent of the Android SDK and uses its own wrapper
and `.gradle-linux` cache: Gradle 9.7.0, Kotlin 2.4.21, Compose 1.12.2 and JDK 17.

| Area | Finding |
| --- | --- |
| Incremental compilation | Kotlin incremental compilation is already enabled, with in-process compilation and explicit shared-source/test allowlists |
| Task-output caching | Not enabled by project configuration; no remote build cache configured. Ordinary up-to-date reuse already works separately |
| Configuration caching | Checksum-task storage/reuse succeeded; the release graph has three confirmed serialization blockers |
| Daemon use | Persistent daemon disabled; logs show a single-use daemon still starts to honor JVM settings |
| Resource limits | 1536 MiB Gradle heap, 512 MiB metaspace, 768 MiB test heap; tests use one fork. Gradle defaults to two workers, releases use one; native compilation stays at most two jobs |
| Native reuse | Existing libraries and worker are reusable. `configureSdlController` lacks declared inputs/outputs; adapter declarations omit the smoke executable and some linked-library/toolchain inputs |
| Dependencies | Existing caches served all offline probes. Full dependency resolution was not exercised; repeated unnecessary downloads were not demonstrated |
| Clean/repeated builds | Some historical commands include `clean`; current guidance supersedes these with targeted work and reuse. No clean or application build was run during the audit |
| Parallelism | One wrapper invocation at a time, enforced by the checkout lock; parallel projects disabled. Raising concurrency is not recommended for this machine |
| Packaging | Arch packaging reuses portable output. Launcher preparation modifies more files than it declares as outputs; checksum tasks read entire archives into memory |
| Test scope | Class filters reduce test execution, but `test` still has native dependencies and may compile tests. Exclusions require matching-source/binary evidence |

### Measured results

The following probes ran during the original audit, not while saving this report.
They were serial and offline, with one Gradle worker and no application/native
compilation or packaging. Wall time used Python `time.monotonic()` around the
wrapper. Common flags were `--offline --console=plain --no-daemon --max-workers=1`.

| Probe | Wall time | Actual result |
| --- | ---: | --- |
| `verifyPinnedPreview27Worker --no-configuration-cache` | 40.12 s | Exit 0; pinned worker verified |
| Same task with `--configuration-cache`, first use | 22.89 s | Exit 0; cache stored |
| Same task with `--configuration-cache`, second use | 6.71 s | Exit 0; cache reused |
| Release task graph with `--configuration-cache --dry-run` | 11.57 s | Exit 1; three serialization problems; no task actions executed |

The release-graph blockers are `packageLinuxTar`, `prepareLinuxLauncher` and
`writeLinuxTarChecksum`, which capture unsupported Gradle script references.
Gradle discarded that cache entry. Do not enable configuration caching globally
or downgrade these failures to warnings. Exact commands and supporting technical
references are in the build audit.

These single observations include order/warm-up effects and different work;
they do **not** establish a causal percentage improvement or full-build speedup.
No sustained memory/CPU measurement, daemon comparison or task-output cache hit
rate was established. An initial timing attempt stopped before Gradle because
`/usr/bin/time` was absent; Python supplied timing without installing packages.

For context only, prior PORTING evidence records Preview 27 at 201.67 s for
Gradle plus 20.65 s for Arch packaging, and Preview 28 at 3m43s plus 16s.
Those release runs were not repeated and are not comparable to checksum probes.

### Recommended improvements and estimated benefits

| Priority | Recommendation | Expected benefit and evidence limit |
| --- | --- | --- |
| 1 | Use targeted development checks, preserve caches/artifacts, avoid routine clean/refresh/rerun flags, and coordinate final release tasks in one invocation | Avoiding an unnecessary full release build can avoid several minutes of work, based on historical durations; this is avoided work, not a measured faster build |
| 2 | Correct native inputs/outputs and launcher output ownership, retaining toolchain/ABI/library invalidation | Fewer redundant configuration steps and more reliable reuse expected; time saving unmeasured |
| 3 | Experiment with local build caching on eligible Kotlin/test tasks and verify `FROM-CACHE` plus output correctness | May avoid recompilation across branch/worktree changes; no measured hit rate or saving, and limited benefit for already up-to-date tasks |
| 4 | Fix the three configuration-cache blockers, then validate strict storage/reuse and final packaging under a new artifact name | Small-task reuse demonstrated; complete-build benefit remains unknown |
| 5 | Compare persistent daemon use for repeated development iterations while measuring memory pressure | May reduce JVM/JIT startup overhead; unmeasured, and the 8 GB desktop needs headroom |
| 6 | Stream archive hashes and review safe reuse of unchanged worker-source content | Potentially lower temporary allocations/archive work; unmeasured and subject to exact provenance checks |

These are recommendations for separately scoped work. None was implemented by
changing build defaults. Reliability, invalidation correctness, licensing,
checksums and extracted-package tests take precedence over speed. The pinned
worker must not be rebuilt without explicit maintainer approval.

## Existing problems and pending acceptance

The main unresolved work is Preview 29's compositor-smoke failure and physical
fullscreen behavior, followed by verification of its symlink launcher fix in
both extracted package formats. Other active items include controller focus
acceptance, GoldenEye/Cemu Windows process attribution, reboot-cold startup and
incomplete UI features: SteamGridDB/IGDB, wide/animated art, full per-game settings,
stream menu/keyboard and PyroWave/SGSR integration.

Historical JNI/Compose/SDL rendering problems must remain distinct from the
default worker, whose Preview 25/26 gameplay was maintainer-verified. Decode
counters, changing RGB samples and Compose draw callbacks do not prove visible
panel presentation. An application title or artwork alone does not prove the
wrong app ID was launched. These failed/inconclusive approaches are recorded in
BUGS.md so future work can select a discriminating test before modifying code.

Physical tests still pending for Preview 29 are:

1. Menu and `/usr/bin` launch on KDE/4K TV, with fullscreen hiding the panel/title bar.
2. F11 and Settings in both modes, an unrelated setting edit, fresh restart and
   reboot-cold startup, confirming persisted intent and timing.
3. Real worker launch/disconnect/error return in both modes, restoring shell
   bounds and focus; Alt-Tab and repeated sessions.
4. Xbox D-pad/stick/A/B across discovery updates, hosts, library, settings and
   dialogs; pairing retention, Ethernet/Tailscale discovery and audio.
5. GoldenEye/Cemu host attribution, sustained 1080p60 VA-API/EGL gameplay against
   the Moonlight Flatpak reference and clean shutdown.

Steam Deck, other GPUs, other compositors, multiple monitors and other
distributions remain unverified. No physical pass is claimed by this report.

## Validation and Git delivery

The audit's whitespace checks passed for both working and staged documentation.
The repository Markdown checker passed for all **11** intended documentation
files, with no broken relative links/anchors or structure warnings. The final
delivery-record changes passed their targeted checks as well.

| Commit | Purpose and verified delivery |
| --- | --- |
| `c813ccfdeed4a843056716d5daf8d04e6fd1fcf5` | Established workflow documentation and build audit; pushed to official `linux`/`linux-native`; GitHub branch API matched |
| `409f47a72f6caf9da9ee35d0514a0fd79c0f7bf6` | Recorded verified delivery and handover detail; pushed to the same branch; final GitHub SHA and local remote-tracking ref matched HEAD |

Only the intended Markdown files were committed. No other branch or tag was
pushed, and no release was created by this documentation-only milestone.
The clone lacked Git author configuration; command-local options reused its
established `Codex <codex@localhost>` identity without changing configuration.
These two commits describe the completed audit delivery and predate this
standalone report. This report is the requested documentation-only follow-up.

## Recommended next focused task

On the maintainer's next development assignment, capture Preview 29's compositor
smoke assertion/stderr and establish the failure's root cause before another
fix. Preserve the streaming worker and keep the scope to window/preferences/
launcher behavior. Then complete the relevant regressions, release notes,
recursive-source packaging and extracted-artifact checks.

Publish Preview 29 only when that development preview is complete, as a new
official pre-release with packages, corresponding sources, checksums, known
issues, automated results and explicit pending physical tests. Missing physical
acceptance does not block a completed development pre-release. After successful
publication, stop for maintainer physical testing. Do not start Preview 30
without a new instruction. No such development was started while saving this report.
