"""Changelog parsing and Discord-sized chunking. Pure functions, no network.

The changelog is the shared DELOS changelog (DELOS-STREAM/.github): every `## [X.Y.Z]` version holds one `### Android`,
`### Linux` or `### Apple` section, and each of them the Keep a Changelog groups as `#### Added`, `#### Fixed`, ...
"""
import re

EMBED_LIMIT = 4096   # embed description
FIELD_LIMIT = 1024   # embed field value

_VERSION_HEADING = re.compile(r'^## \[(?P<version>[^\]]+)\](?P<rest>.*)$')


def section(changelog: str, version: str) -> str | None:
    """The body of `## [version]` in a Keep a Changelog file (without the heading), or None."""
    version = version.lstrip('v')
    lines, inside = [], False
    for line in changelog.splitlines():
        m = _VERSION_HEADING.match(line)
        if m:
            if inside:
                break
            inside = m.group('version') == version
            continue
        if inside:
            if re.match(r'^\[[^\]]+\]:\s', line):   # compare links at the bottom
                break
            lines.append(line)
    if not inside and not lines:
        return None
    text = '\n'.join(lines).strip()
    return text or None


def platform_section(changelog: str, version: str, platform: str) -> str | None:
    """The theme of `## [version]` and its `### platform` section, with the platform's `####` groups as `###` headings
    (the shape split_groups reads), or None when the version or the platform section is missing."""
    body = section(changelog, version)
    if body is None:
        return None
    summary, sections = split_groups(body)
    groups = next((text for heading, text in sections if heading.lower() == platform.lower()), None)
    if not groups:
        return None
    groups = re.sub(r'^####(\s)', r'###\1', groups, flags=re.M)
    return f'{summary}\n\n{groups}'.strip()


def versions(changelog: str, platform: str | None = None) -> list[str]:
    """Released versions in file order (newest first), without Unreleased; with a platform, only those that have its section."""
    out = []
    for line in changelog.splitlines():
        m = _VERSION_HEADING.match(line)
        if m and m.group('version').lower() != 'unreleased':
            if platform is None or platform_section(changelog, m.group('version'), platform):
                out.append(m.group('version'))
    return out


def release_body(body: str) -> str:
    """A GitHub release page in the shape split_groups reads: without its `## DELOS x.y.z ...` title and with its
    `####` groups as `###`, so a long page splits into one embed per group (1.7.0 overflowed one embed)."""
    lines = [line for line in body.strip().splitlines() if not re.match(r'^##\s', line)]
    return re.sub(r'^####(\s)', r'###\1', '\n'.join(lines), flags=re.M).strip()


def split_groups(body: str) -> tuple[str, list[tuple[str, str]]]:
    """(summary, [(heading, text)]) from a section: the text before the first `###` and each `### Heading` group."""
    summary, groups, current, buf = [], [], None, []
    for line in body.splitlines():
        m = re.match(r'^###\s+(.*)$', line)
        if m:
            if current is not None:
                groups.append((current, '\n'.join(buf).strip()))
            current, buf = m.group(1).strip(), []
        elif current is None:
            summary.append(line)
        else:
            buf.append(line)
    if current is not None:
        groups.append((current, '\n'.join(buf).strip()))
    return '\n'.join(summary).strip(), groups


def summary_line(body: str) -> str:
    """The italic one-line theme under a version heading, without the underscores."""
    summary, _ = split_groups(body)
    line = summary.strip().splitlines()[0] if summary.strip() else ''
    return line.strip().strip('_*').strip()


def chunks(text: str, limit: int = EMBED_LIMIT) -> list[str]:
    """Splits text into pieces no longer than limit, at list items / paragraphs, then lines, then hard."""
    text = text.strip()
    if not text:
        return []
    if len(text) <= limit:
        return [text]
    items = re.split(r'\n(?=- |\* |\n)', text)   # keep each list item whole when possible
    out, cur = [], ''
    for item in items:
        piece = item if not cur else '\n' + item
        if len(cur) + len(piece) <= limit:
            cur += piece
            continue
        if cur:
            out.append(cur.strip())
        if len(item) <= limit:
            cur = item
            continue
        # a single item longer than the limit: cut at spaces
        while len(item) > limit:
            cut = item.rfind(' ', 0, limit)
            cut = cut if cut > limit // 2 else limit
            out.append(item[:cut].strip())
            item = item[cut:].strip()
        cur = item
    if cur.strip():
        out.append(cur.strip())
    return out


def kind(tag: str, flagged: bool = False) -> str:
    """'release' for vX.Y.Z, 'beta' for a test build for testers (vX.Y.Z-beta.N), 'skip' for every other prerelease:
    a release candidate (vX.Y.Z-rc.N) only checks that the release build passes and is not announced."""
    if re.match(r'^v?\d+\.\d+\.\d+-beta(\.|$)', tag):
        return 'beta'
    if flagged or re.match(r'^v?\d+\.\d+\.\d+-', tag):
        return 'skip'
    return 'release'
