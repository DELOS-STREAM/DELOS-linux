# Delos documentation

## Purpose

The index of every document of the repository, grouped by kind. All documents follow one style, precise, direct
and structured, defined in [ENGINEERING_RULES.md](ENGINEERING_RULES.md#documentation-style).

`tools/docs/check_links.py` reads the two lists "Living specifications" and "Dated evidence" below: a document is
checked as a living specification only when it is listed there.

## Start here

| Document | What it answers |
|---|---|
| [../README.md](../README.md) | What Delos is, what it works with, where to get it |
| [../CONTRIBUTING.md](../CONTRIBUTING.md) | How to report a problem and how to contribute |
| [../SECURITY.md](../SECURITY.md) | How to report a vulnerability; what Delos encrypts, stores and sends |
| [CHANGELOG.md](https://github.com/DELOS-STREAM/.github/blob/main/CHANGELOG.md) (shared, DELOS-STREAM/.github) | What changed in each version, per platform |
| [NOT_VERIFIED.md](NOT_VERIFIED.md) | What is not verified on real hardware, and the test devices and hosts |
| [BUILDING.md](BUILDING.md) | How to build, test and lint on macOS, Linux and Windows |
| [ENGINEERING_RULES.md](ENGINEERING_RULES.md) | The permanent rules of the project and the documentation style |
| [VERSIONING.md](VERSIONING.md) | Semantic Versioning, the public API, tags, the release checklist |
| [THIRD_PARTY.md](THIRD_PARTY.md) | Origin, version, license and checksum of every bundled library and binary |
| [CREDITS.md](CREDITS.md) | The people and projects Delos builds on |

## Living specifications

Each describes how a part of Delos behaves now and must match the code. Dated records sit in their
`Evidence (YYYY-MM-DD)` sections.

| Document | Area |
|---|---|
| [GUI.md](GUI.md) | The interface: design principles and the index of the documents in `gui/` |
| [DESIGN_SYSTEM.md](DESIGN_SYSTEM.md) | The design system: tokens, the component catalog, behavior, effects, rules for UI changes, the Android-to-Apple code map |
| [gui/START_AND_HOME.md](gui/START_AND_HOME.md) | The launcher icon, first launch, profile avatars, the start screen, home, the launch of a game, streaming time |
| [gui/ARTWORK.md](gui/ARTWORK.md) | SteamGridDB artwork: covers, hero, logo, the artwork screen |
| [gui/GAME_INFO.md](gui/GAME_INFO.md) | Game information and the library filters |
| [gui/MENUS_AND_SETTINGS.md](gui/MENUS_AND_SETTINGS.md) | The context menu, the settings rows and tabs, impact chips |
| [gui/CONTROLS_AND_TEXT.md](gui/CONTROLS_AND_TEXT.md) | Controller mapping, text input, text that does not fit |
| [gui/MOTION_AND_COLORS.md](gui/MOTION_AND_COLORS.md) | The motion language, toasts, the problem report card, color roles |
| [gui/STREAM_MENU.md](gui/STREAM_MENU.md) | The stream screen and the stream menu |
| [gui/FULL_KEYBOARD.md](gui/FULL_KEYBOARD.md) | The Full keyboard over the stream |
| [gui/TEXT_KEYBOARD.md](gui/TEXT_KEYBOARD.md) | The keyboard for the interface's text fields |
| [gui/GERANOS.md](gui/GERANOS.md) | The touch controls over a stream (Beta) |
| [gui/SCREEN_SHAPES.md](gui/SCREEN_SHAPES.md) | Layouts for other screen shapes, the screen previews, the layout tools |
| [gui/SHELL_ARCHITECTURE.md](gui/SHELL_ARCHITECTURE.md) | The code map of the shell, design constraints, stream exits |
| [SETTINGS.md](SETTINGS.md) | The Settings screen, the settings catalog, impact chips, profiles |
| [PER_APP_SETTINGS.md](PER_APP_SETTINGS.md) | Settings that one app overrides |
| [STREAM_QUALITY.md](STREAM_QUALITY.md) | Bitrate, pacing, encryption, link test, PyroWave link guidance, Ambient mode and Remove letterboxing, the DELOS Pearl stage, variable refresh rate, gyro smoothing, latency |
| [PEARL.md](PEARL.md) | DELOS Pearl: the upscaler, its steps around the net and the Nacre 1.2 net |
| [SGSR2_VIDEO.md](SGSR2_VIDEO.md) | The SGSR2-DV upscaler, removed on 2026-12-06, and its PyroWave Vulkan passes, removed in 1.7.0 (kept as the record) |
| [FRAME_GENERATION.md](FRAME_GENERATION.md) | DELOS Tide: interpolation with the Adreno driver's motion or its own motion, cadence, availability, settings and statistics |
| [PS_REMOTE_PLAY.md](PS_REMOTE_PLAY.md) | PlayStation discovery, pairing, streams, controls, settings and protocol implementation |
| [RUMBLE.md](RUMBLE.md) | Rumble feel, presets, the rumble laboratory, the wired DualSense, Razer Kishi haptics and Sensa HD |
| [DUAL_SCREEN.md](DUAL_SCREEN.md) | Display classification and the companion on a second panel |
| [EXTERNAL_DISPLAY.md](EXTERNAL_DISPLAY.md) | Streaming to an external display |
| [LAUNCH_TRANSITION.md](LAUNCH_TRANSITION.md) | The arrival of the stream picture after a launch |
| [DIAGNOSTICS.md](DIAGNOSTICS.md) | The diagnostic log, the scrubber, crash capture, problem reports, the issue forms |
| [UPDATES.md](UPDATES.md) | In-app updates: the check, the release asset contract, download, checksum, install |
| [LOCALIZATION.md](LOCALIZATION.md) | Languages, string files, writing rules, glossaries |
| [ICONS.md](ICONS.md) | The icon fonts and how they are generated |
| [ICON_AUDIT.md](ICON_AUDIT.md) | The inventory of every icon |

## Dated evidence

Each records what was researched or measured on one day. It is not edited afterwards, except to add "superseded by".

| Document | Date | Subject |
|---|---|---|
| [VIDEO_OPTICAL_FLOW_RESEARCH.md](VIDEO_OPTICAL_FLOW_RESEARCH.md) | 2026-10-26 | Feasibility of optical flow for video upscaling on the test device |
| [OPTICAL_FLOW_PYRAMIDS_2026-11-18.md](OPTICAL_FLOW_PYRAMIDS_2026-11-18.md) | 2026-11-18 | Gaussian pyramids and shared optical-flow contract for MetalFX and SGSR2 |
| [VIDEO_FRAME_GENERATION_RESEARCH.md](VIDEO_FRAME_GENERATION_RESEARCH.md) | 2026-11-21–2026-11-23 | Frame-generation research and Odin observations; shipped behavior is in FRAME_GENERATION.md |
| [HOST_UTILITIES.md](HOST_UTILITIES.md) | 2026-11-24 | Built-in host app entries, fixed identifiers and bundled-artwork matching |
| [HANDHELD_DEVICES.md](HANDHELD_DEVICES.md) | 2026-11-11 | The displays of the target handhelds, with sources |
| [CONTROLLER_STATE.md](CONTROLLER_STATE.md) | 2026-11-12 | The stuck rumble with the gyro on: evidence that it is a host problem |
| [prototype/delos-gui.html](prototype/delos-gui.html) | 2026-10 | The HTML prototype of the first design |

## Inherited

| Document | Origin |
|---|---|
| [DECODER_ERRATA.md](DECODER_ERRATA.md) | Moonlight Android's notes on hardware decoders of older devices, unchanged, and how DELOS decides which video modes a device decodes |

## Tools

| Directory | What it is |
|---|---|
| `tools/docs/` | `check_links.py`: relative links, anchors and the structure of the living specifications |
| `tools/hooks/` | `commit-msg`: the commit message check; `pre-push` and `check-branch-name.sh`: the branch name check ([ENGINEERING_RULES.md](ENGINEERING_RULES.md#9-commit-messages-and-branch-names)) |
| `tools/effects/` | `check_effects.py`: every costly drawing effect has a light look for weak TV devices ([PERFORMANCE.md](gui/PERFORMANCE.md#the-light-look)) |
| `tools/l10n/` | `find_literals.py`: user-visible text that is not a string resource ([LOCALIZATION.md](LOCALIZATION.md)) |
| `tools/fonts/` | The font and icon generator ([ICONS.md](ICONS.md)) |
| `tools/icon/` | The launcher icon generator ([gui/START_AND_HOME.md](gui/START_AND_HOME.md#1-android-launcher-identity)) |
| `tools/avatars/` | The profile avatar importer ([gui/START_AND_HOME.md](gui/START_AND_HOME.md#3-profile-avatars)) |
| `tools/artwork/` | The generator of the bundled app artwork |
| `tools/layout/` | Scripts that drive the debug previews through screen shapes on an emulator ([gui/SCREEN_SHAPES.md](gui/SCREEN_SHAPES.md)) |
| `tools/pyrowave/` | The vendor script and patches of the PyroWave source ([THIRD_PARTY.md](THIRD_PARTY.md)) |
| `tools/versioning/` | `create-tags.sh`: the tags of the reconstructed 0.x versions ([VERSIONING.md](VERSIONING.md)) |
| `tools/metadata-worker/` | The metadata service, with its own [README](../tools/metadata-worker/README.md) |
| `tools/report-worker/` | The report service that keeps the cleaned log of a problem report, with its own [README](../tools/report-worker/README.md) ([DIAGNOSTICS.md](DIAGNOSTICS.md)) |
