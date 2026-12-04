#!/usr/bin/env python3
"""What a shell file needs before it builds for the desktop.

`python3 shell-desktop/closure.py com/limelight/shell/screens/WelcomeIntro.kt [...]` compiles the given files with
the shared list, adds every shell file that declares a name the compiler cannot resolve, and repeats. It prints the
files pulled in and the names left unresolved (Android APIs or code outside the shell): the work list for that screen.
It does not change the lists (pass --write to append the pulled-in files that compile to shared-sources.txt).
"""
import collections
import pathlib
import re
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = ROOT / "app/src/main/java"
DESK = ROOT / "shell-desktop"
DECL = re.compile(r"^(?:@\w+(?:\([^)]*\))?\s+)*(?:(?:internal|public|inline|private|data|enum|sealed|abstract|open|annotation|value|fun interface|operator|suspend|tailrec|const|lateinit)\s+)*(?:fun|val|var|object|class|interface|typealias)\s+(?:<[^>]*>\s*)?(?:[\w.]+\.)?(\w+)", re.M)


def index():
    names = collections.defaultdict(set)
    for p in (MAIN / "com/limelight/shell").rglob("*.kt"):
        text = p.read_text()
        for m in DECL.finditer(text):
            if "private " in text[m.start():m.end()]:
                continue
            names[m.group(1)].add(str(p.relative_to(MAIN)))
    return names


def compile_with(extra):
    lst = DESK / "shared-sources.txt"
    base = lst.read_text()
    try:
        lst.write_text(base + "".join(f"{f}\n" for f in extra))
        run = subprocess.run([str(ROOT / "gradlew"), "-p", "shell-desktop", "compileKotlin", "-q"], cwd=ROOT, capture_output=True, text=True)
        return run.stdout + run.stderr
    finally:
        lst.write_text(base)


def main():
    targets = [a for a in sys.argv[1:] if not a.startswith("--")]
    shared = {l.strip() for l in (DESK / "shared-sources.txt").read_text().splitlines() if l.strip() and not l.startswith("#")}
    twins = {str(p.relative_to(DESK / "src/main/kotlin")) for p in (DESK / "src/main/kotlin").rglob("*.kt")}
    names = index()
    files = list(dict.fromkeys(targets))
    while True:
        out = compile_with(files)
        missing = collections.Counter(re.findall(r"Unresolved reference '(\w+)'", out))
        added = False
        for name in missing:
            for f in sorted(names.get(name, ())):
                if f not in files and f not in shared and f not in twins and not f.endswith(".android.kt"):
                    files.append(f)
                    added = True
        if not added:
            break
    errors = re.findall(r"^e: file://\S+/generated/shared/(\S+?\.kt):", out, re.M)
    per_file = collections.Counter(errors)
    print(f"files ({len(files)}), errors per file:")
    for f in files:
        print(f"  {per_file.get(f, 0):4d}  {f}")
    print("unresolved names:")
    for name, n in missing.most_common(60):
        where = ",".join(sorted(names.get(name, ()))) or "-"
        print(f"  {n:4d}  {name}  [{where}]")


if __name__ == "__main__":
    main()
