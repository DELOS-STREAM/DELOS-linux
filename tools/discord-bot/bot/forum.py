"""Discord and GitHub I/O for the shared forum lifecycle."""
import asyncio
import logging
import re

from pathlib import Path
from tempfile import TemporaryDirectory

import aiohttp
import discord

from . import changelog as cl
from . import lifecycle as life
from .routing import ANDROID_REPO, APPLE_REPO, LINUX_REPO, issue_route, plain_name

log = logging.getLogger('delos-bot')
IDEA_EMOJI = '🐙'
IDEA_CUSTOM_EMOJI = 'delosGitHub'
NO_MENTIONS = discord.AllowedMentions.none()
IMAGE_EXTENSIONS = {'.png', '.gif', '.jpg', '.jpeg', '.svg'}
VIDEO_EXTENSIONS = {'.mp4', '.mov', '.webm'}
MAX_VIDEO_BYTES = 100_000_000
MAX_IMAGE_BYTES = 10_000_000
MAX_UPLOAD_FILES = 50
CDN_URL = re.compile(r'https?://(?:cdn\.discordapp\.com|media\.discordapp\.net)/[^\s<>)]+', re.I)
DISCORD_ID = re.compile(r'<(?:@!?|@&|#)\d+>')


def report_text(text):
    """Keep the conversation, but do not publish Discord mentions or signed media links."""
    return DISCORD_ID.sub('[Discord mention]', CDN_URL.sub('[Discord media]', text)).strip()


async def collect_report(thread, starter, cutoff):
    replies = []
    files = list(starter.attachments)
    async for message in thread.history(after=starter, before=cutoff, oldest_first=True, limit=None):
        if message.author.bot:
            continue
        if text := report_text(message.content):
            replies.append(text)
        files.extend(message.attachments)
    return replies, files


async def upload_report_media(github, repo, number, files):
    """Stage local files only for the duration of a batch. Never post their source URLs."""
    skipped = 0
    failed = False
    with TemporaryDirectory(prefix='delos-report-') as cache:
        batch = []
        size = 0

        async def flush():
            nonlocal size, failed
            if not batch:
                return
            try:
                if not await github.attach_media(repo, number, batch):
                    failed = True
            except (OSError, TimeoutError):
                failed = True
            for path in batch:
                path.unlink()
            batch.clear()
            size = 0

        for index, file in enumerate(files, 1):
            extension = Path(file.filename).suffix.lower()
            limit = (MAX_VIDEO_BYTES if extension in VIDEO_EXTENSIONS else
                     MAX_IMAGE_BYTES if extension in IMAGE_EXTENSIONS else 0)
            if not limit or file.size > limit:
                skipped += 1
                continue
            if len(batch) == MAX_UPLOAD_FILES or size + file.size > MAX_VIDEO_BYTES:
                await flush()
            stem = re.sub(r'[^a-zA-Z0-9._-]+', '-', Path(file.filename).stem).strip('.-')
            path = Path(cache) / f'{index}-{stem[:120] or "attachment"}{extension}'
            try:
                written = await file.save(path)
            except (OSError, discord.HTTPException, TimeoutError):
                failed = True
                path.unlink(missing_ok=True)
                continue
            if written != file.size or written > limit:
                failed = True
                path.unlink()
                continue
            batch.append(path)
            size += written
        await flush()
    return skipped, failed


def split_parts(repo: str, number: int, comment: str) -> list[str]:
    """The issue identifiers a closing comment names, in order, without the closed issue."""
    found = []
    for match in re.finditer(r'(?:https://github\.com/([\w.-]+/[\w.-]+)/issues/|([\w.-]+/[\w.-]+)#|(?<![\w/])#)(\d+)\b', comment):
        key = f'{match[1] or match[2] or repo}#{match[3]}'
        if key != f'{repo}#{number}' and key not in found:
            found.append(key)
    return found


def issue_link(key: str) -> str:
    repo, number = key.split('#', 1)
    return f'[#{number}](<https://github.com/{repo}/issues/{number}>)'


class ForumLifecycle:
    """Mixin: DelosBot provides Discord access, Settings, GitHub and an asyncio lock."""

    def forum_kind(self, thread):
        if isinstance(thread, discord.Thread) and thread.guild.id == self.guild_id and isinstance(thread.parent, discord.ForumChannel):
            return life.forum_kind(thread.parent.name)
        return None

    def is_moderator(self, member: discord.Member | None) -> bool:
        if not isinstance(member, discord.Member):
            return False
        names = {role.name.lower() for role in member.roles}
        return member.guild_permissions.manage_messages or any(name.endswith(('owner', 'moderator')) for name in names)

    async def ensure_forum_tags(self, forum):
        existing = {tag.name.casefold() for tag in forum.available_tags}
        missing = [discord.ForumTag(name=name, emoji=discord.PartialEmoji.from_str(
                   self.emote(life.TAG_EMOTES[name], emoji)), moderated=True)
                   for name, emoji in life.TAG_EMOJI.items() if name.casefold() not in existing]
        if not missing:
            return forum.available_tags
        # Never delete a tag (including old Done tags) to make room.
        room = 20 - len(forum.available_tags)
        if len(missing) > room:
            self.problems[f'forum-tags:{forum.id}'] = f'#{plain_name(forum.name)} has insufficient room for state tags'
        else:
            self.problems.pop(f'forum-tags:{forum.id}', None)
        if room <= 0:
            return forum.available_tags
        edited = await forum.edit(available_tags=[*forum.available_tags, *missing[:room]], reason='DELOS forum lifecycle')
        return edited.available_tags

    async def setup_forum_tags(self):
        if self.guild is None:
            return
        async with self.forum_lock:
            for forum in self.guild.forums:
                if life.forum_kind(forum.name):
                    try:
                        await self.ensure_forum_tags(forum)
                    except discord.HTTPException as exc:
                        self.problems[f'forum-tags:{forum.id}'] = f'Cannot manage #{plain_name(forum.name)} tags: {exc}'

    def post_state(self, thread):
        return self.state.post(str(thread.id)) or life.existing_state([tag.name for tag in thread.applied_tags])

    async def set_tags(self, thread, state, platform=None):
        # Query the forum's cached tag list; refresh only when the requested state tag is missing.
        available = thread.parent.available_tags
        if not any(tag.name.casefold() == state.casefold() for tag in available):
            # Refresh over HTTP on cache misses so a just-created tag is not added twice.
            forum = await self.fetch_channel(thread.parent_id)
            available = await self.ensure_forum_tags(forum)
        by_name = {tag.name.casefold(): tag for tag in [*thread.applied_tags, *available]}
        names = life.desired_tags([tag.name for tag in thread.applied_tags], [tag.name for tag in available], state, platform)
        tags = [by_name[name.casefold()] for name in names]
        changes = {}
        if [tag.id for tag in tags] != [tag.id for tag in thread.applied_tags]:
            changes['applied_tags'] = tags
        return await thread.edit(**changes) if changes else thread

    async def transition(self, thread, state, message, *, fixed_at=None, platform=None):
        if thread.archived:
            thread = await thread.edit(archived=False)
        thread = await self.set_tags(thread, state, platform)
        if message:
            await thread.send(message, allowed_mentions=NO_MENTIONS)
        if state in life.TERMINAL:
            await thread.edit(archived=True, locked=False)
        self.state.set_post(str(thread.id), state, fixed_at)

    async def thread_for_id(self, thread_id):
        try:
            thread = self.get_channel(int(thread_id)) or await self.fetch_channel(int(thread_id))
        except discord.NotFound:
            return None
        return thread if self.forum_kind(thread) else None

    async def on_thread_create(self, thread):
        kind = self.forum_kind(thread)
        if not kind or thread.owner_id == self.user.id:
            return
        key = str(thread.id)
        async with self.forum_lock:
            if self.state.is_seen('forum', key) or self.state.is_seen('help', key) or self.state.post(key):
                return
            starter = thread.starter_message
            if starter is None:
                try:
                    starter = await thread.fetch_message(thread.id)
                except discord.NotFound:
                    await asyncio.sleep(1)
                    starter = await thread.fetch_message(thread.id)
            platform, topic = life.classify(thread.name, starter.content)
            route = issue_route(thread.parent.name, {tag.name for tag in thread.applied_tags})
            emoji = self.emote('delosLove', '💛') if kind == 'idea' else self.emote('delosHi', '👋')
            await self.transition(thread, 'New', life.first_reply(kind, topic, route.repo, emoji, self.emote(IDEA_CUSTOM_EMOJI, IDEA_EMOJI)), platform=platform)
            self.state.mark('forum', key)

    async def on_message(self, message):
        thread = message.channel
        kind = self.forum_kind(thread)
        if message.author.bot or not kind or message.id == thread.id:
            return
        key = str(thread.id)
        async with self.forum_lock:
            state = self.post_state(thread)
            issue = self.state.issue_for(key)
            author = message.author.id == thread.owner_id
            reopen = life.automatic_reopen(state, kind, message.content, author=author, linked=issue is not None,
                                           moderator=self.is_moderator(message.author))
            if reopen:
                repo = issue.split('#', 1)[0] if issue else issue_route(
                    thread.parent.name, {tag.name for tag in thread.applied_tags}).repo
                await self.transition(thread, reopen, life.reopened_message(repo, self.emote('delosConfused', '🔎')))
                await self.notify_moderators(thread)
                return
            if not author or not life.reports_solved(message.content):
                return
            if state in life.TERMINAL or self.state.prompt(key):
                return
            if self.state.post(key) is None:
                self.state.set_post(key, state)
            prompt = await thread.send(f'{self.emote("delosHappy", "🙂")} {life.SOLVED_PROMPT}', allowed_mentions=NO_MENTIONS)
            self.state.set_prompt(key, str(prompt.id))
            try:
                await prompt.add_reaction('✅')
            except discord.HTTPException:
                log.warning('Could not add the solved reaction to thread %s', thread.id)

    async def notify_moderators(self, thread):
        for name in ('moderators', 'mod-chat', 'moderation', 'staff'):
            channel = self.channel(name)
            if isinstance(channel, discord.TextChannel) and channel.permissions_for(thread.guild.me).send_messages:
                await channel.send(f'Reopened forum post: <{thread.jump_url}>', allowed_mentions=NO_MENTIONS)
                return

    async def on_raw_reaction_add(self, payload):
        if payload.guild_id != self.guild_id or payload.user_id == self.user.id:
            return
        emoji = payload.emoji.name
        if emoji not in (IDEA_EMOJI, IDEA_CUSTOM_EMOJI, '✅'):
            return
        thread = await self.thread_for_id(str(payload.channel_id))
        if thread is None:
            return
        moderator = self.is_moderator(payload.member)
        key = str(thread.id)
        async with self.forum_lock:
            if self.post_state(thread) in life.TERMINAL:
                return
            if emoji == '✅':
                if self.state.prompt(key) == str(payload.message_id) and (moderator or payload.user_id == thread.owner_id):
                    await self.transition(thread, 'Solved', life.solved_message(emoji=self.state_mark('Solved')))
                    self.state.set_prompt(key, 'confirmed')
                return
            if not moderator or payload.message_id != thread.id or self.state.issue_for(key):
                return
            tags = {tag.name for tag in thread.applied_tags}
            route = issue_route(thread.parent.name, tags)
            if not self.gh.can_write:
                self.problems['ideas'] = 'GITHUB_TOKEN with Issues write access is missing: posts cannot become issues'
                await thread.send(f'{self.emote("delosConfused", "⚠️")} This post could not be sent to GitHub yet.')
                return
            cutoff = discord.utils.utcnow()
            starter = thread.starter_message or await thread.fetch_message(thread.id)
            replies, files = [], []
            if route.kind != 'idea':
                try:
                    replies, files = await collect_report(thread, starter, cutoff)
                except discord.HTTPException:
                    await thread.send('Could not read the full report thread. Check the bot’s Read Message History permission and try again.',
                                      allowed_mentions=NO_MENTIONS)
                    return
            source = 'Idea' if route.kind == 'idea' else f'Report from #{plain_name(thread.parent.name)}'
            body = (f'{report_text(starter.content)}\n\n---\n{source} on the Delos Discord: '
                    f'{thread.jump_url}\nTags: {", ".join(sorted(tags)) or "none"}\n\nCreated by Delos bot from Discord')
            discussion = '\n\n---\n\n'.join(replies)
            if discussion and len(body) + len(discussion) < 60_000:
                body += f'\n\n### Discussion from Discord\n\n{discussion}'
                discussion = ''
            issue = await self.gh.create_issue(route.repo, thread.name, body, labels=list(route.labels), milestone=route.milestone)
            issue_key = f'{route.repo}#{issue["number"]}'
            self.state.link(issue_key, key)
            self.state.mark('issue', issue_key)
            if discussion:
                try:
                    for part in cl.chunks(discussion, 50_000):
                        await self.gh.comment_on_issue(route.repo, issue['number'], f'### Discussion from Discord\n\n{part}')
                except (aiohttp.ClientError, TimeoutError):
                    self.problems['attachment-discussion'] = 'Could not copy the full Discord discussion into issue comments'
                    await thread.send(f'{self.emote("delosConfused", "⚠️")} Some discussion could not be copied to GitHub.',
                                      allowed_mentions=NO_MENTIONS)
            if files:
                skipped, failed = await upload_report_media(self.gh, route.repo, issue['number'], files)
                if failed:
                    self.problems.setdefault('attachments', 'GitHub media upload incomplete: check CLI installation and token push access')
                if skipped or failed:
                    notices = []
                    if skipped:
                        notices.append(f'Skipped {skipped} unsupported or oversized attachment(s).')
                    if failed:
                        notices.append('Some media could not be transferred.')
                    await thread.send(f'{self.emote("delosConfused", "⚠️")} {" ".join(notices)}',
                                      allowed_mentions=NO_MENTIONS)
            await self.transition(thread, life.tracking_state(route.kind),
                                  life.tracking_message(route.kind, issue_link(issue_key),
                                                        self.state_mark(life.tracking_state(route.kind))))
            log.info('%s thread %s -> %s', route.kind, key, issue_key)

    def emote(self, name, fallback):
        emoji = next((e for e in self.guild.emojis if e.name == name and e.available), None) if self.guild else None
        return str(emoji) if emoji else fallback

    def state_mark(self, state):
        return self.emote(life.TAG_EMOTES[state], IDEA_EMOJI if state == 'Planned' else life.TAG_EMOJI[state])

    async def idea_from_github(self, repo, item):
        forum = self.channel('ideas')
        if not isinstance(forum, discord.ForumChannel):
            return
        async with self.forum_lock:
            platform = {APPLE_REPO: 'Apple', ANDROID_REPO: 'Android', LINUX_REPO: 'Linux'}.get(repo)
            text = (item.get('body') or '').split('\n---\n')[0].strip()
            content = (cl.chunks(text, 1500)[0] + '…' if len(text) > 1500 else text) or item['title']
            key = f'{repo}#{item["number"]}'
            content += '\n\n' + life.tracking_message('idea', issue_link(key), self.state_mark('Planned'))
            available = await self.ensure_forum_tags(forum)
            names = life.desired_tags([], [tag.name for tag in available], 'Planned', platform)
            created = await forum.create_thread(name=item['title'][:100], content=content, allowed_mentions=NO_MENTIONS,
                                                applied_tags=[tag for tag in available if tag.name in names])
            thread_id = str(created.thread.id)
            self.state.link(key, thread_id)
            self.state.set_post(thread_id, 'Planned')

    async def issue_data(self, key):
        repo, number = key.split('#', 1)
        return await self.gh.json(f'repos/{repo}/issues/{number}')

    async def issue_timeline(self, key):
        repo, number = key.split('#', 1)
        try:
            return await self.gh.json(f'repos/{repo}/issues/{number}/timeline', per_page=100)
        except Exception:
            log.warning('GitHub timeline unavailable for %s', key)
            return []

    async def sync_forums(self, repo):
        async with self.forum_lock:
            for key, thread_id in self.state.open_links(repo):
                issue = await self.issue_data(key)
                if issue['state'] != 'closed':
                    continue
                thread = await self.thread_for_id(thread_id)
                if thread is not None and self.post_state(thread) not in life.TERMINAL:
                    await self.on_issue_closed(thread, key, issue)
                self.state.close_link(key)
            for key, thread_id in self.state.open_parts(repo):
                issue = await self.issue_data(key)
                if issue['state'] == 'closed':
                    await self.on_part_closed(thread_id, key, issue)

    async def on_issue_closed(self, thread, key, issue):
        repo, number = key.split('#', 1)
        reason = issue.get('state_reason')
        status = life.closure_state(reason)
        if status == 'Fixed':
            events = await self.issue_timeline(key)
            await self.transition(thread, status, life.fixed_message(life.closing_link(events, repo), self.state_mark(status)),
                                  fixed_at=life.github_time(issue.get('closed_at')))
            return
        events = await self.issue_timeline(key)
        duplicate = life.duplicate_link(events)
        if duplicate is None:
            comments = await self.gh.json(f'repos/{repo}/issues/{number}/comments', per_page=100)
            comment = comments[-1]['body'] if comments else ''
            duplicate = life.duplicate_comment_link(repo, int(number), comment)
            parts = (split_parts(repo, int(number), comment)
                     if duplicate is None and reason != 'duplicate' and self.forum_kind(thread) == 'report' else [])
            if parts:
                self.state.add_parts(str(thread.id), parts)
                await self.transition(thread, 'Investigating', f'{self.state_mark("Investigating")} {issue_link(key)} continues in '
                                      + ', '.join(map(issue_link, parts)) + '. I’ll follow all of them here.')
                return
        reason_text = f'{issue_link(key)} was closed as a duplicate' if reason == 'duplicate' and not duplicate else None
        await self.transition(thread, 'Closed', life.closed_message(issue_link(key), reason_text, duplicate, self.state_mark('Closed')))

    async def on_part_closed(self, thread_id, key, issue):
        repo = key.split('#', 1)[0]
        reason = issue.get('state_reason') or 'not_planned'
        closed_at = life.github_time(issue.get('closed_at'))
        thread = await self.thread_for_id(thread_id)
        if thread is not None and self.post_state(thread) not in life.TERMINAL:
            parts = self.state.parts_for(thread_id)
            results, times = [reason], [closed_at]
            for part, opened, old_reason, old_time in parts:
                if part == key:
                    continue
                if not opened and old_reason is None:  # Existing rows did not record the closure reason.
                    old = await self.issue_data(part)
                    old_reason = old.get('state_reason') or 'not_planned'
                    old_time = life.github_time(old.get('closed_at'))
                    self.state.close_part(part, thread_id, old_reason, old_time)
                results.append('open' if opened else old_reason)
                times.append(old_time)
            final = life.parts_state(results)
            if final == 'Fixed':
                events = await self.issue_timeline(key)
                await self.transition(thread, 'Fixed', life.fixed_message(life.closing_link(events, repo), self.state_mark('Fixed')),
                                      fixed_at=max(times) if all(t is not None for t in times) else None)
            elif final == 'Closed':
                await self.transition(thread, 'Closed', life.closed_message(issue_link(key),
                                      'One or more of the linked issues were closed without a fix', emoji=self.state_mark('Closed')))
            else:
                text = 'marked fixed' if reason == 'completed' else 'closed without a fix'
                await thread.send(f'{self.state_mark("Investigating")} {issue_link(key)} was {text}. I’ll keep following the remaining issues.',
                                  allowed_mentions=NO_MENTIONS)
        self.state.close_part(key, thread_id, reason, closed_at)

    async def solve_released_posts(self, repo, published_at, name, version, url):
        async with self.forum_lock:
            self.state.announce_release(repo, published_at)
            for thread_id, issue, fixed_at in self.state.fixed_posts():
                parts = self.state.parts_for(thread_id)
                affected = {part.split('#', 1)[0] for part, *_ in parts} if parts else {issue.split('#', 1)[0]}
                if repo not in affected or not life.release_covers(fixed_at, published_at):
                    continue
                if any(not life.release_covers(at, self.state.last_release(part.split('#', 1)[0])) for part, _, _, at in parts):
                    continue
                thread = await self.thread_for_id(thread_id)
                if thread is not None:
                    await self.transition(thread, 'Solved', life.released_message(repo, name, version, url, self.state_mark('Solved')))

    async def moderate_post(self, interaction, action, note=None):
        thread = interaction.channel
        kind = self.forum_kind(thread)
        if not kind or not self.is_moderator(interaction.user):
            await interaction.response.send_message('Only moderators can use this in an ideas or help post.', ephemeral=True)
            return
        await interaction.response.defer(ephemeral=True)
        async with self.forum_lock:
            if action == 'reopen':
                issue = self.state.issue_for(str(thread.id))
                if thread.locked:
                    thread = await thread.edit(locked=False)
                state = 'Investigating' if issue else 'New'
                await self.transition(thread, state, f'{self.emote("delosConfused", "🔎")} Reopened. Share any new details here.')
            elif action == 'solved':
                await self.transition(thread, 'Solved', life.solved_message(note, self.state_mark('Solved')))
            else:
                await self.transition(thread, 'Closed', life.closed_message('', note or 'A moderator closed this post',
                                                                          emoji=self.state_mark('Closed')))
        await interaction.followup.send('Post updated.', ephemeral=True)
