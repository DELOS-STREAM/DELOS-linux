#!/usr/bin/env python3
"""Grow shell-desktop/shared-sources.txt and shared-tests.txt with every shell file that now builds for the desktop.

The compiler is the judge: all Kotlin files of the app (the shell first of all) without Android imports are tried at once, the files the compiler reports
are dropped, and that repeats until the build is clean. The same for their pure JVM tests. Run from the repository
root with JAVA_HOME set: `python3 shell-desktop/grow.py`. It only adds lines; review the diff and run the gate.
"""
import pathlib
import re
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = ROOT / "app/src/main/java"
TEST = ROOT / "app/src/test/java"
DESK = ROOT / "shell-desktop"
ANDROID = re.compile(
    r"^import (android\.|androidx\.(activity|core|preference|lifecycle))"
    r"|\bR\.(font|raw|xml|drawable)\.|\bandroid\.[a-z]+\.[A-Z]",
    re.M,
)
TEST_ONLY_JVM = re.compile(r"robolectric|^import android\.|@RunWith|com\.limelight\.R\b|mockito", re.M)


def listed(name):
    return [l.strip() for l in (DESK / name).read_text().splitlines() if l.strip() and not l.startswith("#")]


def failing(task, folder):
    run = subprocess.run([str(ROOT / "gradlew"), "-p", "shell-desktop", task, "-q"], cwd=ROOT, capture_output=True, text=True)
    out = run.stdout + run.stderr
    files = set(re.findall(rf"generated/{folder}/([^:]+\.(?:kt|java)):", out))
    if run.returncode != 0 and not files:
        sys.exit(f"{task} failed for another reason:\n{out[-3000:]}")
    return files


def grow(list_name, candidates, task, folder):
    base = (DESK / list_name).read_text()
    ok = False
    try:
        while candidates:
            (DESK / list_name).write_text(base + "".join(f"{c}\n" for c in candidates))
            bad = failing(task, folder)
            if not bad:
                ok = True
                break
            candidates = [c for c in candidates if c not in bad]
    finally:
        if not ok:
            (DESK / list_name).write_text(base)
    return candidates


def main():
    shared = set(listed("shared-sources.txt"))
    sources = sorted(
        str(p.relative_to(MAIN)) for p in (MAIN / "com/limelight").rglob("*")
        if p.suffix in (".kt", ".java")
        if str(p.relative_to(MAIN)) not in shared and not p.name.endswith(".android.kt") and not ANDROID.search(p.read_text())
    )
    added = grow("shared-sources.txt", sources, "compileJava", "shared")
    print(f"sources: +{len(added)} ({len(shared) + len(added)} shared of {sum(1 for _ in (MAIN / 'com/limelight/shell').rglob('*.kt'))} shell files)")
    for a in added:
        print("  " + a)

    now = listed("shared-sources.txt")
    tested = set(listed("shared-tests.txt"))
    tests = sorted(
        t for t in (s[:-3] + "Test.kt" for s in now)
        if t not in tested and (TEST / t).is_file() and not TEST_ONLY_JVM.search((TEST / t).read_text())
    )
    added_tests = grow("shared-tests.txt", tests, "test", "shared-tests")
    print(f"tests: +{len(added_tests)}")
    for a in added_tests:
        print("  " + a)


if __name__ == "__main__":
    main()
