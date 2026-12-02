# Linux build performance audit

Evidence date: 2026-12-02, on the [documented Intel/8 GB host](../TESTING.md).
Scope: inspection plus four serial offline Gradle probes; no application/native
compilation, full test rerun, packaging or build-default change. The checkout
contained the unfinished Preview 29 draft described in
[PROJECT_STATE.md](../PROJECT_STATE.md).

## Current behavior

| Area | Finding from the desktop build |
| --- | --- |
| Isolation/toolchain | Separate wrapper/project and `.gradle-linux` dependency cache; Gradle 9.7.0, Kotlin 2.4.21, Compose 1.12.2, JDK 17. Android SDK is not involved. Versions are pinned in desktop build/wrapper files. |
| Resources | `org.gradle.jvmargs`: 1536 MiB heap, 512 MiB metaspace. Workers default to 2, parallel projects off; releases override to 1. Tests use 768 MiB, one fork. Keep these limits. |
| Kotlin | `kotlin.incremental=true`, compiler in-process. Source/test `Sync` tasks have explicit allowlists. Incremental compilation and ordinary up-to-date avoidance already exist; build caching is a separate mechanism. |
| Daemon | `org.gradle.daemon=false`; release commands also use `--no-daemon`. Logs confirm a fresh single-use daemon to honor JVM options, so this still pays JVM startup cost. |
| Caches/downloads | Project does not enable task-output or configuration caching; no remote build cache configured. Existing wrapper/dependency cache serves offline work. No new dependency download occurred in these probes. Full dependency resolution was not exercised. |
| Native reuse | Core configuration/build tasks declare sources/outputs; adapters declare source files and two library outputs. `configureSdlController` has no declared inputs/outputs and therefore runs when scheduled. Adapter declarations omit the smoke executable and some toolchain/linked-library inputs. Audit these before introducing more skipping/caching. |
| Worker/PyroWave | Normal resource bundling verifies the pinned worker, without depending on its opt-in rebuild task. Keep verification. PyroWave native outputs are preserved separately; no reason to rebuild them for docs/shell work. |
| Packaging | One final invocation can share tests/JAR/runtime/tar/checksum dependencies. `prepareLinuxLauncher` mutates the app image but declares only its launcher output, although it also writes Java/diagnostics. SHA tasks read whole archives into memory. Arch packaging copies/extracts the portable output instead of compiling the app again. |
| Existing guidance | Historical RELEASE_NOTES/PORTING commands include `clean`/two-worker invocations. They are historical evidence, superseded operationally by [RELEASE_PROCESS.md](../RELEASE_PROCESS.md) and its checklist. |

Build-cache behavior and the distinction from up-to-date checks follow
[Gradle's build-cache documentation](https://docs.gradle.org/current/userguide/build_cache.html).
Kotlin supports incremental compilation and Gradle caches; that does not establish
compatibility of custom release tasks. See
[Kotlin compilation/caches](https://kotlinlang.org/docs/gradle-compilation-and-caches.html).

## Measurements and limits

Wall time was measured with Python `time.monotonic()` around the wrapper process.
Every probe used `--offline --console=plain --no-daemon --max-workers=1`.
The worker probe task is named `verifyPinnedPreview27Worker` but verifies the
approved Preview 26 binary. Host build-process inspection and the wrapper lock
showed no competing build. An initial `/usr/bin/time` attempt exited 127 before
Gradle started because that optional utility is absent; no package was installed.

| Probe, in order | Wall time | Result |
| --- | ---: | --- |
| `verifyPinnedPreview27Worker --no-configuration-cache` | 40.12 s | Exit 0; existing worker SHA verified |
| Same task with `--configuration-cache`, first use | 22.89 s | Exit 0; cache stored |
| Same task with `--configuration-cache`, second use | 6.71 s | Exit 0; cache reused |
| Release graph below, `--configuration-cache --dry-run` | 11.57 s | Exit 1; three serialization problems; no task actions executed |

Release graph probe (same common flags):

```sh
./linux-desktop/gradlew test jar createDistributable writeLinuxTarChecksum packagedRuntimeSmoke \
  --configuration-cache --dry-run -x buildNativeAdapters -x buildMoonlightQtWorker \
  --offline --console=plain --no-daemon --max-workers=1
```

Failure identifies `packageLinuxTar`, `prepareLinuxLauncher` and
`writeLinuxTarChecksum`: unsupported captured Gradle script references. Cache
entry was discarded. Review their action closures and pass declared properties
or local immutable values instead of capturing the script/project, following
[Gradle's configuration-cache requirements](https://docs.gradle.org/current/userguide/configuration_cache_requirements.html).
Do not switch problems to warnings, suppress checks or enable the cache globally.
A successful checksum task does not establish full-test/release compatibility.

These are single observations in sequence; filesystem/JVM warm-up and different
work invalidate a causal percentage speedup claim. No sustained memory/CPU
measurement or full-build cache benefit was established. Local probe logs/JSON
are in `/tmp/delos-workflow-audit-20261202`; Gradle's generated failure report is
under `linux-desktop/build/reports/configuration-cache`. Neither belongs in Git.

Prior measured release evidence, not rerun here: PORTING records Preview 27
Gradle 201.67 s + Arch packaging 20.65 s; Preview 28 Gradle 3m43s + Arch 16s.
Those runs used native reuse and are not directly comparable to checksum probes.

## Safest improvements, in priority order

| Priority | Recommendation | Benefit estimate / validation needed |
| --- | --- | --- |
| 1 — use now | Targeted tests during development, no app builds for docs, one coordinated final release invocation; keep caches/rollback packages and avoid routine clean/refresh/rerun flags. | Avoids whole unnecessary compilation/package runs; prior release runs cost several minutes. Savings depend on work avoided, not a measured optimization of those builds. Full release checks remain mandatory. |
| 2 — focused future build task | Correct native task inputs/outputs and launcher output ownership before stronger caching; preserve ABI/toolchain/system-library invalidation. | Expected fewer no-change CMake/configuration steps and safer reuse; duration not measured. Do not mark arbitrary Exec/native outputs cacheable or bypass checksum gates. |
| 3 — controlled experiment | Test local `--build-cache` on changed Kotlin/test tasks, then confirm `FROM-CACHE` and output correctness in an isolated scratch build. Retain incremental compilation. | Potentially saves recompilation after branch/worktree changes; little extra benefit when already UP-TO-DATE. No hit rate or time saving measured. Avoid remote-cache setup in this session. |
| 4 — after task fixes | Remove the three confirmed configuration-cache blockers; repeat strict dry run, then test execution and final packaging under a fresh artifact name. Validate store and reuse. | Small-task reuse observed at 6.71 s; complete-build benefit unknown. No global enablement yet. |
| 5 — optional dev benchmark | Compare `--daemon` for repeated short development iterations with matched JVM arguments and measured memory pressure; retain serial builds and one release worker. | May remove repeated JVM startup/JIT cost; not measured here. An 8 GB KDE machine needs headroom. Keep release defaults until validated. [Daemon behavior](https://docs.gradle.org/current/userguide/gradle_daemon.html). |
| 6 — later packaging work | Stream archive hashes, review declared image outputs, and reuse unchanged worker-source content only with exact provenance checks. | Lower transient allocations and redundant archive work; timing unmeasured. Keep full license/source/checksum and extracted-runtime checks. |

Do not increase native jobs above two, enable parallel release builds, upgrade
dependencies, rebuild the worker, clean caches, or weaken tests to seek speed.
Revisit performance with one bounded, explicit hypothesis per task. Preserve
the first failure and its command; do not repeat expensive full builds merely
to obtain a timing number.
