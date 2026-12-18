from bot.routing import LINUX_REPO, ANDROID_REPO, APPLE_REPO, issue_route


def test_help_posts_become_reports_in_the_forums_repository():
    android = issue_route('🤖・android-help', set())
    assert (android.repo, android.labels, android.kind) == (ANDROID_REPO, ('needs-triage',), 'report')
    assert issue_route('apple-help', set()).repo == APPLE_REPO


def test_ideas_keep_their_platform_rule_and_other_forums_send_nothing():
    assert issue_route('💡・ideas', {'Apple'}).repo == APPLE_REPO
    assert issue_route('💡・ideas', {'Apple', 'Android'}).repo == ANDROID_REPO
    assert issue_route('💡・ideas', set()).labels == ('idea',)
    assert issue_route('📣・announcements', set()) is None


def test_linux_help_goes_to_linux_repo():
    assert issue_route('🐧・linux-help', set()).repo == LINUX_REPO
