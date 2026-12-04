"""Pure poll rules and native Discord poll commands."""
import logging
import re
import time
from dataclasses import dataclass
from datetime import timedelta

import discord
from discord import app_commands

from . import changelog as cl

log = logging.getLogger('delos-bot')
IDEAS_QUESTION = 'Which planned idea should come first?'
MAX_ANSWERS = 10
MAX_ANSWER_LENGTH = 55


@dataclass(frozen=True)
class Idea:
    title: str
    url: str
    activity: int
    planned: bool
    archived: bool = False


def poll_options(text):
    options = [part.strip() for part in re.split(r'[|;]', text)]
    if not 2 <= len(options) <= MAX_ANSWERS or any(not part for part in options):
        raise ValueError('Enter 2–10 non-empty options, separated by | or ;.')
    if any(len(part) > MAX_ANSWER_LENGTH for part in options):
        raise ValueError('Each option must be 55 characters or shorter.')
    if len({part.casefold() for part in options}) != len(options):
        raise ValueError('Use a different label for each option.')
    return options


def poll_settings(question, hours):
    question = question.strip()
    if not 1 <= len(question) <= 300:
        raise ValueError('Enter a question of 1–300 characters.')
    if not 1 <= hours <= 168:
        raise ValueError('Choose a duration between 1 hour and 7 days.')
    return question, timedelta(hours=hours)


def idea_choices(ideas):
    eligible = sorted((i for i in ideas if i.planned and not i.archived), key=lambda i: i.activity, reverse=True)
    used, options = set(), []
    for idea in eligible[:MAX_ANSWERS]:
        title = idea.title[:MAX_ANSWER_LENGTH].rstrip()
        label = title
        suffix = 2
        while label.casefold() in used:
            ending = f' ({suffix})'
            label = title[:MAX_ANSWER_LENGTH - len(ending)].rstrip() + ending
            suffix += 1
        used.add(label.casefold())
        options.append((label, idea.url))
    return options


def poll_result(question, answers, emoji):
    """Use (title, votes, optional idea URL) from Discord’s finalized poll."""
    top = max((votes for _, votes, _ in answers), default=0)
    header = f'{emoji} Poll ended: **{discord.utils.escape_markdown(question)}**'
    if not top:
        return header + '\nNo votes this time.'
    winners = []
    for title, votes, url in answers:
        if votes == top:
            text = discord.utils.escape_markdown(title)
            if url:
                text = f'[{text}](<{url}>)'
            winners.append(text)
    noun = 'vote' if top == 1 else 'votes'
    if len(winners) == 1:
        return f'{header}\nWinner: {winners[0]} — {top} {noun}.'
    # A newline per winner lets Discord wrap the names and links independently.
    return header + f'\nTie — {top} {noun} each:\n' + '\n'.join(f'- {winner}' for winner in winners)


async def post_poll(bot, interaction, channel, question, hours, multiple, options):
    question, duration = poll_settings(question, hours)
    poll = discord.Poll(question=question, duration=duration, multiple=multiple)
    for label, _ in options:
        poll.add_answer(text=label)
    await interaction.response.defer(ephemeral=True)
    message = await channel.send(poll=poll, allowed_mentions=discord.AllowedMentions.none())
    links = {str(answer.id): link for answer, (_, link) in zip(poll.answers, options) if link}
    expires = message.poll.expires_at if message.poll else None
    bot.state.add_poll(str(message.id), str(channel.id), expires.timestamp() if expires else time.time() + duration.total_seconds(), links)
    await interaction.followup.send(f'{bot.emote("delosThumbsUp", "👍")} Poll posted: <{message.jump_url}>', ephemeral=True)


def register_polls(bot):
    # Discord doesn't allow a bare slash command and subcommands to share the same name.
    group = app_commands.Group(name='poll', description='Create native Discord polls (moderators)')

    async def permitted(interaction):
        if interaction.guild_id == bot.guild_id and bot.is_moderator(interaction.user):
            return True
        await interaction.response.send_message('Only moderators can create polls here.', ephemeral=True)
        return False

    @group.command(name='create', description='Create a poll in this channel')
    @app_commands.describe(options='2–10 choices, separated by | or ;', duration='Hours (1–168, default 24)',
                           multiple='Allow more than one vote per person')
    async def create(interaction: discord.Interaction, question: str, options: str,
                     duration: app_commands.Range[int, 1, 168] = 24, multiple: bool = False):
        if not await permitted(interaction):
            return
        if not isinstance(interaction.channel, (discord.TextChannel, discord.Thread)):
            await interaction.response.send_message('Open a text channel or thread first.', ephemeral=True)
            return
        try:
            choices = [(label, None) for label in poll_options(options)]
            await post_poll(bot, interaction, interaction.channel, question, duration, multiple, choices)
        except ValueError as exc:
            await interaction.response.send_message(str(exc), ephemeral=True)

    @group.command(name='ideas', description='Vote on which planned idea should come first')
    @app_commands.describe(duration='Hours (1–168, default 24)')
    async def ideas(interaction: discord.Interaction, duration: app_commands.Range[int, 1, 168] = 24):
        if not await permitted(interaction):
            return
        forum = bot.channel('ideas')
        threads = forum.threads if isinstance(forum, discord.ForumChannel) else []
        choices = idea_choices([Idea(thread.name, thread.jump_url, thread.last_message_id or thread.id,
                                     bot.post_state(thread) == 'Planned', thread.archived) for thread in threads])
        if len(choices) < 2:
            await interaction.response.send_message('There need to be at least two open Planned ideas to vote on.', ephemeral=True)
            return
        channel = bot.channel('general') or interaction.channel
        if not isinstance(channel, (discord.TextChannel, discord.Thread)):
            await interaction.response.send_message('Open a text channel or thread first.', ephemeral=True)
            return
        await post_poll(bot, interaction, channel, IDEAS_QUESTION, duration, False, choices)

    bot.tree.add_command(group)


async def poll_results(bot):
    for message_id, channel_id, links in bot.state.due_polls(time.time()):
        try:
            channel = bot.get_channel(int(channel_id)) or await bot.fetch_channel(int(channel_id))
            message = await channel.fetch_message(int(message_id))
            poll = message.poll
            if poll is None:
                bot.state.finish_poll(message_id)
                continue
            if not poll.is_finalised():
                continue
            answers = [(answer.text, answer.vote_count, links.get(str(answer.id))) for answer in poll.answers]
            result = poll_result(poll.question, answers, bot.emote('delosGG', '🎉'))
            if isinstance(channel, discord.Thread) and channel.archived:
                channel = await channel.edit(archived=False)
            for part in cl.chunks(result, 2000):
                await channel.send(part, allowed_mentions=discord.AllowedMentions.none())
            bot.state.finish_poll(message_id)
        except discord.NotFound:
            bot.state.finish_poll(message_id)
        except discord.HTTPException:
            log.warning('Could not post poll results for message %s', message_id)
