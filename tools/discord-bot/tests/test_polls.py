import asyncio
from datetime import timedelta
from types import SimpleNamespace
from unittest.mock import AsyncMock

import pytest

from bot.main import DelosBot
from bot.polls import Idea, idea_choices, poll_options, poll_result, poll_results, poll_settings
from bot.state import State


def test_options_support_both_delimiters_and_trim():
    assert poll_options(' One | Two ; Three ') == ['One', 'Two', 'Three']
    assert len(poll_options('|'.join(map(str, range(10))))) == 10
    assert poll_options('x' * 55 + '|y')[0] == 'x' * 55


@pytest.mark.parametrize('bad', ['only one', 'a||b', 'a | A', 'x' * 56 + '|y', '|'.join(map(str, range(11)))])
def test_invalid_options_are_rejected(bad):
    with pytest.raises(ValueError):
        poll_options(bad)


def test_poll_duration_and_question_limits():
    assert poll_settings(' Pick one ', 1) == ('Pick one', timedelta(hours=1))
    assert poll_settings('x' * 300, 168)[1] == timedelta(days=7)
    for question, hours in [(' ', 24), ('x' * 301, 24), ('Q', 0), ('Q', 169)]:
        with pytest.raises(ValueError):
            poll_settings(question, hours)


def test_ideas_use_newest_open_planned_threads_up_to_ten():
    candidates = [Idea(f'Idea {i}', f'url-{i}', i, True) for i in range(13)]
    candidates += [Idea('Archived', 'old', 99, True, True), Idea('New', 'new', 100, False),
                   Idea('x' * 80 + ' first', 'recent-1', 101, True), Idea('x' * 80 + ' second', 'recent-2', 102, True)]
    items = idea_choices(candidates)
    assert len(items) == 10
    assert items[0] == ('x' * 55, 'recent-2')
    assert len(items[1][0]) == 55 and items[1][0].endswith('(2)')
    assert items[2:] == [(f'Idea {i}', f'url-{i}') for i in range(12, 4, -1)]


def test_poll_results_cover_single_winner_ties_and_no_votes():
    assert poll_result('Which?', [('A', 1, None), ('B', 0, None)], ':bot:').endswith('Winner: A — 1 vote.')
    ties = poll_result('Which?', [('A', 4, None), ('An idea', 4, 'https://example.org/1'), ('No', 3, None)], ':bot:')
    assert 'Tie — 4 votes each' in ties and '[An idea](<https://example.org/1>)' in ties and '- No' not in ties
    assert poll_result('Which?', [('A', 0, None)], ':bot:').endswith('No votes this time.')


def test_poll_commands_are_registered_in_one_discord_group(monkeypatch):
    monkeypatch.setenv('GUILD_ID', '42')
    monkeypatch.setenv('STATE_PATH', ':memory:')
    bot = DelosBot()
    commands = {c.name: c for c in bot.tree.get_commands()}
    assert {'solved', 'reopen', 'close', 'poll'} <= commands.keys()
    group = commands['poll']
    assert {cmd.name for cmd in group.commands} == {'create', 'ideas'}
    bot.state.db.close()


def test_results_wait_for_final_votes_and_survive_restart(tmp_path):
    path = tmp_path / 'poll.db'
    store = State(path)
    store.add_poll('20', '30', 5, {'2': 'https://example.org/idea'})
    assert store.due_polls(4) == []
    store.db.close()

    async def run():
        state = State(path)
        poll = SimpleNamespace(question='Which?', is_finalised=lambda: False, answers=[
            SimpleNamespace(id=1, text='A', vote_count=0), SimpleNamespace(id=2, text='B', vote_count=2)])
        channel = SimpleNamespace(fetch_message=AsyncMock(return_value=SimpleNamespace(poll=poll)), send=AsyncMock())
        bot = SimpleNamespace(state=state, get_channel=lambda _: channel, emote=lambda name, fallback: ':bot:')
        await poll_results(bot)
        channel.send.assert_not_awaited()
        poll.is_finalised = lambda: True
        await poll_results(bot)
        await poll_results(bot)
        channel.send.assert_awaited_once()
        assert '[B](<https://example.org/idea>) — 2 votes.' in channel.send.await_args.args[0]
        state.db.close()

    asyncio.run(run())
