# Security policy

## Supported versions

| Version | Supported |
|---|---|
| The latest release | Yes |
| Current `main` | Yes |
| Older releases | No: update to the latest release |

Reports against the latest release and the current `main` are handled.

## Reporting a vulnerability

Report it privately through GitHub: [Report a vulnerability](https://github.com/DELOS-STREAM/DELOS-android/security/advisories/new)
(repository → Security → Advisories → Report a vulnerability). Do not open a public issue and do not post details in
a discussion or a pull request.

Include the Delos version or commit, the device and Android version, the host software and version, and the steps
that show the problem. Remove addresses, PC names and keys from logs.

Delos is maintained by the small DELOS team. A report is answered as soon as the team can; there is no guaranteed
response time. A fix is published with a note in the [DELOS changelog](https://github.com/DELOS-STREAM/.github/blob/main/CHANGELOG.md), and the reporter is credited unless they prefer
not to be.

## Scope

| In scope | Out of scope |
|---|---|
| The Delos Android app: this repository, including the native code under `app/src/main/jni/` | The host software on the PC ([Vibepollo](https://github.com/Nonary/Vibepollo), [Apollo](https://github.com/ClassicOldSong/Apollo), [Sunshine](https://github.com/LizardByte/Sunshine)): report there |
| The streaming core fork [DELOS-STREAM/Delos-common-c](https://github.com/DELOS-STREAM/Delos-common-c) | Problems that need a rooted or already compromised device |
| The metadata service in `tools/metadata-worker/` and the report service in `tools/report-worker/` | The third-party services Delos reads from (SteamGridDB, HowLongToBeat, IGDB, PCGamingWiki, Steam) |
| The GitHub workflow and the build files of this repository | A stream that the host sends without encryption (see "What is encrypted") |

A problem inherited from Moonlight or Artemis is in scope; it is also reported upstream.

## Security model

Delos connects to a paired PC or registered PlayStation console and internet services for artwork and game facts.
The paired PC or registered console sends video and audio and receives the user's input.

### Pairing and identity

- Delos creates one key pair and certificate on the device at first use.
- Pairing uses the GameStream pairing protocol over the PC's HTTP port. The PIN is never sent: both sides prove
  that they know it, so someone who only listens or relays cannot complete a pairing.
- Pairing stores the PC's certificate. Every later request to the paired PC (app list, launch, the session key,
  runtime bitrate, the link test's token) uses HTTPS with Delos's client certificate, and the PC's certificate
  is pinned to the stored one.
- A pairing link or a launch link opened from outside Delos (`art://`, a shortcut made by another app, an opened
  `.art` file) asks the user before it does anything. These prompts are the only confirmation dialogs in Delos.
- PlayStation trust uses PSN sign-in followed by registration with the PIN shown by the console, not GameStream
  certificate pairing. Sign-in obtains the PSN account ID; registration stores the console credentials used for
  later sessions. Sony's sign-in page runs in a JavaScript-enabled WebView; the app exchanges the authorization
  code for an account ID rather than collecting the password (`PsOAuth`, `PsSignInActivity`, `PsConsoleStore`). The page's cookies
  and web storage are deleted when it closes and at Sign out of PSN, and never enter a backup (`forgetPsSignInPage`).
  DELOS for Linux shows the page in a JavaFX WebView in a window of its own (`PsDesktopSignIn`, `LinuxPsSignIn`): its
  cookies stay in memory for that one sign-in and its web storage in a temporary folder deleted when the window closes.
  Only when that window cannot open (no GTK 3 or ALSA library on the system) does the page open in the system browser, with the
  redirect address taken from the clipboard.
- Internet play (Android and DELOS for Linux) is opt-in (PlayStation settings → Network → Play over the internet). Turning it on
  signs in once and keeps PSN access and refresh tokens (`PsnTokenStore`), used only for internet play of a PS5 that is not on
  the local network (`ps/remote/`). The tokens include the `psn:clientapp` scope, so they are account credentials: they
  are never logged, and at rest they are sealed with AES-GCM under a non-exportable Android Keystore key without user
  authentication (IV and ciphertext in the preferences; a key that cannot be used counts as signed out, never plain
  text). This protects against a copied data partition or file-level extraction, not against code running as the app.
  DELOS for Linux has no Keystore of that kind: the record is sealed the same way under a random 256-bit key in
  `psn_tokens.key` in DELOS's data directory, created readable by the user only (0600; `FileSeal`). That keeps the
  tokens out of the preferences, backups and logs as plain text, not from other processes of the same user. Its sign-in
  is the same as pairing's (above).
  Turning internet play off keeps the sealed tokens (so turning it on again needs no new sign-in); they are not used while it
  is off. **Sign out of PSN** (under the switch, after a confirmation), a refused refresh, pairing a console with another
  PSN account, removing the last paired
  PlayStation, or uninstalling deletes the tokens, the account and the console matches; there is no known server-side
  revoke for this client, and the PSN account page can sign out every device. DELOS for Linux's uninstaller
  (`delos-installer.sh --uninstall`, `uninstall-user.sh`) keeps the settings and paired consoles in the data directory
  but deletes the sealed record and its key (`ps_psn.json`, `psn_tokens.key`), also the Flatpak's; `pacman -R` or
  `flatpak uninstall` alone cannot reach a user's data and leave them (Sign out of PSN first). The preferences are excluded from backup
  and device transfer and the Keystore key never leaves the device, so a restore cannot bring an old sign-in back. With
  internet play off, pairing's sign-in is the plain one above (no device id, nothing kept but the account ID). The client presents itself to PSN as Sony's Windows Remote Play client; this is not an official Sony feature
  (the settings say so). Over the internet the
  console is reached by a direct UDP path (hole punching, no relay); it is authenticated by the PSN session and by a
  registration whose keys derive from the console's PSN `customData1` and the account ID, and the stream keeps the
  same encryption as on the LAN.
- XBOX console play is being developed: **only debug builds contain its screens, its sign-in and its transport library**
  (`libxbox-transport.so`); no release does. The start screen's XBOX side asks the network only with a signed-in account or when the player signs in; the test screen
  (`XboxFirstLightActivity`) can be started by DELOS itself (Settings → About) and the adb shell only. Its cloud part asks for the account's cloud logins and titles when
  it is opened and starts a title only when the button for it is pressed; titles, their ids and names are shown and never logged. A session that was not ended
  is written down (its address, a hash of the account and the time) and ended at the next start of the app, or when the XBOX side shows, by the account that started it; without a known
  account it is forgotten at sign-out. The player approves the
  sign-in with a code on Microsoft's own page on any device, so DELOS never sees the password. DELOS keeps one credential, the Microsoft refresh
  token (`XboxTokenStore`): sealed with AES-GCM under a non-exportable Android Keystore key of its own without user authentication, as the
  PlayStation tokens are. Microsoft replaces it on use and the new one is stored at once; its reported lifetime is about 90 days. It is deleted by
  **Sign out** (its Undo can take it back from the running app's memory, nothing stays on the device), when Microsoft refuses it (`invalid_grant`), when its key cannot be used, and with the app. Signing out does
  not revoke it at Microsoft. The player's gamertag, his real name where Microsoft gives it to his own account, and his Gamerscore are kept sealed the same way and his picture as a file in the app's cache (`XboxProfileCache`); they go with the
  sign-in. The names and ids of the consoles on the start screen, and the name the player gives one, are in the app's private preferences, which no backup holds; the given name is never
  sent anywhere and goes with **Sign out**. Access, user, XSTS, streaming and transfer tokens stay in memory only. Nothing of these, nor codes, names, console ids
  or addresses, is logged (`XboxLog`). DELOS declares itself to the service as Microsoft's web client on Windows; this is not an official XBOX feature.
  DELOS for Linux has the same in its debug builds (`-PdelosDebug`, `libdelos-xbox-transport.so`), without the test screen. It has no Keystore:
  the refresh token and the profile are sealed the same way under a random 256-bit key in `xbox_tokens.key` in DELOS's
  data directory, created readable by the user only (0600; `FileSeal`), which keeps them out of backups and logs as plain text but not from this user's own
  processes. The uninstaller, which releases carry, does not know them: Sign out before a debug build is removed.
- DELOS for Linux updates itself only after the user presses **Update** ([docs/UPDATES.md](docs/UPDATES.md#delos-for-linux)):
  the release file comes over HTTPS from the DELOS-STREAM/DELOS-linux release and is installed only when its SHA-256 matches
  the release's `SHA256SUMS`. The standard package runs the archive's own `install-user.sh` as the user; the Arch package
  runs `pkexec pacman -U`, so the system asks for the password; the Flatpak installs the bundle with the host's
  `flatpak` through `flatpak-spawn --host`. For that the Flatpak holds `--talk-name=org.freedesktop.Flatpak` (owner,
  2026-12-18), which lets DELOS run commands outside its sandbox: the Flatpak's sandbox does not separate DELOS from the
  user's account.

### What is encrypted

For PC streams, Delos shows whether video, audio and control are encrypted.

| Part | Encrypted |
|---|---|
| Requests to a paired PC | Always: HTTPS with the pinned certificate |
| Controller, keyboard and mouse input | Always, with the session key that travels over that HTTPS connection |
| Control stream | When the host supports the encrypted control stream |
| Audio | When the host offers audio encryption; Delos always asks for it |
| Video | When the host offers or requires video encryption; Delos asks for it on devices with AES instructions |
| Pairing and the first, unpaired contact with a PC | No: plain HTTP by protocol design. It carries the PC's name and state, not user data |
| Artwork and game facts from the internet | Always: HTTPS |
| PlayStation Takion AV payloads, controller feedback and microphone packets | Encrypted with the session keystream at key position + 16 and authenticated with GMAC |
| PlayStation Takion DATA and DATA_ACK chunks | Authenticated with GMAC after session keys exist, but not encrypted |
| PlayStation Senkusha network test (UDP 9297) | No encryption |
| PlayStation discovery and wake (UDP 9302/987) | No encryption |
| XBOX sign-in and session calls (debug builds only) | Always: HTTPS; a redirect is not followed |
| XBOX console stream (debug builds only) | Always: DTLS, with SRTP for media, the microphone included; the console's certificate is checked against the fingerprint the streaming service gave over HTTPS |

**Encryption of PC video and audio is the host's choice.** A host may leave them in clear on a local network. Delos
cannot switch them on, does not refuse such a stream, and has no setting that forces encryption; it shows the
state so the user can change the host's setting. While video and audio are in clear, anyone on the network path
can watch and listen, and Delos cannot tell where those packets come from. Details:
[docs/STREAM_QUALITY.md](docs/STREAM_QUALITY.md#stream-encryption).

PlayStation stream encryption is implemented by `ps/PsStream.kt`, `ps/PsGkCrypt.kt` and `ps/PsVideo.kt`;
it does not use the PC host's encryption setting. See [docs/PS_REMOTE_PLAY.md](docs/PS_REMOTE_PLAY.md).

### Discord report publication

| Data | Access and lifetime |
|---|---|
| Report discussion and media | A forum moderator reviews the current thread for private data and approves publication with the GitHub reaction. Media is cached in a private temporary directory only during transfer, then removed locally. GitHub stores published text and attachments under the destination issue's access rules. The bot does not publish signed Discord file URLs. |
| A reporter's diagnostic log | A log the post's author sends in a post linked to an open issue is published by the bot without a moderator: its text goes into a comment and the whole file to the repository's public `reports` branch, where it stays until it is deleted. Only a file that starts as a DELOS diagnostic report counts; DELOS removes addresses, names, ids and keys before it writes one. Any other file or reply waits for a moderator. |

### Network

- Delos does not normally run a TCP server. It binds UDP sockets that receive network input: PC discovery, streams and link tests,
  PlayStation discovery replies, registration replies, Takion streams and Senkusha tests. PlayStation discovery
  prefers local UDP ports 9303–9319 and falls back to an OS-assigned port; replies are unauthenticated. Takion and
  Senkusha use OS-assigned local ports. PC link-test packets count only with the expected PC address and token
  sent over HTTPS.
- **A LAN address is never trusted by itself.** Whether an address is private, link-local or public decides only
  technical details: which address is stored, packet size, whether the public address is looked up. It never
  replaces pairing, the pinned certificate or encryption.
- Outbound cleartext HTTP is allowed for the GameStream protocol to the PC. Clients of internet services use HTTPS.

| Local listener | When and where | Access and lifetime | Data |
|---|---|---|---|
| SteamGridDB phone entry (HTTP) | While the **Scan QR code** screen (Settings → Covers) is open; a single site-local Wi-Fi/Ethernet IPv4 address and an OS-assigned port | Exact path with a random 48-bit token (8 URL characters), matching HTTP Host, no cross-site form submission; stops on Back, after five minutes, or after the first successful key | The submitted key is unencrypted on the LAN. Use a trusted network; the key is not echoed or logged, is checked over HTTPS with SteamGridDB, and only a valid key is saved in app preferences. |
| DELOS for Linux Discord status (client of the local Discord app's `discord-ipc-N` Unix socket, no network) | While DELOS for Linux runs, Discord runs and the profile's Discord status row is on (on by default) | Only Discord's own socket in the user's runtime or temp folder (also its Flatpak and Snap folders); DELOS listens on nothing and sends no token or account data | Sent: the library state, or the streamed game's name, its Steam cover address and the stream's start time, shown on the player's Discord profile; cleared when DELOS closes or the row is turned off |
| DELOS for Linux single-instance socket (Unix domain, no network) | While DELOS for Linux runs: `$XDG_RUNTIME_DIR/delos-<display>.sock` (one per display session, so a DELOS left on the desktop never takes a start in Game Mode; the Flatpak's in `app/<its id>/` there, the one folder all its starts share), else the same name in DELOS's cache folder | Mode 0600 in the user's own runtime folder, so only the same user's programs can connect; removed on exit, replaced when a crashed run left it | One line per later start: an `art://` link or nothing. The link is not trusted: pairing or starting a game still asks in DELOS first |

Outbound connections:

| To | When | What is sent |
|---|---|---|
| The PC | Discovery (mDNS on the local network), pairing, library, stream | As above |
| PlayStation console, UDP 9302 (PS5) and 987 (PS4) | Discovery and wake, including discovery broadcast to `255.255.255.255` | Search text or registration-key-derived wake credential; replies reach the bound local port (9303–9319 preferred, OS-assigned fallback) |
| PlayStation console, TCP and UDP 9295 | PIN registration, session initialization and TCP control; UDP SRC2/SRC3 registration messages | Registration and session protocol data, account identity and control data |
| PlayStation console, UDP 9296 | Takion stream | Session handshake, feedback and, when enabled, Opus microphone audio for console voice chat (Android: with the microphone permission; DELOS for Linux: the default recording device through Java Sound) |
| PlayStation console, UDP 9297 | Senkusha network test before streaming | Unencrypted negotiation and echo probes |
| `auth.api.sonyentertainmentnetwork.com/2.0/oauth/authorize` (HTTPS) | PSN sign-in: Android in a JavaScript-enabled WebView; DELOS for Linux in a JavaScript-enabled JavaFX WebView in its own window, the system browser only when that window cannot open | OAuth client ID, scopes and redirect URL; Sony receives the sign-in |
| `auth.api.sonyentertainmentnetwork.com/2.0/oauth/token` and `/token/<access_token>` (HTTPS) | Authorization-code exchange and account-ID lookup | Authorization code or access token and Basic client credentials |
| `https://remoteplay.dl.playstation.net/remoteplay/redirect` | OAuth redirect target | Android: the WebView intercepts the authorization code instead of loading this URL. DELOS for Linux: its sign-in window takes the code as soon as its page's address becomes this URL with a code, stops the page and closes. Only when that window cannot open: the browser loads it and the user copies its address; DELOS reads the clipboard every 0.5 s only while the sign-in step waits, takes only text that is new since the step began, starts with this exact URL and carries a code. Either way the code is exchanged at once and only the account ID is kept. No local listener: Sony's client accepts only this redirect URL, so a loopback callback cannot receive it |
| `web.np.playstation.com/api/cloudAssistedNavigation` and `/api/sessionManager` (HTTPS) | Internet play (Android and DELOS for Linux) of a PS5 not found on the local network | PSN access token, the console list request, a Remote Play session, the start command and session messages carrying this device's network addresses (local, public) and ports |
| `mobile-pushcl.np.communication.playstation.net` (HTTPS), then the push server it names (`wss://<host>/np/pushNotification`, only a host under `playstation.net`) | Internet play (Android and DELOS for Linux), for the length of the connection setup and the stream | PSN access token; Sony pushes the session's notifications |
| `stun.l.google.com`, `stun1.l.google.com` to `stun4.l.google.com` (UDP 19302), `stun.cloudflare.com` (UDP 3478) | Internet play (Android and DELOS for Linux), at every connection, all at once with one server per address: up to four for the control path, up to three for the stream path | STUN Binding requests; the servers see the public IP address and port |
| The PS5 over the internet (UDP, the address and port PSN signalling gives) | Internet play (Android and DELOS for Linux) | Connectivity checks, then registration, session and control over RUDP, Senkusha and the Takion stream, as on the LAN |
| `login.microsoftonline.com/consumers/oauth2/v2.0/devicecode` and `/token` (HTTPS), debug builds only | XBOX sign-in and token renewal | Client id and scopes, then the device code or the refresh token |
| `login.live.com/oauth20_token.srf` (HTTPS), debug builds only | Each XBOX session, when the service asks for it | The refresh token, for a transfer token |
| `user.auth.xboxlive.com` and `xsts.auth.xboxlive.com` (HTTPS), debug builds only | After an XBOX sign-in or renewal | Microsoft's access token, then the user token |
| `xhome.gssv-play-prod.xboxlive.com` and the region hosts it names, only under `xboxlive.com` (HTTPS), debug builds only | XBOX streaming login and session; the console list at the app's start, on Refresh, and when the XBOX side shows after a list that did not come or is five minutes old | Streaming token, console id, language, time zone, the declared device, the connection's offer and this device's local addresses |
| `xgpuweb.gssv-play-prod.xboxlive.com`, `xgpuwebf2p.gssv-play-prod.xboxlive.com` and the region hosts they name, only under `xboxlive.com` (HTTPS), debug builds only | The cloud library while it is shown (at most every ten minutes, after a failed check every minute) and on Refresh, the start screen's Cloud gaming half (plan and hours, at most every ten minutes), the wait for a game and a session that still runs, the cloud part of the XBOX test screen, a cloud stream, a cloud session left by a crash | Streaming token, title id, language, time zone, the declared device, the connection's offer and this device's local addresses |
| The test servers of the cloud's regions, as the login names them (ICMP, TCP 443 and 80, UDP 3478), debug builds only | "Measure the way to the regions" on the XBOX test screen | An echo, connections without data, an empty STUN question |
| `<region>.handler.control.monitor.azure.com` (TCP 443), Azure in the regions the cloud login lists (19 in December 2026), debug builds only | While the XBOX settings are open and an account is signed in, and again when the list of servers opens with numbers older than a minute; never at the app's start or beside a stream | Up to three connections each, opened and closed: no TLS, no data, no account |
| `{region}.handler.control.monitor.azure.com` and `{region}.api.cognitive.microsoft.com` for the regions the login lists (TCP 443), debug builds only | The same button | Nothing: a connection is opened, timed and closed |
| `contentaccess.exp.xboxservices.com/all/v1` (HTTPS), debug builds only | With the cloud library's check, and "The play time that is left" on the XBOX test screen | A Store token of the account, the country, a random id |
| `catalog.gamepass.com/v3/products` and `/sigls/v2` (HTTPS), debug builds only | With the cloud library's check, its games' full records ahead, names on the XBOX test screen | Product ids of the whole catalogue or of new games, country, language, a random id; no account |
| The addresses of pictures the catalogue names, only hosts under `s-microsoft.com` and `xboxservices.com`, redirects not followed (HTTPS), debug builds only | The covers of the whole catalogue ahead (on a network that is not metered, not during a stream), a game's pictures when it is looked at | Nothing but the address and a size; no token |
| The addresses of trailers the catalogue names, only hosts under `s-microsoft.com`, `xboxservices.com` and (12 of 3,933) `steamstatic.com` (HTTPS), debug builds only | Game info of a cloud game with trailers: a still of each is made when they show, and when the player plays one. The host's own playlist names the files that follow, and its redirects are followed | Media requests with nothing but the address; no token, no account |
| XBOX's cloud servers (UDP, the addresses the service gives), debug builds only | A cloud stream | As to an XBOX console, the microphone included |
| `xccs.xboxlive.com/lists/devices` (HTTPS), debug builds only | When the streaming service lists no console | An Xbox Live token |
| `xccs.xboxlive.com/commands` (HTTPS), debug builds only | Sleep mode in the stream menu of an XBOX stream; "Play from the console" on a game, once its stream is connected | An Xbox Live token, the console id, the command, with it the product id of the chosen game, a random id |
| `xccs.xboxlive.com/lists/installedApps` (HTTPS), debug builds only | When the start card or Game info of a Game Pass game opens, at most once a minute for each console; a button on the XBOX test screen. The answer stays in memory | An Xbox Live token, the console id |
| `xccs.xboxlive.com/commands`, `/opStatus` (HTTPS), debug builds only, from the test screen | One button each ("Play from the console"), never by itself | An Xbox Live token, the console id, the product id of the chosen game, the id of the operation, a random id |
| `profile.xboxlive.com/users/me/profile/settings` (HTTPS), debug builds only | While signed in, when the XBOX side shows, at most every five minutes, after a sign-in and on Refresh | An Xbox Live token |
| The picture address the profile names, only hosts under `xboxlive.com` and `s-microsoft.com`, redirects not followed (HTTPS), debug builds only | With the profile, when the player has a picture | Nothing but the address; no token |
| The XBOX console (UDP, the addresses the service gives), debug builds only | While a stream from it plays, and for the tests of the XBOX test screen | Connectivity checks, DTLS, reception reports, channel messages; when the player turned the microphone on and the session took it, his voice as Opus (with the microphone permission; not while muted or with another app in front). DELOS never stores or logs it |
| `images.igdb.com` (HTTPS) | Game images are displayed | Image-ID and size requests |
| `store.steampowered.com` (HTTPS) | The user opens a Steam store link | App-ID URL |
| Steam media URLs on `*.steamstatic.com` and `*.steampowered.com` (HTTPS) | Trailers and screenshots supplied by the metadata service | Media requests; the service filters these host suffixes |
| SteamGridDB | The user enters their own API key and downloads artwork | App names, the user's key |
| HowLongToBeat | Game facts are loaded; with XBOX's cloud (debug builds only) for the one game the player opens or rests on | App names; the game's English name |
| The Delos metadata service (see below) | Game facts are loaded, in builds that have its address; with XBOX's cloud (debug builds only) for the one game the player opens or rests on | App names; the game's English name, no account |
| `stun.moonlight-stream.org` (Moonlight project) | A PC on the local network is added or found, to learn the public address for streaming from elsewhere | A STUN request; the server sees the public IP address |
| `android.conntest.moonlight-stream.org` (Moonlight project) | A stream fails to connect or is cut off, to tell the user which ports are blocked | A connection test; the server sees the public IP address |
| The Delos report service (see below) | The user reports a problem, or on an Android TV shares the diagnostic log, in builds that have its address | The cleaned diagnostic log, over HTTPS |
| GitHub, in the browser | The user opens a link or reports a problem | What the user submits |
| `api.github.com` | When the Delos interface opens, every 15 minutes while it stays open (never during a stream), and on Settings → About → Check now, unless "Check for updates" is off | A request for the latest release of DELOS-STREAM/DELOS-android with `User-Agent: Delos/<version>`; GitHub sees the public IP address |
| `github.com` and the download host it redirects to | Only when a newer release exists (the checksum list) and after the user presses Update (the APK) | A plain download request |
| `api.github.com` (DELOS for Linux) | As on Android | A request for the release list of DELOS-STREAM/DELOS-linux with `User-Agent: Delos/<version>`; GitHub sees the public IP address |
| `github.com` and its download host (DELOS for Linux) | Only when a newer release exists (`SHA256SUMS`) and after the user presses Update (the package of the install: `tar.gz`, `flatpak` or `pkg.tar.zst`) | A plain download request |

Delos has no Delos account, no analytics and no advertising code. PlayStation pairing requires a PSN account.

### USB devices

| Device channel | When | Access | Data |
|---|---|---|---|
| Wired DualSense (Sony 054c:0ce6, 054c:0df2) | A stream with the wired DualSense setting on (`binding/input/driver/`) | Android's USB permission, asked once; DELOS claims the controller from Android for the stream | Controller input in, rumble, trigger effects, light bar and voice-coil audio out |
| Razer Kishi V3 Pro / V3 Pro XL haptics interface (Razer 1532:0724, 1532:0728, 1532:0729) | A stream (unless Device rumble is on) and the rumble laboratory while it is open, when such a pad is plugged in (`binding/input/razer/`) | Android's USB permission, asked once per plug-in after a toast that says why; only the haptics interface is claimed, the gamepad stays with Android, and the interface is released at the end of the stream, on unplug or when the laboratory closes. DELOS for Apple (macOS) opens the same interface non-exclusively through IOKit with the sandbox's USB entitlement; DELOS for Linux opens its hidraw node, which the package's udev rule lets the logged-in user open | Out: only Razer's rumble frames (output report 2, command 0x0E), nothing while idle. In: the pad's echo of each frame, used only to see whether the haptics still answer. No personal data, nothing stored |

### The metadata service

Genres, themes and native-HDR facts come from IGDB, PCGamingWiki and Steam through a small proxy
(`tools/metadata-worker/`, a Cloudflare Worker). It exists so that the provider credentials never ship in the app:
they are secrets of the Worker. The app sends app names and receives public facts. The service is public and
unauthenticated, limited per address; it stores no user data. A build without the service address shows those
facts as unavailable.

### What Delos stores on the device

Except for exported screenshots and the TV home screen row, this data is in private app storage, which other apps cannot read on an unrooted device.

| Data | Leaves the device in a backup |
|---|---|
| The pairing key and certificate of this device | No |
| The list of PCs: names, addresses, MAC addresses, pinned certificates | No |
| Settings, profiles, per-app settings, streaming time, the SteamGridDB key | No |
| The diagnostic log and crash file | No |
| Downloaded artwork and cached game facts | Yes, where the system backs up app files |
| `ps_consoles`: PSN account ID (`account`), console names, addresses, MAC addresses, registration key (`regist`) and session credential (`morning`) | No: shared preferences are excluded from backup and device transfer |
| `ps_psn` (from the first internet play sign-in until Sign out of PSN, a refused refresh, pairing a console with another PSN account, removing the last PlayStation or uninstalling (on DELOS for Linux through its uninstaller, which keeps the other settings); kept while internet play is off): whether internet play is on; the sealed record of the PSN access and refresh tokens, their expiry and this device's PSN device id (AES-GCM under an Android Keystore key; DELOS for Linux: under the key in `psn_tokens.key`, mode 0600); the PSN user id; each console's PSN device id; the id of a PSN session not yet left | No: shared preferences are excluded from backup and device transfer. DELOS for Linux keeps them in its own data directory and makes no backup |
| PlayStation preferences (`ps_settings`) | No: shared preferences are excluded from backup and device transfer |
| `xbox` (debug builds only): the sealed Microsoft refresh token, until Sign out, a refusal by Microsoft or uninstalling; a hash that stands for the account, until Sign out, also beside its consoles; the ids, names and types of the consoles put on the start screen, only on this device, until they are taken off or Sign out (Undo of either takes them back from the running app's memory; the account's gamertag, real name, Gamerscore and the time they were asked for, sealed, and the player's picture in the app's cache, until the sign-in ends); a random installation id, and the address of a session not ended yet with that hash and its time, which Sign out leaves: it is used only with a token of the account that started it, which a running session keeps in memory until its end, also after Sign out, and forgotten after a day | No: shared preferences are excluded from backup and device transfer |
| `files/xbox-cloud` (debug builds only), not encrypted: the account's cloud library with that hash (which games it may play, what was played last, the plan and its hours), the catalogue's records and pictures, and the ratings and times to beat of the games that were looked at. Sign out deletes all of it but the covers, which are the same for everybody | No |
| `xbox_playtime` (debug builds only): how long and when last each game of XBOX's cloud was played with DELOS, under a hash of the account and the game. It stays after Sign out, until uninstalling | No: shared preferences are excluded from backup and device transfer |
| Stream screenshots exported through MediaStore to shared `Pictures/DELOS` | Outside private app storage; accessible to other apps with Android media access and subject to the user's media-backup settings |
| Android TV home screen row: the 16:9 game cards (`files/tvchannel`), and the PC names, game names and signed launch links of the recently played games in the system TV provider | Cards: yes, where the system backs up app files. The TV provider entries are outside private app storage: the launcher reads them, and the cards reach it through the exported, read-only poster provider, which opens only files inside `cache/boxart` and `files/tvchannel` |

The pairing key is not protected by a password or by the Android Keystore: it relies on the app's private
storage. After restoring a backup to a new device, each PC must be paired again.

PlayStation registration credentials also rely on private preferences rather than Android Keystore protection
(`shell/ps/PsShell.kt`). Screenshots are not protected by private app storage (`utils/StreamScreenshot.kt`).

### Diagnostics

- Delos keeps a small rolling log and, after a crash, a crash file on the device. "Keep diagnostic logs" in
  Settings → About switches both off.
- **Nothing is uploaded automatically.** A log leaves the device only when the user shares it from Settings → About or
  chooses "Report this problem" (or "Report a problem" in Settings → About). In a build that has the report service (below)
  that uploads the cleaned log and opens a GitHub issue draft with its link in the browser for the user to read and
  submit. An Android TV, which has no browser or app to share with, uploads for "Share diagnostic log" too and shows the
  log or the draft as a QR code for the phone. "Save the log to Downloads instead" ("Save the report" in Settings), and a build without the service, save a file to Downloads for the user to
  attach.
- Shared logs pass through the scrubber: IP and MAC addresses, PC and account names, console names, PSN account
  IDs, registration keys, other IDs, keys and tokens are replaced. Known gaps: app (game) titles are not removed,
  and names shorter than three characters are not recognized. Read a report before submitting it.
- How it works: [docs/DIAGNOSTICS.md](docs/DIAGNOSTICS.md).

### Updates

- Delos checks the latest GitHub release when its interface opens and every 15 minutes while it stays open, and offers a newer version in the app. "Check for updates" in
  Settings → About is on by default; off means no request at all. Only `api.github.com` is asked; GitHub sees the IP
  address, nothing else is sent.
- Nothing is installed without the user pressing Update and without Android's own installer prompt. The download is HTTPS
  only (also after redirects) and limited to 250 MB; its SHA-256 must match the `SHA256SUMS.txt` of the same release, else
  the file is deleted and not installed. Android installs an update only when it is signed with the same key as the
  installed Delos.
- The checksum list and the APK come from the same GitHub release, so the checksum detects a damaged or substituted
  download, not a release that was published with a wrong file by someone who holds the release account; the signature
  check of Android covers that case only for the key.
- [docs/UPDATES.md](docs/UPDATES.md#evidence-2026-11-16) records a real signed update, including download,
  verification, Android installation and retained settings and pairing, and lists the remaining cases not verified.

### The report service

The cleaned log of "Report this problem" goes to a small Cloudflare Worker (`tools/report-worker/`, in builds that have
its address) that stores it for 30 days behind a link that nobody can guess and returns the link for the GitHub draft.
The log is cleaned twice: by the app's scrubber on the device, and by the Worker, which repeats the pattern rules
(addresses, e-mail addresses, URL queries, ids, keys and tokens) before it stores the text. Anyone who has the link can
read the log until it expires, and the link in a public issue is public. The Worker holds no credentials, calls no other
service, keeps no address or account, logs no body, and limits uploads per client and per day. It has no endpoint that
lists or deletes reports. Cloudflare, which runs it, sees the sender's IP address like any web host. The link opens on the DELOS site
(`https://delos-stream.com/log/<id>`), which reads the log from the Worker for each visit and stores nothing; its host sees the reader's IP
address and may keep the visited address in its server log. The upload is
started by the user for each report. The service was exercised on Cloudflare with `curl` only (not from the app): [tools/report-worker/README.md](tools/report-worker/README.md).

### Known limits

- Video and audio in clear when the host does not encrypt them (above).
- The first contact with a PC and its pairing are not encrypted; an attacker on the same network can show a fake
  PC in the list, but cannot pair in the user's place without the PIN and cannot read a paired PC's data.
- The legacy help screen opens web pages inside the app when the device has no browser.

## Rules for contributors

The security rules of the project are in [docs/ENGINEERING_RULES.md](docs/ENGINEERING_RULES.md), section 2. A change
that adds a listener, an exported component, an outbound endpoint or stored secret data updates this document in
the same commit.

## DELOS for Linux: the stream's keys

A stream on Linux runs in DELOS's own process (the in-process engine). The paired client key and the pinned host
certificate stay in that process: no other process receives them and no temporary profile is written. Code:
`linux-desktop/.../streaming/NativeStream.kt`.

### Linux metered state and local Flatpak test packaging

At PC stream launch Linux reads only NetworkManager's global `Metered` property
using `org.freedesktop.DBus.Properties.Get` on the system bus. It does not read
connection names, addresses or credentials, or change a connection. Missing
service/tool/permission and a 750 ms timeout return unknown. Diagnostics retain
only the state enum and requested bitrate. This maps Android's metered bitrate
selection to Linux without adding a network listener or internet endpoint.

The local SteamOS test bundle grants network/IPC, X11/Wayland, PulseAudio and
device access for streaming, graphics and controllers; Downloads and the DELOS
Pictures directory serve exports. The optional gamescope WSI uses one user
graphics socket (`xdg-run/gamescope-0`, read-only mount), with its independently
packaged Valve library inside `/app`. Steam's registry file
(`~/.steam/registry.vdf`, read-only mount of that one file) gives the language of
Steam's interface for DELOS's "System default" language when Steam starts DELOS;
only its `language` value is read and nothing of it is stored. It does not expose
the host OS tree or the rest of the user's home. NetworkManager bus access serves
the read-only query above. App data
and pairing remain in the Flatpak identity's private XDG directories. These
packaging permissions do not modify system configuration or other services.
