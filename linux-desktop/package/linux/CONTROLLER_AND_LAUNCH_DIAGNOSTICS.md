# Controller focus and application identity

## Preview 27 behavior

SDL polls once per loop. Button-down events and sampled left-stick directions
feed the same shell action stream. The native adapter does not also synthesize
AWT keys. D-pad and stick can produce the same direction in one poll; the Kotlin
adapter coalesces that case only, preserving repeat timing between polls.

Preview 26's global focus registry appended items when they composed. PCs arriving
after the controls therefore appeared after Add PC/Refresh in controller order.
No-focus movement treated index zero as already focused and advanced past it.
Unkeyed host/app loops associated remembered requesters with positions during
reordering; screen-wide focusFirst and item InitialFocus effects competed.
Modal buttons also shared that registry with controls behind the dialog.

Preview 27 uses stable host keys and app IDs, explicit logical rows/columns,
per-screen focus memory and isolated modal focus. First acquisition prefers a
paired PC; asynchronous changes preserve existing focus. Returning to a screen
restores its selected identity if still available. A activates that exact item.
Up/Down enters the adjacent row at its first item, remembering the item when
returning; left/right traverses controls in display order. Settings lists and
single-row/column dialogs remain traversable. Keyboard navigation is consumed
once at the focused control, so editable text keeps its own arrows/Enter/Space.
Add PC includes an address keyboard for controller entry (IPv4, IPv6 and names).

Enable input/focus tracing for a local run:

```sh
DELOS_TRACE_FOCUS=1 delos-linux-diagnostics
```

It records poll action codes and logical row/column transitions, not credentials
or host addresses. Check one Right press, A, discovery refresh, return from the
library/game, Settings, profiles and exit/quit dialogs. Compare D-pad and stick.
Do not run two clients while comparing navigation. Physical Xbox acceptance is
still required; Compose tests use synthetic inputs, not attached hardware.

## GoldenEye / Cemu evidence

The maintainer's Preview 26 trace selects GoldenEye 007 with ID `1801956417`,
16 authenticated applications, FREE state, currentgame 0 and no app UUID.
Preview 25 requested the same ID. A missing UUID is valid for ordinary Sunshine
and is not evidence that the wrong application was selected.

The Linux XML parser reads `ID`, `IDX`, `AppTitle` and optional `UUID` from the
same App element. Cache entries store that tuple per stable host key. Artwork
requests/caches use host key + numeric ID; neither IDX nor row position is a
launch identifier. Compose tiles now keep that ID across list reordering.

Android GameLauncher passes the selected NvApp through ServerHelper's app-ID
extra; NvHTTP launches by ID. The experimental Linux native backend also sends
`appid=<selected ID>` directly. The default pinned Moonlight worker is different:
DELOS passes the title as the CLI positional argument and seeds one app (title
and ID) in an ephemeral QSettings profile. Moonlight's `cli/startstream.cpp`
finds the first case-insensitive matching title in its app list, creates a Session
from that NvApp, and `backend/nvhttp.cpp::startApp` sends that object's numeric ID.
Standard Moonlight Qt uses the same title lookup for its CLI. Its GUI and Android
select application objects. No live comparison with either client was performed.

Preview 27 re-reads authenticated `/applist` immediately before either backend's
launch. A missing/duplicate selected ID, changed title/known UUID or ambiguous
worker title stops launch with a refresh/rename message. A changed IDX alone is
accepted; a missing UUID remains supported. Logs correlate selected and fresh
metadata, app-list count/fingerprint, artwork ID and worker profile ID. No full
HTTP query, session key, pairing material or QSettings profile is logged.

This proves the DELOS handoff, not the physical worker's outgoing HTTPS request.
There remains a host-change race after preflight because the unchanged worker
performs its own title resolution. No evidence currently justifies blaming or
rebuilding the worker. If host evidence shows a different outgoing appid, propose
an explicit-ID worker CLI plus an authenticated integration test for separate
maintainer approval. Never silently rebuild it to add diagnostics.

The automated TLS fixture checks the 16-app/missing-UUID/non-positional-ID case
and captures the native transport's actual `/launch` appid. UI tests verify the
GoldenEye tile after list reorder; worker tests verify CLI/profile association.
These do not prove what Windows launched or how Sunshine labels the process.

## Windows information needed to close the discrepancy

Collect one timestamped launch from an idle Sunshine host, then one from ordinary
Moonlight and (if available) Android DELOS against the same unchanged host list:

1. Sunshine version/build, application ID/title/optional UUID entries for GoldenEye
   and Cemu from the authenticated app list, and whether duplicate titles exist.
2. The two relevant Sunshine app configurations: display name, executable/command,
   working directory, prep/detached commands and image mapping. Redact account
   names, personal paths and any tokens. It is useful to know whether GoldenEye
   intentionally starts through an emulator or wrapper.
3. Sunshine log lines around the matching time: received launch **appid only**,
   resolved app display name, executed process/emulator, launch success/failure,
   and currentgame/state before/after. Never supply complete request URLs: they
   can contain `rikey`, `rikeyid`, uniqueid, pairing/session tokens.
4. State where “Cemu” appeared (Sunshine Web UI/log/overlay/process name) and what
   actually appeared on screen. A wrapper process name and a wrong launched game
   are different observations.
5. The Preview 27 `[DELOS selection]` lines and corresponding worker log section,
   reviewed/redacted locally before sharing. Do not share identity/certificate/
   private-key files, ephemeral worker profiles or full diagnostic directories.

Until this is available, the physical mismatch remains open. No test on Windows,
physical controllers, 4K presentation or Steam Deck is claimed by these checks.
