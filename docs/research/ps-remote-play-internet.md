# PlayStation Remote Play over the internet: clean-room specification (section 9, second pass)

## Purpose

This document replaces the outline of section 9 of [ps-remote-play-protocol.md](ps-remote-play-protocol.md). It specifies how a
client reaches a PS5 that is not on its local network: PSN session, signalling, NAT traversal, the "RUDP" transport for
registration, session init and ctrl, and the switch of Takion to a second punched socket. Everything after that switch (Takion,
Senkusha, AV, input) is unchanged from sections 5 to 8.

| Item | Value |
|---|---|
| Spec author | Claude (Opus 5.5), 2026-12-11 |
| Implementer | Must not read Chiaki, chiaki-ng or momiji source code |
| Sources read by the author | momiji at commit `c02d94a` (2026-12, AGPL-3.0, a chiaki-ng fork): `lib/src/remote/holepunch.c`, `rudp.c`, `rudpsendbuffer.c`, `stun.h`, and the RUDP paths of `regist.c`, `session.c`, `ctrl.c`, `http.c`, `rpcrypt.c`; its Android `PsnAuth.kt`, `chiaki-jni.c`; DELOS at `939b77f` |
| Scope | PS5 (target PS5 1.0). PS4 is outlined in 9.13 only |
| Companion files | [ps-remote-play-internet-test-vectors.json](ps-remote-play-internet-test-vectors.json) |
| Status | Not verified on a console by the DELOS team. [OBS in the contributor's field test] marks what the contributor of #193 reported from his own tests; those reports are not confirmed here |

The clean-room rules and markers of the main document apply ([OBS], [UNVERIFIED], [INFERENCE], [LEGAL]). URLs, header names,
JSON keys, magic numbers and byte offsets are interoperability facts. Algorithms are described in the author's words.

**No new constants.** The registration key tables that internet play uses are byte-identical to `KEYS_0_PS4/PS5` and
`KEYS_1_PS4/PS5` of the constants document (checked by script, SHA-256 equal). Only the derivation formulas differ (9.9).

## 9.1 Overview

```mermaid
sequenceDiagram
    participant C as Client
    participant P as PSN (HTTPS + push WebSocket)
    participant K as Console
    C->>P: OAuth token (with duid), push server address, open WebSocket
    C->>P: create remotePlaySession (push context id)
    P-->>C: push: session created, member (client) created
    C->>C: UPnP / STUN, build OFFER for the ctrl socket
    C->>P: command "remotePlay" to the console (data1, data2, sessionId)
    P-->>K: wakes / notifies console
    P-->>C: push: member (console) created, customData1 updated
    K-->>C: OFFER (via sessionMessage push)
    C->>P: RESULT, then our OFFER
    K-->>C: RESULT
    C->>K: UDP checks on every candidate (88-byte packets), both ways
    C->>P: ACCEPT (chosen pair); K-->>C: ACCEPT; C->>P: RESULT
    Note over C,K: ctrl socket ready
    C->>K: RUDP: registration (PSN variant), session init, ctrl
    K-->>C: OFFER for the data socket; same exchange; data socket ready
    C->>K: Senkusha on the data socket
    C->>K: ctrl message "switch to stream connection"; K-->>C: ctrl 0x34
    C->>K: Takion stream on the data socket (sections 5-8)
    C->>P: DELETE members/me at the end
```

Order as the reference runs it [OBS]: UPnP discovery → push WebSocket → session create → build the ctrl OFFER → session start
(wake) → ctrl hole punch → RUDP registration → session init → ctrl → build the data OFFER → data hole punch → Senkusha →
switch → stream.

No LAN pairing is needed before playing over the internet: a registration is made over RUDP at every connection (9.9) [OBS].

## 9.2 Account and tokens

The internet scope string is the one DELOS already sends (section 3.1). Differences from the LAN sign-in:

1. The authorize URL gets one more query parameter: `duid=<client duid>`. The client duid is the ASCII text
   `0000000700410080` followed by 16 random bytes as 32 lowercase hex digits (48 characters). The tokens are bound to it [OBS].
   Generate it once per sign-in and keep it with the tokens.
2. The token request (`grant_type=authorization_code`) also sends `scope=<internet scope>` besides `code` and `redirect_uri`.
3. Keep `access_token`, `refresh_token` and the expiry (`expires_in`, seconds, from the time of the request).
4. Refresh with `grant_type=refresh_token`, `refresh_token`, `scope=<internet scope>`, `redirect_uri`, same Basic auth.
   A refresh answer may omit `refresh_token`: keep the old one then. A 400/401 on refresh means signing in again.
5. Refresh before each connection when the token is near expiry.
6. Lifetimes: the access token lasts about an hour (`expires_in`); the refresh token about two months (PSNAWP's
   authenticator: "the refresh code lasts about 2 months", with `refresh_token_expires_in` in the answer,
   https://psnawp.readthedocs.io/en/latest/generated/psnawp_api.core.authenticator.html). chiaki-ng keeps the access
   token, refresh token and expiry in its settings, refreshes "as needed" and asks for a new sign-in only when PSN refuses
   (gui/src/psntoken.cpp, `RefreshPsnToken`; docs/setup/remoteconnection.md). DELOS does the same: a kept sign-in survives
   turning internet play off and on, and only a refused refresh asks for a sign-in again.

All PSN API calls below send `Authorization: Bearer <access_token>`.

## 9.3 Listing the account's consoles

`GET https://web.np.playstation.com/api/cloudAssistedNavigation/v2/users/me/clients?platform=PS5&includeFields=device&limit=10&offset=0`,
header `Accept-Language: jp` [OBS].

Answer: JSON object, key `clients` (array). Per entry:

| Key | Meaning |
|---|---|
| `duid` | Console device id: 64 hex digits (32 bytes) |
| `device.name` | Console name, as set on the console |
| `device.enabledFeatures` | Array of strings; contains `remotePlay` when Remote Play is on |

Matching a listed console with a LAN-paired one: by name is what the reference does [OBS]; there is no shared id between the
LAN discovery answer and this list [UNVERIFIED].

## 9.4 Push notifications (signalling channel)

1. `GET https://mobile-pushcl.np.communication.playstation.net/np/serveraddr?version=2.1&fields=keepAliveStatus&keepAliveStatusType=3`
   → JSON `fqdn` (host name).
2. Open `wss://<fqdn>/np/pushNotification` with headers:

| Header | Value |
|---|---|
| `Authorization` | `Bearer <token>` |
| `Sec-WebSocket-Protocol` | `np-pushpacket` |
| `User-Agent` | `WebSocket++/0.8.2` |
| `X-PSN-APP-TYPE` | `REMOTE_PLAY` |
| `X-PSN-APP-VER` | `RemotePlay/1.0` |
| `X-PSN-KEEP-ALIVE-STATUS-TYPE` | `3` |
| `X-PSN-OS-VER` | `Windows/10.0` |
| `X-PSN-PROTOCOL-VERSION` | `2.1` |
| `X-PSN-RECONNECTION` | `false` |

3. Send a WebSocket PING every 5 s. Treat 20 s without any frame as a dead connection (a slow mobile link can delay PONGs for
   seconds; closing early loses notifications for good) [OBS].
4. On Android, the push server sends its leaf certificate without the intermediate (COMODO RSA Domain Validation Secure Server CA).
   A client whose TLS stack does not fetch intermediates must add that intermediate to its trust for this host [OBS]. Test with
   OkHttp before bundling anything.
5. Every text or binary frame is a JSON object. Its `dataType` string gives the kind:

| `dataType` | Meaning | Useful fields (JSON pointer) |
|---|---|---|
| `psn:sessionManager:sys:remotePlaySession:created` | Our session exists | `/to/onlineId` (our PSN online id) |
| `psn:sessionManager:sys:rps:members:created` | A member joined | `/body/data/members/0/deviceUniqueId` (64 hex) |
| `psn:sessionManager:sys:rps:customData1:updated` | Console published its customData1 | `/body/data/customData1` (string, 32 chars) |
| `psn:sessionManager:sys:rps:sessionMessage:created` | A signalling message (9.6) | `/body/data/sessionMessage/payload` (string) |
| `psn:sessionManager:sys:rps:members:deleted` | A member left | |
| `psn:sessionManager:sys:remotePlaySession:deleted` | Session gone; stop | |

Queue the notifications; each step below waits for the kinds it needs, with its own timeout.

## 9.5 Session create and start

**Create.** Generate a push context id (random UUIDv4, lowercase). `POST https://web.np.playstation.com/api/sessionManager/v1/remotePlaySessions`,
`Content-Type: application/json; charset=utf-8`, body:

```json
{"remotePlaySessions":[{"members":[{"accountId":"me","deviceUniqueId":"me","platform":"me","pushContexts":[{"pushContextId":"<uuid>"}]}]}]}
```

Answer: `/remotePlaySessions/0/sessionId` (UUID, 36 chars) and `/remotePlaySessions/0/members/0/accountId` (number or string:
accept both; this is the numeric PSN account id used below). Then wait (30 s) for both "session created" and "member created".

**Start (PS5).** Generate `data1` and `data2`: 16 random bytes each, kept for the whole connection (they key the registration, 9.9).
`POST https://web.np.playstation.com/api/cloudAssistedNavigation/v2/users/me/commands`, headers `Content-Type: application/json; charset=utf-8`,
`User-Agent: RpNetHttpUtilImpl`, body:

```json
{"commandDetail":{"commandType":"remotePlay","duid":"<console duid, lowercase hex>","messageDestination":"SQS",
 "parameters":{"initialParams":"<JSON text, see below>"},"platform":"PS5"}}
```

`initialParams` is a string containing this JSON (escaped as a JSON string value):
`{"accountId":<account id, number>,"roomId":0,"sessionId":"<sessionId>","clientType":"Windows","data1":"<base64>","data2":"<base64>"}`.

This command also wakes a console in rest mode [OBS] (with "Stay connected to the internet" and "Enable turning on PS5 from network").
Then wait 30 s for both: "member created" whose `deviceUniqueId` equals the console duid, and "customData1 updated".
A timeout here means the console is off, unreachable or has Remote Play disabled.
Details [OBS]: either notification may arrive first; the 30 s timer restarts after each one; the start command is never re-sent
and is the same whether the console is awake or in rest mode. After each notification the reference also sends
`GET https://web.np.playstation.com/api/sessionManager/v1/remotePlaySessions` with header
`X-PSN-SESSION-MANAGER-SESSION-IDS: <sessionId>` (answer only logged). The `deviceUniqueId` is compared as bytes after hex
decoding (case does not matter).

**customData1.** The string is base64 of base64 text. Decode base64 once, decode the result as base64 again: at least 16 bytes
(up to 20 seen); keep the first 16 [OBS].

## 9.6 Session messages (OFFER / RESULT / ACCEPT)

**Sending.** `POST https://web.np.playstation.com/api/sessionManager/v1/remotePlaySessions/<sessionId>/sessionMessage`, JSON body:

```json
{"channel":"remote_play:1","payload":"ver=1.0, type=text, body=<message JSON>",
 "to":[{"accountId":"<account id as string>","deviceUniqueId":"<console duid>","platform":"PS5"}]}
```

The message JSON sits inside a JSON string, so its quotes are escaped.

**Message JSON.** `{"action":"OFFER|RESULT|ACCEPT|TERMINATE","reqId":<int>,"error":0,"connRequest":<object>}`.

`connRequest` for OFFER and ACCEPT:

| Key | OFFER (ours) | ACCEPT (ours) |
|---|---|---|
| `sid` | our sid: random, 16-bit range | same |
| `peerSid` | console's `sid` from its OFFER | same |
| `skey` | base64 of 16 zero bytes | same |
| `natType` | `2` | `0` |
| `candidate` | array of candidates (9.7) | one: the chosen console candidate, `mappedAddr`/`mappedPort` filled with ours (9.8 step 7) |
| `defaultRouteMacAddr` | `""` | `""` |
| `localPeerAddr` | `{"accountId":"<account id string>","platform":"REMOTE_PLAY"}` | same |
| `localHashedId` | base64 of our 20-byte hashed id (random per connection) | `""` |

Candidate object: `{"type":"STATIC|LOCAL|STUN|DERIVED","addr":"<ip>","mappedAddr":"<ip>","port":<int>,"mappedPort":<int>}`.

RESULT is an acknowledgement: `connRequest` is `{}`, `reqId` is the `reqId` of the message acknowledged, `error` 0.

Our `reqId` starts at 1 and increases by one for each OFFER or ACCEPT we send.

**Receiving.** In the payload string, the message JSON starts after `body=`. Sony's own messages sometimes carry `"localPeerAddr":`
with no value (invalid JSON): insert `{}` after the colon before parsing when the next character is not `{` [OBS].
The console sends `platform` `PROSPERO` (PS5) in its `localPeerAddr`.

**Auto-acknowledge.** Any console OFFER that no step is waiting for (duplicates, re-sends) must still get a RESULT, or the
console keeps resending [OBS].

## 9.7 Our candidates and NAT discovery

One UDP socket per hole (ctrl, data), bound to an ephemeral port on all interfaces (`SO_REUSEADDR`). Call its port `L`.

1. **UPnP** (optional, done once at the start, 7 s cap): SSDP search for an Internet Gateway Device; if found, add a UDP mapping
   external `L` → internal `L` on our LAN address, and read the external IP. Remove the mappings at the end.
2. **STUN** (RFC 5389 Binding Request, read XOR-MAPPED-ADDRESS or MAPPED-ADDRESS, 5 s reply timeout) from the hole's own socket
   when UPnP gave nothing. Public servers; the reference tries `stun.moonlight-stream.org:3478` first, then Google's
   (`stun.l.google.com` and `stun1`-`stun4`, ports 19302/19305). DELOS asks public servers only (Google's and
   `stun.cloudflare.com:3478`), keeps one per resolved address, asks them all at once and waits 2 s in total: no answer means
   a network that blocks UDP, and the start fails before the console is woken.
3. **Port allocation test** (once per connection, first STUN use): ask up to four different servers from the same socket and
   compare the mapped ports. The servers must be on distinct addresses: a NAT maps one destination alike even when it is
   symmetric. Equal ports: endpoint-independent mapping (increment 0). A constant step: sequential allocation,
   predicted port = last mapped port + step. Inconsistent steps: random allocation [OBS]. The exact heuristic is the
   implementer's choice; recommended first version: increment only, no random-allocation handling (9.12).

Candidate list in our OFFER:

| Case | Candidates, in order |
|---|---|
| UPnP worked | STATIC (addr = external IP, port = `L`), LOCAL (addr = LAN IP, port = `L`) |
| STUN, mapped port = `L` | STATIC (addr = STUN IP, port = `L`), LOCAL |
| STUN, mapped port ≠ `L`, increment 0 | STUN (addr = STUN IP, port = mapped port), STATIC (STUN IP, `L`), LOCAL |
| STUN, increment ≠ 0 | 8 STUN candidates at predicted ports (mapped + k·increment, wrapping above 1024), then STATIC, LOCAL |

`mappedAddr` is `0.0.0.0` and `mappedPort` 0 in all our OFFER candidates. IPv6 is not used [OBS: disabled in the reference].
STUN candidates come first so that a console reaching a symmetric NAT uses the predicted port [OBS].

## 9.8 Hole punch (run twice: ctrl, then data)

1. Build our OFFER for this hole (9.7). For ctrl this happens before 9.5 "start"; for data, after ctrl is running.
2. Wait (30 s) for the console's OFFER. Store its `sid` (→ `peerSid`), its `localHashedId` (base64, 20 bytes) and its candidates.
3. Send RESULT for it; send our OFFER; wait for the RESULT carrying our OFFER's `reqId` (30 s). Acknowledge other OFFERs.
4. **Connectivity checks** (88-byte UDP packets, below). From the hole's socket, send one REQUEST to every console candidate.
   Every 0.5 s without any RESPONSE, send them again; give up after 20 rounds (about 10 s) [OBS].
5. While waiting:
   - A REQUEST from the console: answer with a RESPONSE to the sender's address. If the sender's address/port is none of its
     candidates, add it as a `DERIVED` candidate (at most 3 extra) [OBS], and send our REQUEST to it too.
   - A RESPONSE whose request id (offset 0x4B) matches ours: that candidate wins. `connect()` the socket to it.
   - Other packets: ignore.
6. After choosing, keep answering console REQUESTs on the socket until 1 s passes without one.
7. Fill the chosen candidate's mapped fields for ACCEPT: if it is `LOCAL`, or a `DERIVED` private address
   (10/8, 172.16/12, 192.168/16, fc00::/7), our LOCAL addr/port; otherwise our STATIC addr/port.
8. Send ACCEPT (next `reqId`); wait for the console's ACCEPT (30 s); send RESULT for it.
9. Answer console REQUESTs again for 1 s. The socket is ready. For ctrl, keep the chosen console address and port: they replace
   host and port 9295 in the HTTP `Host` headers (9.10).

**Check packet (88 bytes, all integers BE).**

| Offset | Size | REQUEST | RESPONSE |
|---|---|---|---|
| 0x00 | 4 | `0x06000000` | `0x07000000` |
| 0x04 | 20 | sender's hashed id (ours, when we send) | same |
| 0x18 | 12 | zero | zero |
| 0x24 | 20 | the peer's hashed id | same |
| 0x38 | 12 | zero | zero |
| 0x44 | 2 | our sid | same |
| 0x46 | 2 | console sid | same |
| 0x48 | 3 | zero | zero |
| 0x4B | 5 | random request id | copied from the REQUEST being answered |
| 0x50 | 4 | zero | (our sid, console sid) as 4 bytes XOR the 4 IPv4 bytes of the address the REQUEST came from |
| 0x54 | 2 | zero | our sid XOR that port |
| 0x56 | 2 | zero | zero |

The console's packets have the same layout with roles swapped. The XOR-mapped address works like STUN's [INFERENCE].
A packet of another size from a known candidate is an error; from a derived one it is ignored [OBS].

## 9.9 Registration over the internet

Made on every connection, over RUDP on the ctrl socket (9.10), before session init. It returns the regist key and morning
used by session init and ctrl, exactly like a LAN registration (section 3.5). Differences from section 3.4:

| Item | LAN | Internet |
|---|---|---|
| bright | `KEYS_0[i·32 + key0_off]`, then bytes 12..15 XOR PIN | `KEYS_0[i·32 + key0_off] XOR E[i]` for i = 0..15 (same tables) |
| aeropause[i] | `(amb[i] XOR KEYS_1[i·32 + key1_off]) + w + i`, w = 0x29 (PS4) / −0x2D (PS5) | `((amb[i] − i + w) mod 256) XOR KEYS_1[i·32 + key1_off]`, w = −0x29 (PS4) / +0x2B (PS5) |
| PIN | 8 digits | none |
| `HOST` header | dummy address | the client's LAN address (our LOCAL candidate) |
| Transport | TCP 9295 | header and payload in one RUDP session message |

`E` = RP-crypt **encryption** (section 3.2) of customData1 (16 bytes) with bright = data1, ambassador = data2, counter 0
(target HMAC key as usual). The inner header carries `Client-Type` and `Np-AccountId` as on the LAN. Target PS5 1.0.
Test vectors: `psn_regist_ps5`, `psn_regist_ps4` (computed by an independent implementation of this section and cross-checked
against the reference's functions: all equal).

## 9.10 RUDP

A reliable framing over the ctrl socket. All integers BE.

**Frame.** 8-byte header, data, then optionally one nested frame (a sub-message) right after.

| Offset | Size | Field |
|---|---|---|
| 0x00 | 2 | `0xC000 | length`, length = 8 + data size of this frame (not counting a sub-message) |
| 0x02 | 4 | constant `0x244F244F` |
| 0x06 | 2 | type |
| 0x08 | n | data |

When parsing, mask the top nibble of the first byte. Bytes after `length` that are at least 8 long are a sub-message. The
"subtype" is the first byte of the type.

| Type | Name | Data |
|---|---|---|
| `0x8030` | INIT | counter (2), `0B 01 01 00 01 00`, tag (4), `05 82` |
| `0xD000` | INIT_ACK | ≥ 8 bytes; bytes from offset 8 on are the cookie |
| `0x9030` | COOKIE | same 14 bytes as INIT, then the cookie |
| `0xA030` | COOKIE_ACK | counter (2), … |
| `0x2030` | SESSION | counter (2), ack counter (2); then a sub-message of type `0x0230` whose data is the same counter (2) and the payload |
| `0x0230` | DATA | counter (2), payload |
| `0x2430` | ACK | our current counter (2, not advanced), ack counter (2), `00 92` |
| `0xC000` | FINISH | |
| `0x242E`, `0x1230`, `0x2630`, `0x3630`, `0x022F` | seen from the console | see "Receiving during ctrl" |

**Counters.** Our counter starts at a random value in 0x01FF..0x5FFE, the tag at a random 32-bit value + 0x8000 (one per RUDP
instance). Each INIT, COOKIE, SESSION and DATA takes the next counter value. "Ack counter" = the console's last counter + 1.

**Request/response exchange** (used three times: registration, session init, ctrl):
1. INIT; expect a frame of subtype `0xD0` (look through sub-messages). 1 s timeout, 3 tries.
2. COOKIE with the cookie; expect subtype `0xA0`; its counter + 1 is the ack counter.
3. SESSION carrying the whole HTTP request (header, and for registration the payload); expect DATA (subtype low nibble 2 or 6).
   Its payload (after the 2-byte counter) is the HTTP response; ack counter = its counter + 1.
4. For registration and session init: ACK, expect FINISH (failure to get FINISH is not fatal) [OBS]. For ctrl: ACK, and the
   channel stays open.

Session init and ctrl `Host` headers use the console address and port chosen in 9.8 [OBS].

**Ctrl messages over RUDP.** Each ctrl message (8-byte ctrl header + encrypted payload, section 4.5) is the payload of one DATA
frame. Keep it for re-send until acknowledged: re-send after 400 ms, give up after 25 tries; at most 16 in flight [OBS]. An
acknowledgement with value v releases every kept frame whose counter + 1 ≤ v (16-bit wraparound).

**Receiving during ctrl** (per frame and per sub-message):

| Subtype | Action | Ctrl message starts at data offset |
|---|---|---|
| `0x12`, `0x26`, `0x36` | data[2..4] acknowledges ours; send ACK | 8, 6, 2 [OBS] |
| `0x02` | send ACK | 2 |
| `0x24` | data[2..4] acknowledges ours; no ctrl message | – |
| `0xC0` | FINISH: ctrl ended | – |
| other | send ACK | 4 [OBS] |

Accept a ctrl message only when its 4-byte length field equals the remaining size minus 8 [OBS].

**Clarifications (2026-12-11, answers to the implementer) [OBS].**

1. Each INIT, COOKIE, SESSION and DATA carries the counter's current value, then the counter advances: the first INIT carries
   the initial random value itself, the COOKIE carries initial + 1. The SESSION frame and its DATA sub-message carry the same
   value (one step only).
2. ACK carries the next value we would use (not yet used by any frame).
3. One RUDP instance for the whole connection: registration, session init and ctrl share the same tag and the same counter,
   which keeps counting. Each of the three still starts with its own INIT and COOKIE.
4. The reference reads the HTTP response from **one** DATA frame (the first frame or sub-message whose subtype low nibble is 2
   or 6) and does not concatenate frames. For registration, if that frame holds less than header + `Content-Length`, it is a
   failure. That DATA frame is not acknowledged separately: the ACK of step 4 (ack counter = its counter + 1) covers it.
5. In this exchange the payload always starts at data offset 2, whatever the subtype. The per-subtype offsets apply only to
   ctrl messages received after the ctrl response.
6. `E` uses the HMAC key of the target, as everywhere in 3.2: PS5 1.0 → `HMAC_KEY_PS5`, PS4 10.0 → `HMAC_KEY_PS4`
   (not pre-10). The vectors were computed that way.
7. Our sid, our hashed id, data1 and data2 are made once per connection and used for both holes.
8. After our ACCEPT the reference waits only for the console's ACCEPT. Any other session message meanwhile (a RESULT for our
   ACCEPT included) is dropped. Whether the console sends that RESULT is [UNVERIFIED]; do not wait for it.

**Crypt counter quirks [OBS].** For a PS5 over RUDP, the local RP-crypt counter of ctrl is advanced by one extra step right after
the ctrl request is built. The LOGIN_PIN reply over RUDP is encrypted with (counter − 1) of the value it takes. Verify both on
a console.

## 9.11 Data socket, Senkusha and the switch

1. Do **not** wait for SESSION_ID before the data hole [OBS]. After the ctrl response, wait up to 10 s for SESSION_ID, a login
   PIN request or a ctrl failure; whatever comes (timeout included), build the data OFFER and run 9.8 again (the console sends a
   second OFFER). Then wait 5 s more for SESSION_ID; if none, make a fallback session id (decimal seconds of a monotonic clock
   followed by base64 of 48 random bytes) and go on. The console seems to send SESSION_ID only once the data hole exists, and
   ends ctrl with FINISH after about 30 s without it [OBS in the contributor's field test]. The feature messages of the LAN flow are sent
   when SESSION_ID arrives or the fallback id is set. LOGIN and other console messages use the normal remote counter.
2. Run Senkusha (6.4) on the data socket, which is already connected to the console: no port 9297.
3. Send the ctrl message type `0x000D` with a 16-byte random payload, **not encrypted** (DATA payload =
   `00 00 00 10 00 0D 00 00` + 16 random bytes) [OBS]. Wait for ctrl message `0x0034` (SWITCH_TO_STREAM_CONNECTION, empty payload).
   Ignore extra copies.
4. Run the Takion stream (sections 5-8) on the same data socket: no port 9296.

## 9.12 End and errors

- At the end, `DELETE https://web.np.playstation.com/api/sessionManager/v1/remotePlaySessions/<sessionId>/members/me`, wait up to 3 s
  for "member deleted" or "session deleted", close the WebSocket, remove the UPnP mappings.
- Errors to show apart: sign-in needed (token refresh rejected), PSN unreachable, console not answering (9.5 timeout), no
  working candidate (9.8 step 4), registration refused.
- Not in the first version [recommended]: random-allocation NATs (the reference opens 250 extra sockets with TTL 2 to guess
  ports), IPv6, PS4. CGNAT on both ends can make every candidate fail; there is no relay.

## 9.13 PS4 (outline only)

The PS4 is started differently: `GET https://asm.np.community.playstation.net/asm/v1/apps/me/baseUrls/userProfile` → `url`;
then `POST <url>/v1/users/<onlineId>/remoteConsole/wakeUp?platform=PS4` with
`{"data":{"clientType":"Windows","data1":"…","data2":"…","roomId":0,"protocolVer":"10.0","sessionId":"…"},"dataTypeSuffix":"remotePlay"}`.
Only the account's main PS4 can be reached; its duid comes from the "member created" notification. Not specified further.

## 9.14 Implementation notes for DELOS (not protocol)

| Piece | Suggested home | Hook into existing code |
|---|---|---|
| Tokens with duid and refresh | `ps/remote/PsnTokens.kt` | `PsOAuth` gets an internet variant; `PsShell` stores tokens |
| PSN API and push WebSocket (OkHttp) | `ps/remote/PsnApi.kt`, `PsnPush.kt` | none |
| STUN, UPnP (optional), candidates, check packets | `ps/remote/PsHolePunch.kt` | none |
| RUDP | `ps/remote/PsRudp.kt` | a transport interface used by `PsRegistrationClient` and `PsCtrl` (TCP today) |
| Data socket | – | `PsSenkusha` and `PsStream` accept an already connected `DatagramSocket` instead of host + fixed port |
| Flow | `ps/remote/PsRemoteConnect.kt` | `PsConnection` picks LAN or internet; console list shows PSN consoles |

Everything internet-specific stays in `ps/remote/`, so upstream changes to the LAN code merge cleanly.

## 9.15 Open questions (verify on a console)

| # | Question |
|---|---|
| R1 | Is the hashed id (0x04, 20 bytes) checked by the console, or any random value accepted? |
| R2 | Meaning of `skey`, `natType` values and of the ack trailer `00 92` |
| R3 | Do the crypt counter quirks of 9.10 hold on current firmware? |
| R4 | Does a LAN-paired console's regist key work without the internet registration (would skip 9.9)? |
| R5 | Effective bitrate and MTU over a typical home uplink (Senkusha result) |
| R6 | Behaviour when the console is already in a LAN session (decides how fast the Wi-Fi to internet handover can be) |
| R7 | Does the internet registration, made at every connection, replace the console's stored LAN registration for this client? |
| R8 | Does a PS5 waking from rest mode over the internet join the session within the 30 s wait? |
| R9 | How long does the console keep a session after the client vanished (no DELETE), and does it then rest or stay on? |
| R10 | A login PIN request over the internet (9.11 step 1): not handled by DELOS yet |
