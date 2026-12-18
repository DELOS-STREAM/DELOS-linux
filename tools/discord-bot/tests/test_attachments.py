import asyncio
from pathlib import Path
from types import SimpleNamespace as NS
from unittest.mock import AsyncMock

from bot.forum import MAX_VIDEO_BYTES, ForumLifecycle
from bot.main import GitHub


def attachment(name, size=6):
    async def save(path):
        return path.write_bytes(b'sample')

    return NS(filename=name, size=size, url=f'https://cdn.discordapp.com/attachments/{name}?signed=example',
              save=AsyncMock(side_effect=save))


def create_report(files=(), replies=(), upload_ok=True):
    starter = NS(id=42, content='A report', attachments=files)

    async def history(**kwargs):
        assert kwargs['after'] is starter and kwargs['oldest_first'] and kwargs['limit'] is None
        assert kwargs['before'] is not None
        for bot, text, files in replies:
            yield NS(author=NS(bot=bot), content=text, attachments=files)

    thread = NS(id=42, starter_message=starter, name='Report', parent=NS(name='android-help'),
                applied_tags=[], jump_url='https://discord.example/report', history=history, send=AsyncMock())
    saved = []

    async def upload(repo, number, paths):
        assert number == 1
        assert all(path.read_bytes() == b'sample' for path in paths)
        saved.extend(paths)
        return upload_ok

    bot = ForumLifecycle()
    bot.guild_id, bot.user = 1, NS(id=2)
    bot.forum_lock = asyncio.Lock()
    bot.thread_for_id = AsyncMock(return_value=thread)
    bot.post_state = lambda _: 'New'
    bot.is_moderator = lambda _: True
    bot.state = NS(issue_for=lambda _: None, link=lambda *_: None, mark=lambda *_: None)
    bot.state_mark = lambda _: ''
    bot.emote = lambda _, fallback: fallback
    bot.transition = AsyncMock()
    bot.problems = {}
    bot.gh = NS(can_write=True, attach_media=AsyncMock(side_effect=upload), comment_on_issue=AsyncMock(),
                create_issue=AsyncMock(return_value={'number': 1}))
    payload = NS(guild_id=1, user_id=3, member=NS(), channel_id=42, message_id=42, emoji=NS(name='🐙'))
    asyncio.run(bot.on_raw_reaction_add(payload))
    bot.gh.create_issue.assert_awaited_once()
    return bot.gh.create_issue.call_args.args[2], bot, thread, saved


def test_reports_copy_human_discussion_and_upload_local_media_in_order():
    image = attachment('shot.png')
    video = attachment('clip.mp4')
    other = attachment('another shot.png')
    bot_image = attachment('bot.png')
    body, bot, _, saved = create_report([image], [
        (False, f'First reply: {video.url}', [video]),
        (True, 'Bot status', [bot_image]),
        (False, 'Second reply <@1234>', [other]),
    ])
    assert body.index('### Discussion from Discord') < body.index('First reply: [Discord media]') < body.index('Second reply')
    assert not any(term in body for term in ('Bot status', 'cdn.discordapp.com', '<@1234>'))
    assert [path.name for path in saved] == ['1-shot.png', '2-clip.mp4', '3-another-shot.png']
    assert all(not path.parent.exists() for path in saved)
    bot_image.save.assert_not_awaited()
    bot.gh.attach_media.assert_awaited_once()


def test_media_failure_keeps_issue_without_discord_file_links():
    large = attachment('large.mp4', MAX_VIDEO_BYTES + 1)
    image = attachment('shot.png')
    body, bot, thread, saved = create_report([large, image], upload_ok=False)
    assert not any(file.url in body for file in (large, image))
    assert list(bot.problems) == ['attachments'] and bot.gh.attach_media.await_count == 1
    assert 'Some media could not be transferred' in thread.send.call_args.args[0]
    assert all(not path.exists() for path in saved)
    large.save.assert_not_awaited()


def test_empty_report_has_no_discussion_and_does_not_run_uploader():
    body, bot, _, _ = create_report()
    assert '### Discussion' not in body
    bot.gh.attach_media.assert_not_awaited()


def test_long_discussion_continues_in_comments_without_dropping_messages():
    texts = ['a' * 40_000, 'b' * 40_000]
    body, bot, _, _ = create_report(replies=[(False, text, []) for text in texts])
    assert '### Discussion' not in body
    comments = '\n'.join(call.args[2] for call in bot.gh.comment_on_issue.await_args_list)
    assert comments.index(texts[0]) < comments.index(texts[1])


def test_native_upload_edits_existing_issue_with_local_files(monkeypatch):
    process = NS(wait=AsyncMock(return_value=0), returncode=0)
    spawn = AsyncMock(return_value=process)
    monkeypatch.setattr(asyncio, 'create_subprocess_exec', spawn)
    assert asyncio.run(GitHub('example').attach_media('example/repo', 42, [Path('/tmp/shot.png'), Path('/tmp/clip.mp4')]))
    assert spawn.call_args.args == ('gh', 'issue', 'edit', '42', '--repo', 'github.com/example/repo',
                                   '--attach', '/tmp/shot.png', '--attach', '/tmp/clip.mp4')
