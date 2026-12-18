import asyncio
import sqlite3
from types import SimpleNamespace
from unittest.mock import AsyncMock

import pytest

from bot import lifecycle as life
from bot.main import DelosBot
from bot.forum import ForumLifecycle
from bot.routing import ANDROID_REPO, APPLE_REPO
from bot.state import State


@pytest.mark.parametrize(('title', 'body', 'platform', 'topic'), [
    ('Audio about a second late on Google TV Streamer', 'HDMI to the TV', 'TV', 'audio'),
    ('App closes when I pick a game', 'iPad Pro on iPadOS', 'Apple', 'crash'),
    ('Can’t connect to my PC', 'Odin on the same Wi-Fi', 'Android', 'connection'),
    ('Controller button mapped twice', '8BitDo on Chromecast', 'TV', 'controller'),
    ('Black screen at 120 fps', 'on a Mac', 'Apple', 'video'),
    ('Update won’t install', 'new APK on my Pixel', 'Android', 'install'),
    ('It happens sometimes', 'not sure what to add', None, None),
])
def test_classifies_realistic_posts(title, body, platform, topic):
    assert life.classify(title, body) == (platform, topic)


def test_routes_forums_and_preserves_user_tags_with_state_priority():
    assert life.forum_kind('💡・ideas') == 'idea'
    assert life.forum_kind('linux-help') == 'report'
    assert life.forum_kind('faq') is None
    tags = ['Android', 'Apple', 'TV', 'Audio', 'Video', 'Wi-Fi', *life.TAG_EMOJI, 'Done']
    assert life.desired_tags(['TV', 'Audio', 'Done'], tags, 'Investigating', 'Android') == ['TV', 'Audio', 'Investigating']
    assert life.desired_tags(['Audio'], tags, 'New', 'TV') == ['Audio', 'TV', 'New']
    assert life.desired_tags(['Audio'], tags, 'New', 'Linux') == ['Audio', 'New']
    assert life.desired_tags(['Android', 'Audio', 'Video', 'Wi-Fi', 'TV'], tags, 'Fixed') == [
        'Android', 'Audio', 'Video', 'Wi-Fi', 'Fixed']
    assert life.desired_tags(['Done'], ['Done'], 'Solved') == ['Done']
    assert life.existing_state(['Audio', 'Done']) == 'Solved'
    assert life.existing_state(['TV']) == 'New'


def test_help_reply_only_requests_details_relevant_to_topic_and_platform():
    android = life.first_reply('report', 'audio', ANDROID_REPO)
    assert all(term in android for term in ('device', 'DELOS version', 'HDMI', 'System equalizer', 'Low-latency audio'))
    assert 'diagnostic log' not in android
    apple = life.first_reply('report', 'audio', APPLE_REPO)
    assert 'System equalizer' not in apple and 'Low-latency audio' not in apple
    assert 'crash report' in life.first_reply('report', 'crash', APPLE_REPO)
    assert 'Share diagnostic log' in life.first_reply('report', 'crash', ANDROID_REPO)
    assert 'Sunshine' in life.first_reply('report', 'connection', ANDROID_REPO)
    assert 'connected' in life.first_reply('report', 'controller', APPLE_REPO)
    assert 'codec' in life.first_reply('report', 'video', ANDROID_REPO)
    assert 'APK' not in life.first_reply('report', 'install', APPLE_REPO)
    assert 'reproduce' in life.first_reply('report', None, APPLE_REPO)
    assert '🐙' in life.first_reply('idea', None, ANDROID_REPO)


def test_closure_and_release_rules_and_copy():
    assert life.tracking_state('idea') == 'Planned' and life.tracking_state('report') == 'Investigating'
    assert life.closure_state('completed') == 'Fixed'
    assert life.closure_state('not_planned') == life.closure_state('duplicate') == 'Closed'
    assert life.parts_state([]) is None and life.parts_state(['completed', 'open']) is None
    assert life.parts_state(['completed', 'completed']) == 'Fixed'
    assert life.parts_state(['completed', 'not_planned']) == 'Closed'
    at = life.github_time('2026-01-01T00:00:00Z')
    assert life.release_covers(at, at + 1)
    assert not life.release_covers(at, at) and not life.release_covers(at, at - 1)
    assert not life.release_covers(None, at) and not life.release_covers(at, None)
    assert 'Investigating' in life.tracking_message('report', '#12', '🐙')
    assert 'Fixed in #12' in life.fixed_message('#12') and 'next release' in life.fixed_message()
    assert 'not planned' in life.closed_message('#12') and 'duplicate of #12' in life.closed_message('#13', duplicate='#12')
    assert 'Confirmed.' in life.solved_message('Confirmed.') and 'reply here' in life.solved_message()
    assert 'Check now' in life.released_message(ANDROID_REPO, 'DELOS for Android', '1.6.3', 'https://example.org')
    assert 'Check now' not in life.released_message(APPLE_REPO, 'DELOS for Apple', '1.6.3', 'https://example.org')


def test_commit_pr_and_duplicate_links():
    close = {'event': 'closed', 'commit_url': 'https://api.github.com/repos/a/b/commits/1234567890'}
    assert life.closing_link([close], 'x/y') == '[1234567](<https://github.com/a/b/commit/1234567890>)'
    pull = {'event': 'closed', 'source': {'issue': {'pull_request': {'html_url': 'https://github.com/a/b/pull/42'}}}}
    assert 'PR #42' in life.closing_link([pull], 'a/b')
    assert life.closing_link([close, {'event': 'closed'}], 'a/b') is None
    event = {'event': 'marked_as_duplicate', 'source': {'issue': {'html_url': 'https://github.com/a/b/issues/42'}}}
    assert life.duplicate_link([event]) == '[#42](<https://github.com/a/b/issues/42>)'
    assert life.duplicate_comment_link('a/b', 1, 'Duplicate of #42') == life.duplicate_link([event])
    assert life.duplicate_comment_link('a/b', 1, 'Split into #42') is None


@pytest.mark.parametrize('reply', ['solved!', 'FIXED IT', 'works now.', 'It works now'])
def test_solved_confirmation_detection(reply):
    assert life.reports_solved(reply) and not life.reports_solved('not ' + reply)
    assert life.SOLVED_PROMPT.endswith('react ✅ to this message.')


@pytest.mark.parametrize('reply', ['Still happens on my device.', 'Again!', 'Doesn’t work', 'Not fixed',
                                    'same problem', 'It’s BROKEN', 'Happens again'])
def test_reopening_depends_on_status_author_and_link(reply):
    assert life.automatic_reopen('Solved', 'report', reply, author=True, linked=True, moderator=False) == 'Investigating'
    assert life.automatic_reopen('Fixed', 'idea', reply, author=False, linked=False, moderator=False) == 'Planned'
    assert life.automatic_reopen('Fixed', 'idea', reply, author=False, linked=True, moderator=False) is None
    assert life.automatic_reopen('Solved', 'report', reply, author=True, linked=True, moderator=True) is None
    assert life.automatic_reopen('Closed', 'report', reply, author=True, linked=True, moderator=False) is None
    assert 'DELOS version' in life.reopened_message(APPLE_REPO)
    assert 'Share diagnostic log' in life.reopened_message(ANDROID_REPO)


def test_reopening_ignores_a_thank_you_or_working_confirmation():
    for reply in ('Thanks again!', 'It still works', 'works now'):
        assert life.automatic_reopen('Solved', 'report', reply, author=True, linked=True, moderator=False) is None


def test_sqlite_migrates_existing_links_parts_and_seeds(tmp_path):
    path = tmp_path / 'old.db'
    with sqlite3.connect(path) as old:
        old.executescript("""
            CREATE TABLE links (issue TEXT PRIMARY KEY, thread TEXT UNIQUE, open INTEGER);
            CREATE TABLE parts (issue TEXT, thread TEXT, open INTEGER, PRIMARY KEY (issue, thread));
            CREATE TABLE seeded (source TEXT PRIMARY KEY, at REAL);
            INSERT INTO links VALUES ('a/b#1', '123', 0);
            INSERT INTO parts VALUES ('a/b#2', '123', 1);
            INSERT INTO seeded VALUES ('release:a/b', 10);
        """)
    state = State(path)
    assert state.issue_for('123') == 'a/b#1' and state.is_seeded('release:a/b')
    assert state.open_parts('a/b') == [('a/b#2', '123')]
    state.add_parts('123', ['a/b#3'])
    state.close_part('a/b#2', '123', 'completed', 12)
    state.set_post('123', 'Fixed', 15)
    state.set_prompt('123', '456')
    state.announce_release('a/b', 20)
    state.announce_release('a/b', 19)
    state.db.close()
    reopened = State(path)
    assert reopened.fixed_posts() == [('123', 'a/b#1', 15)]
    assert reopened.prompt('123') == '456' and reopened.last_release('a/b') == 20
    assert reopened.parts_for('123')[0] == ('a/b#2', 0, 'completed', 12)
    reopened.set_post('123', 'Investigating')
    assert not reopened.fixed_posts()
    reopened.db.close()


def test_public_release_pings_once_after_other_posts_and_rc_never_pings():
    assert life.release_ping('DELOS for Android', '1.6.3', '<#1>', '<#2>', '<:delosFire:42>').startswith(
        '@everyone <:delosFire:42>')
    order = []

    async def record(label, *args, **kwargs):
        order.append(label)
        if label == 'ping':
            assert args == ('@everyone 🎉 DELOS for Android 1.6.3 is out! The details are in <#1> and the full changelog in <#2>.',)
            assert kwargs['allowed_mentions'].everyone and not kwargs['allowed_mentions'].roles

    async def run():
        general = SimpleNamespace(send=lambda *a, **k: record('ping', *a, **k))
        channels = {'general': general, 'announcements': SimpleNamespace(mention='<#1>'),
                    'changelog': SimpleNamespace(mention='<#2>')}
        bot = SimpleNamespace(state=State(':memory:'), channel=channels.get,
                              emote=lambda name, fallback: fallback,
                              gh=SimpleNamespace(changelog_section=AsyncMock(return_value='What’s new')),
                              announce=lambda *a: record('announce'), post_changelog=lambda *a: record('changelog'),
                              sync_forums=AsyncMock(), solve_released_posts=AsyncMock())
        release = {'tag_name': 'v1.6.3', 'html_url': 'https://example.org', 'published_at': '2026-01-01T00:00:00Z'}
        await DelosBot.post_release(bot, ANDROID_REPO, release)
        await DelosBot.post_release(bot, ANDROID_REPO, release)
        await DelosBot.post_release(bot, ANDROID_REPO, release | {'tag_name': 'v1.6.4-rc.1'})
        await DelosBot.post_release(bot, ANDROID_REPO, release | {'tag_name': 'v1.6.4-beta.1'})
        assert order == ['announce', 'changelog', 'ping']
        bot.state.db.close()

    asyncio.run(run())


def test_author_reopens_legacy_done_post_and_updates_storage():
    async def run():
        result = SimpleNamespace(archived=True, id=1, owner_id=2,
                                 parent=SimpleNamespace(name='android-help'), applied_tags=[SimpleNamespace(name='Done')],
                                 send=AsyncMock())

        async def edit(**changes):
            for name, value in changes.items():
                setattr(result, name, value)
            return result

        async def tags(thread, state, platform):
            thread.applied_tags = [SimpleNamespace(name=state)]
            return thread

        result.edit = AsyncMock(side_effect=edit)
        bot = ForumLifecycle()
        bot.state = State(':memory:')
        bot.forum_lock = asyncio.Lock()
        bot.forum_kind = lambda _: 'report'
        bot.is_moderator = lambda _: False
        bot.set_tags = tags
        bot.notify_moderators = AsyncMock()
        bot.emote = lambda name, fallback: '<:delosConfused:42>'
        bot.state.link(f'{ANDROID_REPO}#9', '1')
        message = SimpleNamespace(id=3, author=SimpleNamespace(id=2, bot=False),
                                  channel=result, content='Still no audio')
        await bot.on_message(message)
        await bot.on_message(message)
        result.edit.assert_awaited_once_with(archived=False)
        assert [tag.name for tag in result.applied_tags] == ['Investigating']
        assert bot.state.post('1') == 'Investigating'
        result.send.assert_awaited_once()
        assert result.send.await_args.args[0].startswith('<:delosConfused:42> Reopened.')
        bot.notify_moderators.assert_awaited_once_with(result)
        bot.state.db.close()

    asyncio.run(run())


def test_idea_reply_names_the_custom_github_emote():
    assert '<:delosGitHub:1>' in life.first_reply('idea', None, ANDROID_REPO, github='<:delosGitHub:1>')


def test_linux_help_asks_for_the_diagnostic_log():
    assert 'Share diagnostic log' in life.first_reply('report', 'crash', 'DELOS-STREAM/DELOS-linux')
