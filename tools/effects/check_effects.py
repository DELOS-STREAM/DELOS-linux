#!/usr/bin/env python3
"""Every costly drawing effect of the interface has a decided light look for weak TV devices.

A TV box or an older Apple TV cannot draw what a phone or a handheld draws, and an effect added without thinking of them made their
menus stutter. This check finds the calls that cost GPU or CPU time on every frame (the primitives below) and compares them with the
ledger next to this file, `effects.txt`: one line per file and primitive, with how often it occurs and what the light look does about it.

  <file> | <primitive> | <count> | <decision>: <reason>

Decisions:
  off      the light look does not draw it (name the gate)
  light    the light look draws a cheaper variant (name it)
  bounded  the light look draws it: small, still once drawn, or a short one-off; say why it is cheap there
  absent   the screen or feature does not exist on a light device

Usage:
  python3 tools/effects/check_effects.py          # exit 1 when an effect is new, gone or undecided
  python3 tools/effects/check_effects.py --list   # every occurrence as path:line: primitive
  python3 tools/effects/check_effects.py --draft  # ledger lines for what is missing, to be decided by hand

Comments and imports do not count. Python 3.9 compatible, standard library only.
"""
import collections
import os
import re
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
LEDGER = os.path.join(os.path.dirname(os.path.abspath(__file__)), "effects.txt")
SOURCES = "app/src/main/java/com/limelight/shell"
SUFFIX = ".kt"
DECISIONS = ("off", "light", "bounded", "absent")

# Each pattern is searched in a file's whole code, so it may span lines
PRIMITIVES = {
    # Not a focus holder's own blur(key) or blur(id)
    "blur": r"\.blur\((?!key\)|id\))|\bBlurEffect\(|\bBlurMaskFilter\(|createBlurEffect\(",
    "glass": r"\bhazeBlur\(|\bhazeGlass\(|\bhazeSource\(",
    "shadow": r"\bsetShadowLayer\(|\bdropShadow\(|\binnerShadow\(|\.shadow\(|\bDropShadowPainter\(",
    # A text's Shadow(color, offset, blur); a box's Shadow(radius = ...) is drawn by one of the shadow calls above
    "text shadow": r"(?<!\.)\bShadow\((?!\s*radius\b)",
    "shader": r"\bRuntimeShader\(|createRuntimeShaderEffect\(",
    "offscreen layer": r"CompositingStrategy\.Offscreen|\bsaveLayer\(",
    # An infinite transition, an effect's loop (EffectPace.kt), or a loop without an end that waits for frames or runs an animation within its first lines
    "endless animation": r"\bremember(?:InfiniteTransition|EffectLoop)\(|\bwhile \((?:true|isActive)\)(?:[^\n]*?| \{\n(?:[^\n]*\n){0,4}?[^\n]*)"
                         r"(?:\bwithFrame|\bwithInfiniteAnimationFrame|\.animateTo\(|\.animateScrollTo\()",
}


def code_lines(text):
    """The lines of [text] with comments blanked, so line numbers stay."""
    text = re.sub(r"/\*.*?\*/", lambda m: "\n" * m.group(0).count("\n"), text, flags=re.S)
    for number, line in enumerate(text.split("\n"), 1):
        line = re.sub(r"(^|\s)//.*", "", line)
        if not re.match(r"\s*import ", line):
            yield number, line


def hits(text):
    """Every primitive in the Kotlin [text] with its line number, in the order of [PRIMITIVES]."""
    lines = dict(code_lines(text))
    code = "\n".join(lines.get(number, "") for number in range(1, text.count("\n") + 2))
    for primitive, pattern in PRIMITIVES.items():
        for hit in re.finditer(pattern, code):
            yield primitive, code.count("\n", 0, hit.start()) + 1


def occurrences(root):
    base = os.path.join(root, SOURCES)
    for folder, _, names in sorted(os.walk(base)):
        for name in sorted(names):
            if not name.endswith(SUFFIX):
                continue
            path = os.path.join(folder, name)
            with open(path, encoding="utf-8") as file:
                for primitive, number in hits(file.read()):
                    yield os.path.relpath(path, base), primitive, number


def read_ledger(path):
    entries, errors = {}, []
    with open(path, encoding="utf-8") as file:
        for number, line in enumerate(file, 1):
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            parts = [part.strip() for part in line.split("|", 3)]
            if len(parts) != 4 or not parts[2].isdigit():
                errors.append(f"effects.txt:{number}: not '<file> | <primitive> | <count> | <decision>: <reason>'")
                continue
            decision, _, reason = parts[3].partition(":")
            if decision not in DECISIONS or not reason.strip():
                errors.append(f"effects.txt:{number}: needs one of {', '.join(DECISIONS)} and a reason")
            if (parts[0], parts[1]) in entries:
                errors.append(f"effects.txt:{number}: a second line for {parts[0]}, {parts[1]}")
            entries[parts[0], parts[1]] = int(parts[2])
    return entries, errors


def compare(found, ledger):
    problems = []
    for (path, primitive), lines in sorted(found.items()):
        known = ledger.get((path, primitive), 0)
        if len(lines) > known:
            problems.append(
                f"{path}: {primitive} {len(lines)}x (line {', '.join(map(str, lines))}), {known or 'none'} in the ledger. "
                "What does the light look do about it?")
        elif len(lines) < known:
            problems.append(f"{path}: {primitive} {len(lines)}x, {known} in the ledger: correct the count")
    problems += [f"{path}: {primitive} is gone: remove its line" for path, primitive in sorted(ledger) if (path, primitive) not in found]
    return problems


def main(arguments):
    found = collections.defaultdict(list)
    for path, primitive, number in occurrences(ROOT):
        found[path, primitive].append(number)
    if "--list" in arguments:
        for (path, primitive), lines in sorted(found.items()):
            for number in lines:
                print(f"{SOURCES}/{path}:{number}: {primitive}")
        return 0
    ledger, errors = read_ledger(LEDGER)
    if "--draft" in arguments:
        for (path, primitive), lines in sorted(found.items()):
            if ledger.get((path, primitive)) != len(lines):
                print(f"{path} | {primitive} | {len(lines)} | ")
        return 0
    problems = errors + compare(found, ledger)
    for problem in problems:
        print(problem)
    print(f"{sum(map(len, found.values()))} costly effects in {len({path for path, _ in found})} files, {len(problems)} problems")
    if problems:
        print("Decide the light look first: docs/gui/PERFORMANCE.md, \"The light look\". Then update tools/effects/effects.txt.")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
