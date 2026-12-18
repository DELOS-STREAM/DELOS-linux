import os
import tempfile

from bot import changelog as cl
from bot.state import State

SAMPLE = """# Changelog

## [Unreleased]

### Fixed
- **Pending**: not released.

## [1.5.0] - 2026-11-29
_Per-app settings for every stream setting, a tidier stream menu._

### Added
- **Per-app settings**: every setting.

### Fixed
- **Portal glow**: round again.

## [1.4.1] - 2026-11-28
_Problem reports include PlayStation streams._

### Fixed
- **Reports**: PS streams.

[Unreleased]: https://github.com/x/y/compare/v1.5.0...HEAD
[1.5.0]: https://github.com/x/y/compare/v1.4.1...v1.5.0
"""


def test_section_returns_only_that_version():
    body = cl.section(SAMPLE, 'v1.5.0')
    assert body.startswith('_Per-app settings')
    assert '### Added' in body and '### Fixed' in body
    assert 'Reports' not in body and 'Pending' not in body


def test_last_section_stops_at_compare_links():
    body = cl.section(SAMPLE, '1.4.1')
    assert body.endswith('PS streams.')
    assert 'compare' not in body


def test_unknown_version_is_none():
    assert cl.section(SAMPLE, '9.9.9') is None


def test_versions_skip_unreleased_newest_first():
    assert cl.versions(SAMPLE) == ['1.5.0', '1.4.1']


def test_groups_and_summary():
    summary, groups = cl.split_groups(cl.section(SAMPLE, '1.5.0'))
    assert cl.summary_line(cl.section(SAMPLE, '1.5.0')) == 'Per-app settings for every stream setting, a tidier stream menu.'
    assert [g[0] for g in groups] == ['Added', 'Fixed']
    assert groups[1][1] == '- **Portal glow**: round again.'


SHARED = """# Changelog

## [Unreleased]

### Android

#### Fixed
- **Pending**: not released.

## [1.7.0] - 2026-12-20
_Linux arrives._

### Android

#### Added
- **Ambient mode**: soft background.

### Linux

#### Added
- **Installer**: one file.

#### Fixed
- **Deck**: works again.

## [1.6.3] - 2026-12-02
_TV boxes._

### Android

#### Fixed
- **Log**: fast.

[1.6.3]: https://github.com/x/y/compare/v1.6.2...v1.6.3
"""


def test_platform_section_gives_theme_and_only_that_platform():
    body = cl.platform_section(SHARED, 'v1.7.0', 'Linux')
    summary, groups = cl.split_groups(body)
    assert cl.summary_line(body) == 'Linux arrives.'
    assert groups == [('Added', '- **Installer**: one file.'), ('Fixed', '- **Deck**: works again.')]
    assert 'Ambient' not in body
    _, android = cl.split_groups(cl.platform_section(SHARED, '1.7.0', 'Android'))
    assert android == [('Added', '- **Ambient mode**: soft background.')]


def test_platform_missing_in_a_version_is_none():
    assert cl.platform_section(SHARED, '1.6.3', 'Linux') is None    # released for Android only
    assert cl.platform_section(SHARED, '9.9.9', 'Android') is None
    assert cl.platform_section(SHARED, '1.6.3', 'android').endswith('- **Log**: fast.')   # case-insensitive, stops at links


def test_versions_per_platform():
    assert cl.versions(SHARED) == ['1.7.0', '1.6.3']
    assert cl.versions(SHARED, 'Linux') == ['1.7.0']
    assert cl.versions(SHARED, 'Apple') == []


def test_chunks_respect_limit_and_keep_items_whole():
    items = [f'- **Item {i}**: ' + 'word ' * 40 for i in range(60)]
    parts = cl.chunks('\n'.join(items), 1000)
    assert all(len(p) <= 1000 for p in parts)
    assert ''.join(parts).count('- **Item') == 60          # nothing lost
    assert all(p.startswith('- **Item') for p in parts)   # no item cut in the middle


def test_single_item_longer_than_limit_is_cut():
    parts = cl.chunks('- ' + 'x ' * 3000, 1000)
    assert len(parts) > 1 and all(len(p) <= 1000 for p in parts)


def test_release_kinds():
    assert cl.kind('v1.6.0-beta.1') == 'beta'
    assert cl.kind('v1.6.0-beta.1', flagged=True) == 'beta'
    assert cl.kind('v1.5.0-rc.1') == 'skip'          # only checks that the release build passes
    assert cl.kind('v1.5.0-rc.1', flagged=True) == 'skip'
    assert cl.kind('v1.5.0') == 'release'


def test_first_run_seeds_and_later_runs_report_only_new():
    with tempfile.TemporaryDirectory() as d:
        state = State(os.path.join(d, 's.db'))
        assert state.new_items('releases:r', 'release', ['r@v1.4.0', 'r@v1.5.0']) == []   # old ones never posted
        assert state.new_items('releases:r', 'release', ['r@v1.5.0', 'r@v1.6.0']) == ['r@v1.6.0']
        state.mark('release', 'r@v1.6.0')
        reopened = State(os.path.join(d, 's.db'))   # survives a restart
        assert reopened.new_items('releases:r', 'release', ['r@v1.6.0']) == []


def test_idea_links_follow_issue_until_closed():
    with tempfile.TemporaryDirectory() as d:
        state = State(os.path.join(d, 's.db'))
        state.link('o/android#12', '111')
        state.link('o/apple#3', '222')
        assert state.thread_for('o/android#12') == '111' and state.issue_for('222') == 'o/apple#3'
        assert state.open_links('o/android') == [('o/android#12', '111')]   # per repository
        state.close_link('o/android#12')
        assert state.open_links('o/android') == []          # closed: Done is posted only once
        assert state.issue_for('111') == 'o/android#12'     # a second reaction does not open a duplicate


def test_split_parts_reads_the_closing_comment():
    from bot.main import split_parts
    text = ('Split into #153, #154 and DELOS-STREAM/DELOS-apple#7; see also '
            'https://github.com/DELOS-STREAM/DELOS-android/issues/157 and #152 (this one), #153 again.')
    assert split_parts('DELOS-STREAM/DELOS-android', 152, text) == [
        'DELOS-STREAM/DELOS-android#153', 'DELOS-STREAM/DELOS-android#154', 'DELOS-STREAM/DELOS-apple#7',
        'DELOS-STREAM/DELOS-android#157']
    assert split_parts('o/r', 1, 'No issues here, color #fff.') == []


def test_parts_close_one_by_one_until_the_last():
    with tempfile.TemporaryDirectory() as d:
        state = State(os.path.join(d, 's.db'))
        state.add_parts('111', ['o/a#2', 'o/a#3', 'o/b#4'])
        assert state.open_parts('o/a') == [('o/a#2', '111'), ('o/a#3', '111')]
        state.close_part('o/a#2', '111', 'completed', 10)
        state.close_part('o/a#3', '111', 'completed', 11)
        assert state.open_parts('o/a') == []
        assert state.open_parts('o/b') == [('o/b#4', '111')]
        state.close_part('o/b#4', '111', 'not_planned', 12)
        assert state.open_parts('o/b') == []
        assert {k: reason for k, _, reason, _ in state.parts_for('111')} == {
            'o/a#2': 'completed', 'o/a#3': 'completed', 'o/b#4': 'not_planned'}


def test_release_page_body_splits_into_groups():
    # a release page has a ## title and #### groups; it must split per group, not land in one oversized summary
    page = "## DELOS 1.7.0 for Android\n\n_Theme._\n\n**Intro.**\n\n#### Added\n- **A:** x\n\n#### Fixed\n- **B:** y\n"
    summary, groups = cl.split_groups(cl.release_body(page))
    assert summary == "_Theme._\n\n**Intro.**"
    assert [h for h, _ in groups] == ["Added", "Fixed"]
