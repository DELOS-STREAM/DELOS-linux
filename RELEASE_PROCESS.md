# Linux build and release process

The operational sequence is the existing
[release checklist](linux-desktop/package/linux/RELEASE_CHECKLIST.md).
This guide defines entry points and publication verification. Build settings and
performance findings are in [the build audit](docs/LINUX_BUILD_PERFORMANCE.md);
test selection and hardware acceptance are in [TESTING.md](TESTING.md).

## Scope and build gate

A documentation-only commit does not create a development preview. Do not bump
versions, package the unfinished Preview 29, or begin Preview 30 during the
workflow audit. For an assigned preview, finish its agreed changes, regression
checks and release documentation, then publish it even if physical tests await
the maintainer. Stop development after publication.

Before implementation/compilation, verify `origin`, run
`git fetch origin --tags --prune`, review the latest Android release/notes,
instructions and all changes since the newest UPSTREAM_SYNC.md entry, and
selectively integrate applicable changes. Record date, Android version, release
SHA, previous/current reviewed SHAs, integrations, exclusions, reasoned deferrals
and associated Linux preview. Never blindly merge/rebase Android main.

Before every build inspect existing processes/lock, dirty files and rollback
artifacts. Keep one wrapper invocation, one release Gradle worker, existing
memory caps and at most two native jobs. Reuse the pinned worker from AGENTS.md;
only explicit maintainer approval permits `-PapprovedWorkerRebuild=true`.

For final verification use the coordinated invocation in the checklist. Its
native exclusions require evidence that source and binaries match; otherwise
build the affected authorized adapters, not the pinned worker. Do not use
`clean`, `--rerun-tasks` or `--refresh-dependencies` routinely. Never rerun a
successful package task to overwrite an existing archive; use a new approved
artifact/version name. Version fields currently occur in `build.gradle.kts`,
`package/arch/PKGBUILD` and `package/arch/package-arch.sh`.

## Required release contents and checks

- Uniquely versioned portable and Arch packages; corresponding DELOS source
  with exact recursive gitlink sources, and worker source/provenance/patch.
  GitHub's automatic source archive alone omits submodule contents.
- Relative-filename SHA256 sidecars for every archive. Verify with
  `sha256sum -c` from each archive directory. Preserve older packages.
- Release notes with scope, known issues, exact automated results and clearly
  pending physical acceptance. Replace stale current-release claims before
  packaging; historical notes are evidence, not instructions to run `clean`.
- Both extracted formats: executable `java`, `jexec`, `jspawnhelper`, launcher
  and diagnostics; real ProcessBuilder child launch; root/bin/PATH and temporary
  `/usr/bin` symlink resolution; JNI/core/SDL loading; embedded worker checksum.
  Include GPL-3.0, attribution and dependency notices. Never auto-install.

The Preview 29 draft includes `package/linux/package-source.py`, an untracked
helper for committed recursive sources. Review and validate it before use; it
is not yet an established release tool. Package source from the exact committed
preview revision and ensure shipped binaries correspond to that source.

## Commit, push and verify

1. Review the diff; stage only intended paths. Update BUGS, PORTING,
   PROJECT_STATE, HANDOVER and relevant specs, linking instead of duplicating.
2. Verify `linux` fetch/push URLs equal
   `https://github.com/DELOS-STREAM/DELOS-linux.git`; fetch that remote and compare
   its `linux-native` tip. Preserve concurrent work; reconcile deliberately if
   it advanced. Commit locally and push `linux-native` only, without force.
3. For a completed preview, create a **new** tag on that exact committed SHA and
   publish a GitHub **pre-release** to the official Linux repository. The tag is
   the only additional release ref; never push other branches or Android origin.
   Never move a tag, overwrite assets or silently promote to stable.
4. Verify the remote branch and dereferenced tag SHA, `draft=false`,
   `prerelease=true`, exact asset names/sizes and every asset's uploaded state.
   Compare GitHub SHA256 digests with local bytes; download and check published
   sidecars/archives when needed to establish integrity. Record what was checked.
   Use the releases list including pre-releases, not only `/releases/latest`.
5. Record publication evidence and pending physical tests; stop for the
   maintainer's next instruction. Physical acceptance is not a publication gate.

Other remote writes, system installs/configuration changes and worker rebuilds
still need separate authorization. The workflow session explicitly authorizes
its intended documentation commit and push; it does not complete a preview.
