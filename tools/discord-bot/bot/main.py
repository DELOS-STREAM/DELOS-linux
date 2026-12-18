"""DELOS bot: release announcements, changelogs, GitHub issues and forum lifecycle."""
import asyncio
import logging
import os
import time
from datetime import datetime, timezone

import aiohttp
import discord
from discord import app_commands
from discord.ext import tasks

from . import changelog as cl
from . import lifecycle as life
from .forum import ForumLifecycle, split_parts
from .polls import poll_results, register_polls
from .routing import ANDROID_REPO, plain_name
from .state import State

log = logging.getLogger('delos-bot')

GOLD = 0xFBBD44
CYAN = 0x4FD2EE
WEBSITE = 'https://delos-stream.com'
DISCORD_INVITE = 'https://discord.gg/XabhKyw4w6'
LOGO = 'https://raw.githubusercontent.com/DELOS-STREAM/DELOS-android/main/docs/readme/logo-dark.png'
OBTAINIUM = 'https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/{repo}'
# The one shared changelog of every platform; each version has an Android, Linux (later Apple) section
CHANGELOG_URL = 'https://raw.githubusercontent.com/DELOS-STREAM/.github/main/CHANGELOG.md'
PLATFORMS = {'android': 'Android', 'apple': 'Apple', 'linux': 'Linux'}

def env(name: str, default: str | None = None) -> str:
    value = os.environ.get(name, default)
    if value is None:
        raise SystemExit(f'missing environment variable {name}')
    return value


def platform_of(repo: str) -> str | None:
    """The changelog section of a repository: DELOS-STREAM/DELOS-linux -> 'Linux'."""
    return PLATFORMS.get(repo.split('/')[-1].split('-', 1)[-1].lower())


def platform_name(repo: str) -> str:
    platform = platform_of(repo)
    return f'DELOS for {platform}' if platform else repo.split('/')[-1]


class GitHub:
    def __init__(self, token: str | None):
        self.headers = {'Accept': 'application/vnd.github+json', 'User-Agent': 'delos-discord-bot'}
        if token:
            self.headers['Authorization'] = f'Bearer {token}'
        self.session: aiohttp.ClientSession | None = None
        self.can_write = bool(token)
        self.token = token

    async def start(self):
        self.session = aiohttp.ClientSession(headers=self.headers, timeout=aiohttp.ClientTimeout(total=30))

    async def json(self, path: str, **params):
        async with self.session.get(f'https://api.github.com/{path}', params=params) as r:
            r.raise_for_status()
            return await r.json()

    async def text(self, url: str) -> str | None:
        async with self.session.get(url) as r:
            return await r.text() if r.status == 200 else None

    async def create_issue(self, repo: str, title: str, body: str, labels: list[str], milestone: str) -> dict:
        milestones = await self.json(f'repos/{repo}/milestones', state='open', per_page=100)
        payload = {'title': title, 'body': body, 'labels': labels}
        number = next((m['number'] for m in milestones if m['title'] == milestone), None)
        if number is not None:
            payload['milestone'] = number
        async with self.session.post(f'https://api.github.com/repos/{repo}/issues', json=payload) as r:
            r.raise_for_status()
            return await r.json()

    async def comment_on_issue(self, repo, number, body):
        async with self.session.post(f'https://api.github.com/repos/{repo}/issues/{number}/comments',
                                     json={'body': body}) as response:
            response.raise_for_status()

    async def attach_media(self, repo, number, paths):
        # Edit the issue already created by REST so a partial upload never creates a duplicate issue.
        args = ['gh', 'issue', 'edit', str(number), '--repo', f'github.com/{repo}']
        for path in paths:
            args.extend(('--attach', str(path)))
        cli_env = {key: os.environ[key] for key in ('HOME', 'PATH') if key in os.environ}
        cli_env.update(GH_TOKEN=self.token, GH_PROMPT_DISABLED='1')
        proc = await asyncio.create_subprocess_exec(*args, stdin=asyncio.subprocess.DEVNULL,
                                                   stdout=asyncio.subprocess.DEVNULL, stderr=asyncio.subprocess.DEVNULL,
                                                   env=cli_env)
        try:
            return await asyncio.wait_for(proc.wait(), timeout=300) == 0
        finally:
            if proc.returncode is None:
                proc.kill()
                await proc.wait()

    async def changelog_section(self, repo: str, version: str) -> str | None:
        """The repository's platform section of the version in the shared changelog, or None."""
        platform = platform_of(repo)
        text = await self.text(CHANGELOG_URL) if platform else None
        return cl.platform_section(text, version, platform) if text else None


class DelosBot(ForumLifecycle, discord.Client):
    def __init__(self):
        # message_content: the text of an idea post goes into its GitHub issue (enabled as a limited intent,
        # application flag GATEWAY_MESSAGE_CONTENT_LIMITED); guild_reactions: the 🐙 reaction that sends it
        super().__init__(intents=discord.Intents(guilds=True, guild_reactions=True, guild_messages=True, emojis_and_stickers=True,
                                                 message_content=True))
        self.tree = app_commands.CommandTree(self)
        self.guild_id = int(env('GUILD_ID'))
        self.repos = [r.strip() for r in env('REPOS', f'{ANDROID_REPO},DELOS-STREAM/DELOS-apple,'
                                                     'DELOS-STREAM/DELOS-linux').split(',') if r.strip()]
        self.state = State(env('STATE_PATH', '/data/state.db'))
        self.gh = GitHub(os.environ.get('GITHUB_TOKEN') or None)
        self.started = time.time()
        self.last_poll: dict[str, float] = {}
        self.problems: dict[str, str] = {}
        self.forum_lock = asyncio.Lock()
        self.release_task = tasks.loop(seconds=int(env('POLL_RELEASES', '300')))(self.poll_releases)
        self.issue_task = tasks.loop(seconds=int(env('POLL_ISSUES', '300')))(self.poll_issues)
        self.poll_task = tasks.loop(seconds=60)(self.poll_discord_results)
        register_commands(self)
        register_polls(self)

    # ---------- setup ----------

    async def setup_hook(self):
        await self.gh.start()
        guild = discord.Object(id=self.guild_id)
        self.tree.copy_global_to(guild=guild)
        await self.tree.sync(guild=guild)
        self.add_view(EnjoyerView())   # the welcome button keeps working after restarts

    @property
    def guild(self) -> discord.Guild | None:
        return self.get_guild(self.guild_id)

    def channel(self, name: str):
        guild = self.guild
        if guild is None:
            return None
        for ch in list(guild.channels) + list(guild.forums):
            if plain_name(ch.name) == name:
                return ch
        return None

    def role(self, name: str) -> discord.Role | None:
        guild = self.guild
        # role names carry an emoji prefix ("🧪 Tester", "🎮 DELOS enjoyer")
        return next((r for r in guild.roles if r.name.lower().endswith(name.lower())), None) if guild else None

    async def on_ready(self):
        log.info('logged in as %s', self.user)
        await self.ensure_channels()
        await self.ensure_enjoyer()
        await self.setup_forum_tags()
        await self.sync_default_channels()
        for task in (self.release_task, self.issue_task, self.poll_task):
            if not task.is_running():
                task.start()

    async def on_guild_channel_create(self, channel):
        await self.sync_default_channels()

    async def on_guild_channel_update(self, before, after):
        if before.overwrites != after.overwrites or before.category != after.category:
            await self.sync_default_channels()

    async def sync_default_channels(self):
        """Every channel everyone can see is an onboarding default, so members see all public channels (owner 2026-12-17).
        Role-only channels stay out: only members with the role can open them anyway."""
        guild = self.guild
        if guild is None:
            return
        public = {c.id for c in guild.channels
                  if not isinstance(c, discord.CategoryChannel) and c.permissions_for(guild.default_role).view_channel}
        route = lambda method: discord.http.Route(method, '/guilds/{guild_id}/onboarding', guild_id=guild.id)
        try:
            data = await self.http.request(route('GET'))
            if {int(i) for i in data.get('default_channel_ids', [])} == public:
                return
            await self.http.request(route('PUT'), json={'prompts': data['prompts'], 'enabled': data['enabled'],
                                                        'mode': data.get('mode', 0),
                                                        'default_channel_ids': [str(i) for i in public]})
            log.info('onboarding defaults: %d public channels', len(public))
            self.problems.pop('onboarding', None)
        except discord.HTTPException as e:
            self.problems['onboarding'] = f'cannot set the default channels: {e}'

    async def poll_discord_results(self):
        await poll_results(self)

    async def ensure_channels(self):
        """Creates #github-issues (everyone reads, only the bot writes) when it does not exist yet."""
        guild = self.guild
        if guild is None:
            self.problems['guild'] = 'the bot is not on the DELOS server'
            return
        if self.channel('github-issues') is None:
            category = next((c for c in guild.categories if 'development' in c.name.lower()), None)
            overwrites = {
                guild.default_role: discord.PermissionOverwrite(view_channel=True, send_messages=False,
                                                                create_public_threads=False, add_reactions=True),
                guild.me: discord.PermissionOverwrite(view_channel=True, send_messages=True, embed_links=True),
            }
            try:
                await guild.create_text_channel('🐙・github-issues', category=category, overwrites=overwrites,
                                                topic='New issues and pull requests from the DELOS repositories.')
                log.info('created #github-issues')
            except discord.HTTPException as e:
                self.problems['github-issues'] = f'cannot create #github-issues: {e}'
        for name in ('announcements', 'changelog', 'beta-testing', 'github-issues', 'welcome', 'ideas'):
            channel = self.channel(name)
            if channel is None:
                self.problems[name] = f'#{name} is missing or not visible to the bot'
                continue
            self.problems.pop(name, None)
            mine = channel.permissions_for(guild.me)
            if not (mine.send_messages and mine.embed_links):
                # read-only channels deny Send to everyone; the bot gives itself write access there
                try:
                    await channel.set_permissions(guild.me, view_channel=True, send_messages=True, embed_links=True,
                                                  send_messages_in_threads=True, reason='DELOS bot posts here')
                    log.info('gave the bot write access in #%s', name)
                except discord.HTTPException as e:
                    self.problems[name] = f'cannot write in #{name}: {e}'

    # ---------- self-assigned role ----------

    async def ensure_enjoyer(self):
        """Creates the DELOS enjoyer role and posts its button in #welcome once."""
        guild = self.guild
        if guild is None:
            return
        if self.role(ENJOYER) is None:
            try:
                await guild.create_role(name=f'🎮 {ENJOYER}', colour=discord.Colour(GOLD), mentionable=False,
                                        reason='Self-assigned role for DELOS players')
            except discord.HTTPException as e:
                self.problems['enjoyer'] = f'cannot create the {ENJOYER} role: {e}'
                return
        welcome = self.channel('welcome')
        if welcome is None or self.state.is_seen('message', 'enjoyer-button'):
            return
        embed = discord.Embed(title=f'Are you a {ENJOYER}? 🎮', color=GOLD,
                              description='Press the button to get the role (press it again to drop it). '
                                          'You can also use `/enjoyer` anywhere.')
        try:
            await welcome.send(embed=embed, view=EnjoyerView())
            self.state.mark('message', 'enjoyer-button')
            self.problems.pop('enjoyer', None)
        except discord.HTTPException as e:
            self.problems['enjoyer'] = f'cannot post the role button in #welcome: {e}'

    async def toggle_enjoyer(self, interaction: discord.Interaction):
        role = self.role(ENJOYER)
        member = interaction.user
        if role is None or not isinstance(member, discord.Member):
            await interaction.response.send_message('The role is not set up yet, sorry.', ephemeral=True)
            return
        if role in member.roles:
            await member.remove_roles(role, reason='Self-assigned role dropped')
            await interaction.response.send_message(f'{self.emote("delosThumbsUp", "👍")} Dropped the {ENJOYER} role.', ephemeral=True)
        else:
            await member.add_roles(role, reason='Self-assigned role')
            await interaction.response.send_message(f'{self.emote("delosHi", "👋")} Welcome, fellow {ENJOYER}!', ephemeral=True)

    # ---------- releases ----------

    async def poll_releases(self):
        for repo in self.repos:
            try:
                releases = [r for r in await self.gh.json(f'repos/{repo}/releases', per_page=20) if not r['draft']]
                # The list endpoint can lag behind a release that was published from a draft (it skipped DELOS 1.6.3 for
                # an hour); the latest release is read on its own so a fresh one is never missed
                try:
                    latest = await self.gh.json(f'repos/{repo}/releases/latest')
                    if not latest.get('draft') and all(r['tag_name'] != latest['tag_name'] for r in releases):
                        releases.insert(0, latest)
                except Exception:   # a repository without a published release answers 404
                    pass
                by_key = {f'{repo}@{r["tag_name"]}': r for r in releases}
                keys = sorted(by_key, key=lambda key: by_key[key].get('published_at') or '')
                for key in self.state.new_items(f'releases:{repo}', 'release', keys):
                    release = by_key[key]
                    await self.post_release(repo, release)
                    self.state.mark('release', key)
                self.problems.pop(f'releases:{repo}', None)
            except Exception as e:   # one repo failing must not stop the others
                log.exception('release poll %s', repo)
                self.problems[f'releases:{repo}'] = str(e)
        self.last_poll['releases'] = time.time()

    async def post_release(self, repo: str, release: dict):
        tag = release['tag_name']
        version = tag.lstrip('v')
        name = platform_name(repo)
        body = await self.gh.changelog_section(repo, version) or cl.release_body(release.get('body') or '')
        summary = cl.summary_line(body) if body else ''
        apks = [a for a in release.get('assets', []) if a['name'].endswith('.apk')]
        release_kind = cl.kind(tag, release.get('prerelease', False))
        if release_kind == 'skip':
            log.info('%s %s: a release candidate, not announced', repo, tag)
            return
        if release_kind == 'beta':
            channel = self.channel('beta-testing')
            if channel is None:
                log.warning('beta %s %s: no #beta-testing visible', repo, tag)
                return
            tester = self.role('Tester')
            embed = discord.Embed(title=f'{name} {version} (beta)', url=release['html_url'], color=CYAN,
                                  description=(summary + '\n\n' if summary else '') +
                                  'A beta for testers, before the public release. '
                                  'Please report anything odd here.')
            for a in apks:
                embed.add_field(name=a['name'], value=f'[Download]({a["browser_download_url"]})', inline=False)
            embed.set_thumbnail(url=LOGO)
            await channel.send(content=tester.mention if tester else None, embed=embed,
                               allowed_mentions=discord.AllowedMentions(roles=True))
            return
        key = f'{repo}@{tag}'
        if not self.state.is_seen('release-announcement', key):
            await self.announce(repo, release, name, version, summary, apks)
            self.state.mark('release-announcement', key)
        if not self.state.is_seen('release-changelog', key):
            await self.post_changelog(name, version, body, release['html_url'])
            self.state.mark('release-changelog', key)
        if not self.state.is_seen('release-general', key):
            general = self.channel('general')
            if general is not None:
                announcements = self.channel('announcements')
                changelog = self.channel('changelog')
                await general.send(life.release_ping(name, version,
                                   announcements.mention if announcements else '#announcements',
                                   changelog.mention if changelog else '#changelog', self.emote('delosFire', '🎉')),
                                   allowed_mentions=discord.AllowedMentions(everyone=True, users=False, roles=False,
                                                                          replied_user=False))
            self.state.mark('release-general', key)
        published = life.github_time(release.get('published_at'))
        if published is not None:
            await self.sync_forums(repo)
            await self.solve_released_posts(repo, published, name, version, release['html_url'])

    async def announce(self, repo, release, name, version, summary, apks):
        channel = self.channel('announcements')
        if channel is None:
            return
        embed = discord.Embed(title=f'{name} {version} is out!', url=release['html_url'], color=GOLD,
                              description=' '.join(filter(None, (self.emote('delosGG', '🎉'), summary))),
                              timestamp=datetime.now(timezone.utc))
        links = [f'[Release page]({release["html_url"]})']
        links += [f'[{a["name"]}]({a["browser_download_url"]})' for a in apks]
        if repo == ANDROID_REPO:
            links.append(f'[Add to Obtainium]({OBTAINIUM.format(repo=repo)})')
            embed.add_field(name='Update in the app', value='Settings → About → Check now', inline=False)
        links.append(f'[Website]({WEBSITE})')
        embed.add_field(name='Download', value='\n'.join(links), inline=False)
        changelog_channel = self.channel('changelog')
        if changelog_channel:
            embed.add_field(name='Full changelog', value=changelog_channel.mention, inline=False)
        embed.set_thumbnail(url=LOGO)
        # The release's banner (a .gif asset attached next to the APKs, owner 2026-12-01) is the announcement's picture
        banner = next((a for a in release.get('assets', []) if a['name'].lower().endswith('.gif')), None)
        if banner:
            embed.set_image(url=banner['browser_download_url'])
        message = await channel.send(embed=embed)
        if isinstance(channel, discord.TextChannel) and channel.is_news():
            try:
                await message.publish()
            except discord.HTTPException as e:
                log.warning('publish failed: %s', e)

    async def post_changelog(self, name, version, body, url, channel=None, interaction=None):
        channel = channel or self.channel('changelog')
        if not body:
            return
        summary, groups = cl.split_groups(body)
        embeds = [discord.Embed(title=f'{name} {version}', url=url, color=GOLD,
                                description=summary.strip('_*').strip() or None)]
        for heading, text in groups:
            parts = cl.chunks(text)
            for i, part in enumerate(parts):
                title = heading if i == 0 else f'{heading} (continued)'
                embeds.append(discord.Embed(title=title, description=part, color=CYAN))
        # one embed per message keeps every message under Discord's 6000-character total
        for i, embed in enumerate(embeds):
            if interaction is not None:
                if i == 0:
                    await interaction.followup.send(embed=embed)
                else:
                    await interaction.channel.send(embed=embed) if interaction.channel else None
            elif channel is not None:
                await channel.send(embed=embed)

    # ---------- GitHub issues ----------

    async def poll_issues(self):
        channel = self.channel('github-issues')
        for repo in self.repos:
            try:
                items = await self.gh.json(f'repos/{repo}/issues', state='all', sort='created', direction='desc',
                                           per_page=30)
                keys = [f'{repo}#{i["number"]}' for i in items]
                for key in reversed(self.state.new_items(f'issues:{repo}', 'issue', keys)):
                    item = next(i for i in items if f'{repo}#{i["number"]}' == key)
                    if channel is not None:
                        await channel.send(content=self.emote('delosGitHub', '🐙'), embed=issue_embed(repo, item))
                    if is_idea(item) and self.state.thread_for(key) is None:
                        await self.idea_from_github(repo, item)
                    self.state.mark('issue', key)
                await self.sync_forums(repo)
                self.problems.pop(f'issues:{repo}', None)
            except Exception as e:
                log.exception('issue poll %s', repo)
                self.problems[f'issues:{repo}'] = str(e)
        self.last_poll['issues'] = time.time()

def is_idea(item: dict) -> bool:
    return 'pull_request' not in item and item.get('state') == 'open' and any(
        l['name'] == 'idea' for l in item.get('labels', []))


ENJOYER = 'DELOS enjoyer'


class EnjoyerView(discord.ui.View):
    def __init__(self):
        super().__init__(timeout=None)

    @discord.ui.button(label='DELOS enjoyer', emoji='🎮', style=discord.ButtonStyle.primary,
                       custom_id='delos:enjoyer')
    async def toggle(self, interaction: discord.Interaction, button: discord.ui.Button):
        await interaction.client.toggle_enjoyer(interaction)


def issue_embed(repo: str, item: dict) -> discord.Embed:
    kind = 'Pull request' if 'pull_request' in item else 'Issue'
    repo_name = repo.split('/')[-1]
    embed = discord.Embed(title=f'{kind} #{item["number"]}: {item["title"]}'[:256], url=item['html_url'],
                          color=CYAN if kind == 'Issue' else GOLD,
                          description=cl.chunks(item.get('body') or '', 300)[0] + '…'
                          if len(item.get('body') or '') > 300 else (item.get('body') or None))
    embed.set_author(name=f'{repo_name} · {item["user"]["login"]}', url=item['user']['html_url'],
                     icon_url=item['user']['avatar_url'])
    labels = ', '.join(l['name'] for l in item.get('labels', []))
    if labels:
        embed.add_field(name='Labels', value=labels, inline=False)
    return embed


def register_commands(bot: DelosBot):
    tree = bot.tree

    @tree.command(name='enjoyer', description='Get or drop the DELOS enjoyer role')
    async def enjoyer(interaction: discord.Interaction):
        await bot.toggle_enjoyer(interaction)

    @tree.command(name='download', description='The latest DELOS for Android release and how to get it')
    async def download(interaction: discord.Interaction):
        release = await bot.gh.json(f'repos/{ANDROID_REPO}/releases/latest')
        apks = [a for a in release.get('assets', []) if a['name'].endswith('.apk')]
        embed = discord.Embed(title=f'DELOS for Android {release["tag_name"].lstrip("v")}', url=release['html_url'],
                              color=GOLD)
        lines = [f'[{a["name"]}]({a["browser_download_url"]})' for a in apks]
        lines += [f'[Add to Obtainium]({OBTAINIUM.format(repo=ANDROID_REPO)})', f'[Website]({WEBSITE})']
        embed.add_field(name='Download', value='\n'.join(lines), inline=False)
        embed.add_field(name='Which APK?', value='`arm64-v8a` for almost every handheld and phone, '
                                                 '`armeabi-v7a` only for old 32-bit devices.', inline=False)
        embed.add_field(name='Already installed?', value='Settings → About → Check now', inline=False)
        embed.set_thumbnail(url=LOGO)
        await interaction.response.send_message(embed=embed)

    @tree.command(name='changelog', description="What's new in a DELOS version")
    @app_commands.describe(version='For example 1.5.0; empty = the latest', platform='Android (default) or Linux')
    @app_commands.choices(platform=[app_commands.Choice(name=p, value=p) for p in ('Android', 'Linux')])
    async def changelog_cmd(interaction: discord.Interaction, version: str | None = None, platform: str = 'Android'):
        await interaction.response.defer(thinking=True)
        text = await bot.gh.text(CHANGELOG_URL) or ''
        version = (version or (cl.versions(text, platform) or [''])[0]).lstrip('v')
        body = cl.platform_section(text, version, platform)
        if not body:
            known = ', '.join(cl.versions(text, platform)[:8])
            await interaction.followup.send(f'No {platform} changelog for {version}. Recent versions: {known}', ephemeral=True)
            return
        url = f'https://github.com/DELOS-STREAM/DELOS-{platform.lower()}/releases/tag/v{version}'
        await bot.post_changelog(f'DELOS for {platform}', version, body, url, interaction=interaction)

    @tree.command(name='faq', description='Answers to the most common questions')
    async def faq(interaction: discord.Interaction):
        faq_channel = bot.channel('faq')
        where = faq_channel.mention if faq_channel else 'the FAQ channel'
        await interaction.response.send_message(
            f'Most answers are in {where}. Setup and requirements: '
            f'<https://github.com/{ANDROID_REPO}#readme>. Still stuck? Open a post in the help forum for your platform.')

    @tree.command(name='status', description='Bot health (moderators only)')
    @app_commands.default_permissions(manage_messages=True)
    async def status(interaction: discord.Interaction):
        def ago(t):
            return f'{int(time.time() - t)} s ago' if t else 'not yet'
        lines = [f'Up for {int((time.time() - bot.started) / 60)} min',
                 f'Releases checked: {ago(bot.last_poll.get("releases"))}',
                 f'Issues checked: {ago(bot.last_poll.get("issues"))}',
                 f'Repositories: {", ".join(bot.repos)}']
        if bot.problems:
            lines.append('Problems:\n' + '\n'.join(f'- {v}' for v in bot.problems.values()))
        await interaction.response.send_message('\n'.join(lines), ephemeral=True)

    @tree.command(name='solved', description='Mark this forum post solved and archive it (moderators)')
    async def solved(interaction: discord.Interaction, note: str | None = None):
        await bot.moderate_post(interaction, 'solved', note)

    @tree.command(name='close', description='Close and archive this forum post (moderators)')
    async def close_post(interaction: discord.Interaction, reason: str | None = None):
        await bot.moderate_post(interaction, 'close', reason)

    @tree.command(name='reopen', description='Reopen this forum post (moderators)')
    async def reopen(interaction: discord.Interaction):
        await bot.moderate_post(interaction, 'reopen')

    @tree.error
    async def on_error(interaction: discord.Interaction, error: app_commands.AppCommandError):
        log.exception('command failed', exc_info=error)
        send = interaction.followup.send if interaction.response.is_done() else interaction.response.send_message
        await send(f'{bot.emote("delosConfused", "⚠️")} Something went wrong, sorry. Try again in a moment.', ephemeral=True)


def main():
    logging.basicConfig(level=logging.INFO, format='%(asctime)s %(levelname)s %(name)s: %(message)s')
    DelosBot().run(env('DISCORD_TOKEN'), log_handler=None)


if __name__ == '__main__':
    main()
