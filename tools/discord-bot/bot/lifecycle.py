"""Pure forum states, routing hints and Discord copy."""
import re
from datetime import datetime

from .routing import ANDROID_REPO, APPLE_REPO, plain_name

TAG_EMOJI = {'New': '🆕', 'Planned': '📌', 'Investigating': '🔎', 'Fixed': '🛠️', 'Solved': '✅', 'Closed': '🔒'}
TAG_EMOTES = {'New': 'delosHi', 'Planned': 'delosGitHub', 'Investigating': 'delosThink',
              'Fixed': 'delosBug', 'Solved': 'delosGG', 'Closed': 'delosThumbsUp'}
STATE_TAGS = {name.casefold() for name in TAG_EMOJI} | {'done'}
PLATFORMS = {'android', 'apple', 'tv'}
TERMINAL = {'Solved', 'Closed'}
SOLVED_PROMPT = "Glad it works! Shall I mark this as solved? A moderator or you can react ✅ to this message."


def forum_kind(name):
    name = plain_name(name)
    return 'idea' if name == 'ideas' else 'report' if name.endswith('-help') else None


def tracking_state(kind):
    return 'Planned' if kind == 'idea' else 'Investigating'


def existing_state(tags):
    lookup = {name.casefold(): name for name in TAG_EMOJI} | {'done': 'Solved'}
    return next((lookup[t.casefold()] for t in tags if t.casefold() in lookup), 'New')


def desired_tags(current, available, state, platform=None):
    """Preserve user tag order and reserve one slot for state; add an inferred platform only if it fits."""
    known = {name.casefold(): name for name in available}
    target = known.get(state.casefold())
    users = [tag for tag in current if tag.casefold() not in STATE_TAGS]
    if not target:
        return list(current)
    if platform and not any(tag.casefold() in PLATFORMS for tag in users) and len(users) < 4:
        inferred = known.get(platform.casefold())
        if inferred:
            users.append(inferred)
    return users[:4] + [target]


def _pattern(words):
    return re.compile(r'(?<!\w)(?:' + '|'.join(re.escape(word) for word in words.split('|')) + r')(?!\w)', re.I)


_TV = _pattern('shield|google tv|android tv|chromecast|fire tv|tv box|tcl|sony bravia|onn|apple tv|tv')
_APPLE = _pattern('iphone|ipad|mac|macos|ios|ipados|tvos|apple')
_ANDROID = _pattern('android|odin|retroid|pixel|samsung|android phone')
_TOPICS = {key: _pattern(words) for key, words in {
    'audio': 'audio|sound|delay|lag behind|late|surround|headphones',
    'crash': 'crash|crashes|crashed|closes|force close|stops',
    'connection': "pair|pairing|pin|offline|can't connect|cannot connect|timeout|timed out",
    'controller': 'controller|gamepad|button|buttons|8bitdo|dualsense|xbox',
    'video': 'video|stutter|stutters|black screen|artifacts|decoder|fps',
    'install': 'install|installation|update|updating|apk|testflight',
}.items()}


def classify(title, starter):
    text = f'{title}\n{starter}'.replace('’', "'")
    platform = 'TV' if _TV.search(text) else 'Apple' if _APPLE.search(text) else 'Android' if _ANDROID.search(text) else None
    # The title is the clearest statement of the problem; otherwise use the first match in the post.
    hits = [(match.start(), topic) for topic, regex in _TOPICS.items() if (match := regex.search(text))]
    return platform, min(hits)[1] if hits else None


def first_reply(kind, topic, repo, emoji='', github='🐙'):
    prefix = f'{emoji} ' if emoji else ''
    if kind == 'idea':
        return (f'{prefix}Thanks for sharing the idea! A moderator will review it. If they pick it up, '
                f'a {github} reaction turns this post into a GitHub issue, and we’ll share progress here.')
    android = repo != APPLE_REPO   # Android and Linux share the settings and the diagnostic log
    log = ('a diagnostic log (Settings → About → Debug info → Share diagnostic log, or Report a problem)'
           if android else 'the crash report if available, with any personal details removed')
    details = {
        'audio': ('Which output are you using (HDMI, TV speakers, or headphones), and what audio settings are on? '
                  + ('Include surround, System equalizer and Low-latency audio.' if android else 'Include the output and channel layout.')),
        'crash': f'What were you doing just before it closed? Please share {log}.',
        'connection': 'Which host are you connecting to (Vibepollo, Apollo, Sunshine or PlayStation), and are both devices on the same network?',
        'controller': 'Which controller is it, how is it connected, and which button or action is affected?',
        'video': 'Which codec, resolution and frame rate are you using? What do you see, and when does it start?',
        'install': ('Which APK and install method did you use?' if android else 'Which install or update method did you use?')
                   + ' What error do you see?',
    }.get(topic, f'Which host are you using? What happens, and how can we reproduce it? If possible, share {log}.')
    return f'{prefix}Thanks for posting! Please add anything missing: your device, OS version and DELOS version. {details}'


def release_ping(name, version, announcements, changelog, emoji='🎉'):
    return (f'@everyone {emoji} {name} {version} is out! The details are in {announcements} '
            f'and the full changelog in {changelog}.')


def tracking_message(kind, link, emoji):
    label = 'Planned' if kind == 'idea' else 'Investigating'
    return f'{emoji} **{label}:** {link} tracks this post on GitHub. I’ll share progress here.'


def fixed_message(link=None, emoji='🛠️'):
    detail = f'Fixed in {link}.' if link else 'Marked fixed on GitHub.'
    return f'{emoji} {detail} It ships in the next release; I’ll post here when it’s out.'


def released_message(repo, name, version, link, emoji='✅'):
    update = ('Update in the app (Settings → About → Check now).' if repo == ANDROID_REPO
              else 'Use the release page for update instructions.')
    return f'{emoji} Released in {name} {version}: <{link}>. {update} If it still happens, reply here.'


def closed_message(issue, reason=None, duplicate=None, emoji='🔒'):
    if duplicate:
        return f'{emoji} Closed as a duplicate of {duplicate}. Please follow that issue for updates.'
    return f'{emoji} Closed: {reason.rstrip(".") + "." if reason else f"{issue} was closed as not planned."}'


def solved_message(note=None, emoji='✅'):
    return f'{emoji} Marked solved. {note}' if note else f'{emoji} Marked solved. If it comes back, reply here.'


def closure_state(reason):
    return 'Fixed' if reason == 'completed' else 'Closed'


def parts_state(results):
    if not results or 'open' in results:
        return None
    return 'Fixed' if all(result == 'completed' for result in results) else 'Closed'

_STILL_BROKEN = re.compile(
    r"\b(?:does(?:n't| not) work|not fixed|same (?:problem|issue)|broken|"
    r"(?:happens?|happened|crashes?|fails?|lags?|stutters?) again|still (?:happens?|seeing|getting|having|no|"
    r"crashes?|fails?|lags?|stutters?|broken|not working|does(?:n't| not) work|the same))\b", re.I)


def automatic_reopen(state, kind, content, *, author, linked, moderator):
    if state not in {'Solved', 'Fixed'} or moderator or (linked and not author):
        return None
    text = content.strip().replace('’', "'")
    if not (_STILL_BROKEN.search(text) or re.fullmatch(r'(?:still|again)[.!?]*', text, re.I)):
        return None
    return tracking_state(kind)


def reopened_message(repo, emoji='🔎'):
    log = ('Settings → About → Debug info → Share diagnostic log' if repo == ANDROID_REPO
           else 'Report a problem, if available')
    return f'{emoji} Reopened. Please share your DELOS version and a diagnostic log ({log}).'


def duplicate_comment_link(repo, number, comment):
    match = re.search(
        r'\bduplicate(?:\s+of|:)?[ \t]+(?:https://github\.com/([\w.-]+/[\w.-]+)/issues/|([\w.-]+/[\w.-]+)#|#)(\d+)\b',
        comment, re.I)
    if not match:
        return None
    target, other = match[1] or match[2] or repo, match[3]
    return f'[#{other}](<https://github.com/{target}/issues/{other}>)' if (target, other) != (repo, str(number)) else None


def github_time(value):
    return datetime.fromisoformat(value.replace('Z', '+00:00')).timestamp() if value else None


def release_covers(fixed_at, published_at):
    return fixed_at is not None and published_at is not None and fixed_at < published_at


_SOLVED = re.compile(r'(?:solved|fixed it|works now|it works now)[!.\s]*', re.I)


def reports_solved(content):
    return _SOLVED.fullmatch(content.strip()) is not None


def closing_link(events, repo):
    for event in reversed(events):
        if event.get('event') != 'closed':
            continue
        url = event.get('commit_url') or ''
        path = re.fullmatch(r'https://api\.github\.com/repos/([\w.-]+/[\w.-]+)/commits/([a-fA-F0-9]+)', url)
        commit = path[2] if path else event.get('commit_id')
        target = path[1] if path else repo
        if isinstance(commit, str) and re.fullmatch(r'[a-fA-F0-9]{7,64}', commit):
            return f'[{commit[:7]}](<https://github.com/{target}/commit/{commit}>)'
        source = (event.get('source') or {}).get('issue') or {}
        pr = (source.get('pull_request') or {}).get('html_url')
        if pr and re.fullmatch(r'https://github\.com/[\w.-]+/[\w.-]+/pull/\d+', pr):
            return f'[PR #{pr.rsplit("/", 1)[-1]}](<{pr}>)'
        break
    return None


def duplicate_link(events):
    for event in reversed(events):
        if event.get('event') not in ('marked_as_duplicate', 'duplicated'):
            continue
        source = (event.get('source') or {}).get('issue') or {}
        url = source.get('html_url') or (event.get('canonical') or {}).get('html_url')
        if url and re.fullmatch(r'https://github\.com/[\w.-]+/[\w.-]+/issues/\d+', url):
            return f'[#{url.rsplit("/", 1)[-1]}](<{url}>)'
    return None
