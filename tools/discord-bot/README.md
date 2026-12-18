# DELOS bot (Discord)

The bot of the DELOS Discord server. It runs 24/7 as a container (linux/arm64 or amd64).

| Feature | Where | How |
|---|---|---|
| Release announcement | `📣・announcements` | A new published release of a watched repository: an embed with the summary line of its changelog section, download links (release page, APKs, Obtainium, website, in-app update for Android), published to followers of the news channel |
| Full changelog | `📝・changelog` | The repository's platform section (Android, Linux, Apple) of `## [X.Y.Z]` in the shared DELOS changelog ([DELOS-STREAM/.github `CHANGELOG.md`](https://github.com/DELOS-STREAM/.github/blob/main/CHANGELOG.md), else the release text), one embed per heading, split at list items to fit Discord's limits |
| General release ping | `general` | One `@everyone` notice after the announcement and changelog, linking both channels. Skipped if the bot cannot see `general`; betas and release candidates never ping |
| Beta | `🧪・beta-testing` | A beta (`vX.Y.Z-beta.N`) goes only there, mentioning the Tester role; skipped when the bot cannot see that channel. A release candidate (`vX.Y.Z-rc.N`) only checks that the release build passes and is not announced anywhere |
| GitHub issues and pull requests | `🐙・github-issues` | Every new one in a watched repository. The bot creates the channel in the DEVELOPMENT category when it is missing: everyone reads, only the bot writes |
| New forum post | `💡・ideas`, every `*-help` forum | Adds **New**, infers a platform tag only if none is present, and replies with a thank-you or a short topic-specific checklist. Keeps user tags within Discord’s five-tag limit |
| Forum post → GitHub | Same forums | A moderator reacts 🐙 or `:delosGitHub:` on the starter. The issue is routed by forum and platform tags; the post becomes **Planned** (idea) or **Investigating** (help) and receives the issue link |
| GitHub → ideas | `💡・ideas` | A new open issue with the `idea` label gets its own **Planned** post |
| Fixed and shipped | Same forums | A completed issue (or all completed split issues) makes the post **Fixed**, with a commit or PR link when available. A subsequent public release makes it **Solved**, replies and archives without locking. Not planned or duplicate issues become **Closed**. Existing **Done** tags count as **Solved** |
| Forum moderation | Same forums | `/solved [note]` and `/close [reason]` archive; `/reopen` unarchives. If the poster says it works, they or a moderator can confirm the bot’s one-time ✅ prompt to mark it solved |
| Recurrence | Same forums | A “still broken” reply in a **Solved** or **Fixed** post reopens it when written by its author (or anyone if no issue is linked), except moderators. The bot asks for a diagnostic log and version, and posts the link in a visible moderators channel if available |
| Polls | Text channels and threads | Moderators use `/poll create question options [duration] [multiple]` or `/poll ideas [duration]`. The bot posts native polls, then reports finalized winners or ties once, linking the winning ideas. Durations are in hours (1–168; default 24) |
| Bot emotes | Across the server | Uses the DELOS emotes when available, with Unicode fallbacks; reaction controls are `:delosGitHub:` (🐙 also works) and ✅; the bot names `:delosGitHub:` in its replies |
| DELOS enjoyer | `👋・welcome` | The bot creates the self-assigned role `🎮 DELOS enjoyer` and posts one button that gives or drops it |
| Slash commands | anywhere | `/download`, `/changelog [version] [platform]` (Android or Linux, from the shared changelog), `/faq`, `/enjoyer`, `/status` (moderators: last checks and problems) |

The first run remembers existing releases and issues and posts none of them. The bot does not backfill old forum greetings. SQLite in the `delos-bot-data` volume preserves links, split issues, lifecycle states, release ordering, and solved prompts across upgrades.

Channels are found by the name after `・`, roles by the end of their name (`🧪 Tester`), so renaming the emoji or the bot's own role changes nothing.

## Setup

1. Discord Developer Portal → the application → **Bot**: copy the token and turn on **Message Content Intent** (the text of an idea post goes into its issue; for bots on under 100 servers it needs no review).
2. Invite it with `bot` and `applications.commands` and permissions `563278787112016` (including **Send Polls** and **Mention @everyone**). For an existing installation, grant Send Polls in the channels that host polls:
   `https://discord.com/oauth2/authorize?client_id=<APPLICATION_ID>&scope=bot+applications.commands&permissions=563278787112016&guild_id=<GUILD_ID>&disable_guild_select=true`
3. Private channels (`🧪・beta-testing`, moderators) are invisible to the bot until its role is added to them.
4. `cp .env.example .env`, fill in `DISCORD_TOKEN` and `GITHUB_TOKEN`, `chmod 600 .env`. `GITHUB_TOKEN` is a fine-grained token (resource owner DELOS-STREAM) for DELOS-android and DELOS-apple with **Issues: Read and write** (needed for ideas → GitHub; without it everything else works). The organisation allows at most 366 days: the current token expires on 2027-12-01; create a new one before then and replace it in `.env`.

For bug reports, the moderator reaction on the starter publishes the current human discussion in order, not bot status messages.
Review the whole thread and its files before reacting: do not publish personal or sensitive material. Discord mentions and media
URLs are removed from the copied text. Long discussions continue in GitHub issue comments.
The bot downloads supported images and videos to a temporary directory, attaches them to the GitHub issue using
[GitHub CLI](https://docs.github.com/en/github-cli/github-cli/attaching-files-with-github-cli), and deletes the local copies.
The token needs Issues write and GitHub push access for attachments. The bot reports unsupported, oversized, or unsuccessful
uploads in Discord; it never links to the original files from the issue.

## Run (Docker or colima)

```sh
docker compose up -d --build      # start or update after a code change
docker compose logs -f delos-bot  # logs
docker compose down               # stop (the state volume stays)
```

To rotate the token: Developer Portal → Bot → Reset Token, put the new one into `.env`, `docker compose up -d`.

## Tests

```sh
python3 -m venv .venv && .venv/bin/pip install -r requirements.txt pytest && .venv/bin/python -m pytest -q tests
```
