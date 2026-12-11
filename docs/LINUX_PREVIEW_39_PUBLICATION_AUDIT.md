# Preview 39 publication audit

## Final archive privacy correction

Rebuild 3 exposed a Python test bytecode cache copied from package/linux, retaining
a local co_filename path. Preserve that candidate; it is not publishable. The
portable task now excludes all __pycache__ directories and .pyc/.pyo files. The
shared portable/Arch smoke check inspects archive membership before extraction
and rejects Python build caches. This closes an additional confirmed privacy
defect without recompiling application/native code or repeating upstream tests.
Final packages must use a new rebuild directory. Native/GCC/Rust source archives
from rebuild 3 passed independent streaming verification of all 350 curated files
and all 916 crate hashes; those unchanged assets can be reused.

## Accepted source replacements — current

Zstd upstream fullbench, fuzzer, zstreamtest and playTests all passed. The latter
three completed in 1086.63 seconds; fullbench took 143.20 seconds in the original
invocation. No passed test was repeated. Zstd and libgomp now pass complete
versioned export preservation, private-path absence, SONAME/dependency checks,
and C OpenMP reduction/tasks/locks plus a Fortran parallel-reduction check.
The rebuilt libgomp requires only libc. No unsupported device/offload pass is claimed.

The rejected OpenMP attempts omitted Fortran wrappers because standalone configure
uses GFORTRAN, not FC alone. The accepted build uses matching privately extracted
Fortran tools and the existing host linker plugin; no system installation occurred.
The actual recipe is `linux-desktop/package/flatpak/build-reviewed-native.py`.
It uses the authenticated unpatched GCC base and independently publisher-verified
Zstd 1.6.0 source. Neither unresolved original input is relabeled verified.

143 JVM/Skia notice files are integrated through the common runtime resources.
The Flatpak packager accepts only the two reviewed source replacements, checks
source/recipe/binary digests, baseline identity, ABI exports and dependencies.
Fifteen packaging regressions pass. Standard SPDX texts are retained alongside
package-specific native notices. Final artifact/source packaging and checks remain
pending; publication is still held and no remote writes have occurred.

## Previous resumed compliance checkpoint (superseded where noted)

Publication remains held. The original privacy failure has been fixed in the
rebuilt candidates; the historical findings below describe sealed original
artifacts and do not override this checkpoint. No remote push, tag, upload or
publication has occurred.

- Native prefix mapping is committed as `d42928ac1`; the full required-GPU suite
  passed 674 tests with one HDR-window skip and zero failures/errors.
- Source-commit validation is committed as `e1be9ff65`. Static Rust attribution
  handling is committed as `17accc655`; thirteen packaging regressions pass.
- Rebuilt portable/Arch assets live under `linux-desktop/build/distributions/preview39-rebuild1`.
  The notice-enriched Flatpak and associated assets are under `preview39-rebuild2`.
  Original Preview 39 and all rollback packages remain preserved.
- Rebuild 2 independently imported to OSTree
  `1ffc8f885d1ce0ab77d99505227f13879651640872a855ebc9db65486db4cd24`.
  Runtime, 800p codec controls and unchanged strict GPU checks pass: 240 measured
  GPU deliveries/draws, zero CPU mappings/transfers, available-to-draw p95 1.34 ms.
  All 916 crate notice collections and 132 native-library hashes were checked.
- All 132 copied native libraries match their exact signed distribution archives
  across 102 packages. Of the 103 audited recipes including OpenJDK, 102 now
  match their authenticated recipe hashes. The remaining original Zstd recipe
  hash is `eef3d7ba40391e893a20e64f2f6c3a5c93e452983c5c2da15a2bfbfd2cc2e3cf`.
- The four apparent Git-source checksum failures were audit-helper errors:
  makepkg disables export-ignore/export-subst through info/attributes. Applying
  that exact canonicalization makes all four original declared hashes pass.
- The unavailable libasyncns commit was recovered through a mirror and accepted
  only after matching its original declared source checksum. The exact compiled
  public-suffix dataset also matches the library's embedded source SHA1.
- OpenJDK source, recipe and supporting files are authenticated; a fresh runtime
  was constructed from verified signed JDK modules. No whole-JDK bit-for-bit
  reproducibility claim is made for generated java.lang.invoke classes.

### Exact remaining requirements

1. Finish the isolated source builds of Zstd and libgomp, preserve ABI exports,
   validate functionality and absence of private build paths, and publish their
   actual build recipes/source inputs. The old GCC compiler patch named
   `gcc-16-52cd02606b90.patch` still does not match its declared SHA256
   `838e14d4ef76079107a5373316598025915eaf747a10522ec9f8842125ca9a8e`.
   Neither an approximate patch nor the unrecovered original Zstd recipe may be
   represented as verified. Same-version replacement builds are not accepted yet.
2. Integrate verified replacement libraries and their complete source/license
   records into a new immutable Flatpak candidate; the currently tested rebuild 2
   still contains the original distribution libraries.
3. Finish the JVM/native-Skia notice supplement: versioned kXML MIT, Skiko,
   JBR API, AtomicFU and JSON material has been collected privately. Skia's exact
   release archive matches its publisher digest, and revision-pinned notice
   material for all 46 declared native dependencies is collected. These materials
   are not yet integrated into all three final package formats.
4. Assemble and verify the complete distributable source offering, including
   rebuilt native components, the exact PSL dataset and checksum-pinned static
   Rust sources. Retain all required notices and exact recipe/source identities.
5. Repeat checks on the final changed artifacts, refresh release notes and
   handover, commit reviewed changes, then reverify remote permissions/ref ancestry
   and publish experimental Preview 39 with latest disabled. Verify every uploaded
   asset against its local digest. Physical performance, recovery, Deck and HDR
   acceptance remain pending; recovery is **No deliberate change / unsure**.

The source-build interruption left Zstd's fullbench passed (143.20 seconds),
with the remaining three tests incomplete. Resume only unfinished tests before
library acceptance. Build outputs are isolated in
`linux-desktop/build/verified-native-rebuilds39`; audit material and private logs
remain in `linux-desktop/build/release39-compliance`. Never upload those directories
wholesale. Machine-readable evidence is in
[the dependency audit](LINUX_PREVIEW_39_DEPENDENCY_AUDIT.json).

## Original pre-remediation audit (historical)


Publication is **held**. The maintainer authorized the reviewed Preview 39 push
and experimental pre-release on 2026-12-11, conditional on privacy, source and
redistribution checks. Those checks are not all satisfied. No push, tag, draft,
asset upload, merge or release was performed by this audit.

## Target and snapshot

Official `linux` fetch/push URL is
`https://github.com/DELOS-STREAM/DELOS-linux.git`. GitHub identifies the account
as `waspsoton` with push and maintain permissions, not admin. The repository is
not archived; its default branch is `main`. Remote main is
`9f26ae9805e2eff710a0f83fb9f668f11a17822e`; remote linux-native is
`24f13c83f102e5989be1a5f4f4e01b29d8658cd0`. No `preview-39` tag or pre-release
exists. Existing latest listed development pre-release is Preview 32.

Audited worktree branch is `bugfix/10-settings-parity`. It was clean at
`d3cac706cf9df909d436878e892ec85b6e0d4db3`; all application changes were committed.
Application/packaging source used by the existing archives is
`922bcf590e64d1874f468891a79535b0a95c252a`; later commits are documentation.
The recursive source archive was reverified against all 3,767 blobs and modes.
No branch was changed or merged. The intended publication branch is `linux-native`
under the maintainer-provided workspace instruction, which takes precedence over
the repository's older main-only release text. The audited snapshot descends from
remote linux-native and could fast-forward it without changing main; recheck that
ancestry and the remote SHA immediately before any future authorized push.
Authorization to publish does not waive failed checks.

## Asset integrity

All four existing sidecars were independently recalculated and match. Relative
paths are owned by [the handover](../HANDOVER.md). This table records immutable
local bytes; no uploaded-asset hash verification can be claimed.

| Asset | Bytes | SHA256 |
| --- | ---: | --- |
| `delos-linux-preview-1.6.3.preview-39-x86_64.pkg.tar.zst` | 89042544 | `41685de33fd5de2c67b9aebacdb35d5022165094083ea6308843308de572f581` |
| `delos-linux-1.6.3-preview-39-source.tar.gz` | 35138294 | `5cac2251451441df7009eb3c42c01041ab30b1310e790b28d94e0eb4faf68924` |
| `delos-linux-1.6.3-preview-39-steamos-x86_64.flatpak` | 147190648 | `af72cad69616c1a5eb395d13b3410a4f64d028eeb998d575535fadd6ce312496` |
| `delos-linux-1.6.3-preview-39-x86_64.tar.gz` | 96581627 | `53cd0167288680e83d272da1f75b4fbaa65cc7ee7eb68a7db4e05e025ace8c2c` |

The pristine Flatpak export was checked out independently from OSTree commit
`53447829494c78e499b27176e5a62158568fe2345a992895b406e73e469a7078`.
All 132 dependency hashes match its inventory. The earlier media-test checkout
contains added fixture tooling and must not be used as a release directory.
The pristine export contains no `files/validation` directory. The Arch app JAR's
native bridge matches the portable bridge exactly. No Arch member names indicate
personal logs, local.properties, keystores or PKCS#12 configuration.

JUnit reports independently total 675: 674 passed, one skipped, zero failures or
errors. This audit did not rerun or broaden physical performance claims.

## Privacy gate

Pattern scans covered portable/source archive contents (including nested JARs),
the pristine Flatpak content and the twelve new commit trees relative to the
reviewed remote-main baseline. No high-confidence credential pattern was found
in those twelve commit trees. This is not proof that every possible secret or
identifier is absent; it is a bounded audit, not a blanket privacy certification.

A confirmed release-policy failure is the first-party native bridge's embedded
maintainer home/build paths in PyroWave/Granite assertion strings. Twelve distinct
paths occur in the portable, Arch and Flatpak bridge. The binary has no `.debug`
sections; stripping debug information alone cannot fix these strings. Preserve
existing archives. A future sanitized build needs compiler file/macro-prefix
mapping for the native compilation, artifact-level regression coverage, required
GPU checks and uniquely named replacement artifacts with exact source provenance.
Do not patch strings blindly, overwrite Preview 39 archives, remove attribution,
edit Android-owned sources or rebuild the pinned worker.

Other pattern hits were distinguished from private material: the source's
`.env.example` is a template; scrubber tests intentionally exercise local-path
redaction; vendored/prebuilt libraries carry upstream compiler paths. GnuTLS has
seven complete embedded key blocks, all byte-identical to public cryptographic
self-tests in the upstream 3.8.14 `lib/crypto-selftests-pk.c`. Do not describe
those public vectors or PEM format marker strings as leaked pairing keys. No
private key contents or personal diagnostic logs are recorded in this report.

## Dependency/source gate

The Flatpak copies 132 libraries from 102 installed distribution packages. License
texts, hashes and general project URLs are retained, but project URLs alone do
not establish complete corresponding sources for these exact binaries. The DELOS
recursive source archive does not include the externally copied distribution
sources. Exact JDK source/build provenance also needs clearance for the jlink
runtime; its legal notices are present, but the minimized release metadata alone
is not a full build provenance record.

The bounded recipe audit matched 50 package recipes to cached `.BUILDINFO`
hashes; 42 have no exact cached build record and 10 differ from the current
recipe even after substituting the installed pkgrel. A mismatch may reflect a
historical or CachyOS-specific recipe, not necessarily a bad binary. Full
machine-readable results are in [the dependency audit](LINUX_PREVIEW_39_DEPENDENCY_AUDIT.json).
No recipe was executed and no package was installed. No source-availability or
redistribution pass is claimed for the remaining packages.

FFmpeg `2:9.1-2.1` is a positive example: substituting `pkgrel=2.1` into the public
Arch 9.1-2 recipe exactly reproduces the installed recipe SHA256
`6e929f587c666dc89ae726d1ed55fb516028aabf98492aa429357ea109275e4d`.
Its source includes tag `n9.1` and a Chromium patch; both must accompany a complete
source offering with the verified build recipe. Do not substitute an unmodified
upstream tarball for a patched distribution build.

Valve WSI's package LICENSE retains Valve/NVIDIA BSD-2-Clause text, OpenColorIO
BSD-3-Clause text and the ReShade notice. That notice inspection and loader ABI
check do not clear every dependency. Before public redistribution, resolve exact
recipes/patches and corresponding sources where required, including applicable
static dependencies, preserve notices and provide the required source access.
See [FFmpeg legal guidance](https://ffmpeg.org/legal.html) and
[GPLv3 section 6](https://www.gnu.org/licenses/gpl-3.0.html#section6).
Do not request a waiver of third-party license obligations.

## Prepared release material and remaining acceptance

[Release notes](../linux-desktop/package/linux/PREVIEW_39_RELEASE_NOTES.md) are a
local draft with requested results, limitations and credit. The existing
[Steam Deck guide](../linux-desktop/package/linux/STEAMOS_TESTING.md) remains the
installation/testing reference. Neither is a published release announcement.
When gates pass, prepare exact corresponding sources, a separately named tester
guide and relative-name SHA256 sidecars, publish with pre-release enabled and
latest disabled, then verify every remote asset digest against local bytes.

Physical HD 630 performance and intermittent slowdown/recovery, Deck LCD/OLED,
AMD, HDR, suspend/resume and reconnection remain outstanding. Recovery is
**No deliberate change / unsure**. Physical acceptance remains separate from
this failed publication preflight and from automated GPU validation.
