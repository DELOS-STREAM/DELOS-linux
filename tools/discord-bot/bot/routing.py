"""Where a moderator's 🐙 on the first message of a forum post sends it: which repository, labels and milestone."""
from dataclasses import dataclass

ANDROID_REPO = 'DELOS-STREAM/DELOS-android'
APPLE_REPO = 'DELOS-STREAM/DELOS-apple'
LINUX_REPO = 'DELOS-STREAM/DELOS-linux'


@dataclass(frozen=True)
class IssueRoute:
    repo: str
    labels: tuple[str, ...]
    milestone: str
    kind: str   # 'idea' or 'report': the wording of the issue body and of the reply in the post


def plain_name(channel_name: str) -> str:
    """'📣・announcements' -> 'announcements'."""
    return channel_name.split('・')[-1].strip().lower()


def issue_route(forum_name: str, tags: set[str]) -> IssueRoute | None:
    """An #ideas post becomes an idea (DELOS-apple when it has only the Apple tag); a post in a *-help forum becomes a report
    to triage, in the repository the forum is named after (apple-help: DELOS-apple, linux-help: DELOS-linux, every other: DELOS-android). Other forums: none."""
    name = plain_name(forum_name)
    if name == 'ideas':
        repo = APPLE_REPO if 'Apple' in tags and 'Android' not in tags else ANDROID_REPO
        return IssueRoute(repo, ('idea',), 'Research and ideas', 'idea')
    if name.endswith('-help'):
        repo = APPLE_REPO if name.startswith('apple') else LINUX_REPO if name.startswith('linux') else ANDROID_REPO
        return IssueRoute(repo, ('needs-triage',), 'After publication', 'report')
    return None
