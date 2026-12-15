# DELOS for Linux – rules for agents

DELOS for Linux is the Linux port of [DELOS for Android](https://github.com/DELOS-STREAM/DELOS-android): the Android
shell runs on Compose for Desktop and streams with Android's own stream core in process. The maintainer is Lee
([@waspsoton](https://github.com/waspsoton)). Start with [docs/HANDOFF_LEE.md](docs/HANDOFF_LEE.md): current state,
layout, build and test commands, A/B method, open work, port workflow.

Rule documents (all arrive with merges of Android `main`; the copy on DELOS-android `main` wins when they differ):

| Topic | Document |
|---|---|
| Engineering rules (tests, security, history, binaries, claims, docs, code, commits, branches) | [docs/ENGINEERING_RULES.md](https://github.com/DELOS-STREAM/DELOS-android/blob/main/docs/ENGINEERING_RULES.md) |
| Design system (tokens, components, behaviour, effects) | [docs/DESIGN_SYSTEM.md](https://github.com/DELOS-STREAM/DELOS-android/blob/main/docs/DESIGN_SYSTEM.md) |
| Localization (ten languages, keys, glossary, brand names) | [docs/LOCALIZATION.md](https://github.com/DELOS-STREAM/DELOS-android/blob/main/docs/LOCALIZATION.md) |
| Security and privacy (listeners, endpoints, stored data) | [SECURITY.md](https://github.com/DELOS-STREAM/DELOS-android/blob/main/SECURITY.md) |
| Contributing and pull requests | [CONTRIBUTING.md](https://github.com/DELOS-STREAM/DELOS-android/blob/main/CONTRIBUTING.md) |
| GUI architecture | [docs/GUI.md](docs/GUI.md) and `docs/gui/` |

## Language

- Code, comments, commit messages, pull requests, issues and every repository document are in **English**.
- The app name **"Delos"/"DELOS" is never translated or inflected** in any language (no case endings, no possessive
  `'s`); rephrase instead ("the DELOS window", "aplikace Delos").

## Android first, port 1:1

- Every feature and fix is designed, built and merged on DELOS-android first. Linux ports it from the merged Android
  code: same logic, same names, same numbers. Cite the Android source as `File.kt:line` in the commit body and the issue.
- **No prototypes and no redesign here.** The visual design is decided on Android; the Linux port follows it exactly.
  Never remove or "simplify" a ported rule without an Android-side reason.
- Only where a technical limit makes a port impossible is a Linux-specific solution designed; record the limit in the
  issue and in the docs.
- No trial-and-error on behaviour Android has already solved: read Android's implementation first.
- Generic Linux: fix behaviour for every distribution and GPU, not one device. A workaround for one driver or compositor
  stays small and isolated; a limit the app cannot reach is recorded as a known limitation.

## Shared code

- `app/` must equal DELOS-android `main`. Never edit it here. Shared changes (including `shell-desktop/` lists and
  twins) go through a pull request to DELOS-android; Linux then merges Android `main`.
- Grow the shared shell with `python3 shell-desktop/grow.py`, review the diff, run `./gradlew -p shell-desktop test`.
- Linux-only code lives in `linux-desktop/`.

## Interface

- Follow the [design system](https://github.com/DELOS-STREAM/DELOS-android/blob/main/docs/DESIGN_SYSTEM.md): build
  from its tokens, components, behaviour and effects. A difference from Android that a technical limit forces is
  recorded in its Gaps column through DELOS-android.
- Controller first, touch and mouse work too; every screen is usable with the D-pad/stick and A/B/X/Y.
- No confirmation dialogs ("are you sure?") in normal flows; choosing "Quit" or "Remove" is the confirmation.
- User-facing text: follow the [localization rules](https://github.com/DELOS-STREAM/DELOS-android/blob/main/docs/LOCALIZATION.md).
  A string is added in all ten languages in Android's resources (DELOS-android), never as a Linux-only literal.
- Never reduce the size, resolution, frame rate, bitrate or quality of an asset or feature to save space or time
  without the owner's approval.

## Tests

- No feature or fix without a behaviour test that fails without it (Engineering rules section 1); if a test is not
  possible, write `No test: <reason>` in the commit body.
- Run the tests of what you changed before every commit: `./gradlew -p shell-desktop test` for shared code,
  `./linux-desktop/gradlew test` for Linux code, the Python tests in `linux-desktop/package/linux/benchmark/` for the
  A/B tools.
- Report only what you ran. Untested hardware stays "not verified", never a pass.
- Stream performance claims need an A/B against Moonlight Qt with the method in
  [docs/HANDOFF_LEE.md](docs/HANDOFF_LEE.md#5-ab-method).

## Commits and branches

- [Conventional Commits 1.0.0](https://www.conventionalcommits.org/en/v1.0.0/): `type(scope): description`,
  imperative, at most 72 characters; body says what changed and why, what was checked, what was not verified; footer
  `Refs: DELOS-STREAM/DELOS-linux#N` (or `Closes:`); details in Engineering rules section 9.
- The agent is the commit author (e.g. `Codex <noreply@openai.com>`), the maintainer is the committer.
- `[skip ci]` is the last line of every commit unless CI is wanted for that commit.
- Branch names follow [Conventional Branch](https://conventionalbranch.org): `feature/`, `bugfix/`, `chore/`, ...
- **Never commit to `main` directly.** Work on a branch; when it is done and its tests pass, merge it into `main`
  (the default branch since 2026-12-06; `linux-native` is the merged former line). Lee, the main maintainer, merges
  his own branches without a pull request; other contributors open a pull request into `main`. Never force-push a shared branch or rewrite published history.
- A carried contribution keeps its author's credit: in the commit body and in the changelog line
  `(by [@name](https://github.com/name), [#N](pull-request-url))`.

## Issues

- [GitHub Issues](https://github.com/DELOS-STREAM/DELOS-linux/issues) are the only task tracker. No Markdown TODO
  lists, roadmaps or status checklists in the repository.
- Read the latest issue body and comments before starting; record decisions, checks and the completion commit in
  English; close an issue when its fix ships (version and commit in the comment).
- Every new issue gets a milestone and labels: type (`feature`, `bug`, `idea`, `research`, `maintenance`, `testing`),
  area (`ui`, `controls`, `quality`, `host`, `platform`, `upstream`) and state when relevant (`needs-decision`,
  `blocked`, `deferred`, `conditional`, `recurring`).
- Port issues: every Android change that matters to Linux gets a Linux port issue, assigned to the Linux maintainer,
  linking the Android commit or pull request.
- Parity tracking (owner, 2026-12-12): every merged user-visible feature or fix on any platform creates or updates its
  `Parity: <feature>` issue in DELOS-android (label `parity`, view "Parity" of the
  [DELOS Roadmap](https://github.com/orgs/DELOS-STREAM/projects/1)) in the same step: the Project fields Android, Apple
  and Linux (Done, Missing, Partial, N/A) are set, every Missing or Partial platform gets a task issue in its repository
  attached as a sub-issue, and when a Linux port lands its sub-issue is closed with the commit and the Linux field flips
  to Done.
- Issues and comments created by an agent end with `Created by <agent> via gh as <account>`.

## Security, privacy and release-safe

- Follow [SECURITY.md](https://github.com/DELOS-STREAM/DELOS-android/blob/main/SECURITY.md). A new listener, endpoint
  or stored personal data needs its SECURITY.md row (through DELOS-android) in the same change.
- Before every commit, push and public text, check that nothing private is included: no API keys, tokens, passwords,
  certificates or pairing material; no IP addresses, host names, MAC addresses or serial numbers of real machines; no
  local paths (`/home/<user>`, `/Users/...`); no e-mail addresses except GitHub noreply; no personal logs, screenshots
  with private data or diagnostic dumps. Use placeholders such as `<host>`, `<PC address>`.
- Secrets come from the environment at run time (e.g. `DELOS_STEAMGRIDDB_API_KEY`), never from source or packages.
- Keep the GPL-3.0 licence, attribution and third-party notices; a new binary or vendored source needs its provenance
  (Engineering rules section 4).

## Documentation

- Precise, direct, structured; no narrative of how work went and no agent work logs in tracked docs
  (Engineering rules, Documentation style).
- Update the living spec of what you change in the same commit. Changelog entries are short and plain, for players,
  and go into the shared [DELOS changelog](https://github.com/DELOS-STREAM/.github/blob/main/CHANGELOG.md) (DELOS-STREAM/.github) under the Linux section of
  "Unreleased"; a change that Android ships too is also listed under Android. `CHANGELOG.md` here only points there and is
  identical to DELOS-android's, so a merge of Android `main` keeps it; on a conflict, keep this repository's pointer.
