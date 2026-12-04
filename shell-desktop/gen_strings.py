#!/usr/bin/env python3
"""Turns the Android string resources into what DELOS for Linux reads through ShellText.

Writes, under --out:
- kotlin/com/limelight/R.kt: `R.string`, `R.plurals` and `R.array` with one Int id per name (sorted by name, so the
  ids are the same on every run). Shared shell code keeps writing `R.string.x`.
- resources/delos/strings/<tag>.json for each language (en, cs, de, es, fr, ja, ko, pt-BR, uk, zh-CN): the texts that
  language's values directory defines, as Android's aapt2 compiles them (whitespace, quotes, escapes, @string refs).
- resources/delos/strings/ids.json: the names in id order, so an id maps back to a name.
Standard library only; run by shell-desktop's Gradle build. The Android parity test checks every text against the
real Android Resources (DesktopStringsParityTest).
"""
import argparse
import json
import pathlib
import re
import xml.etree.ElementTree as ET

LANGUAGES = {"values": "en", "values-cs": "cs", "values-de": "de", "values-es": "es", "values-fr": "fr",
             "values-ja": "ja", "values-ko": "ko", "values-pt-rBR": "pt-BR", "values-uk": "uk", "values-zh-rCN": "zh-CN"}
BASES = {"string": 0x7F010000, "plurals": 0x7F020000, "array": 0x7F030000}


def element_text(element):
    """The raw text of an element with its inline markup dropped (aapt2 keeps only the characters)."""
    return "".join(element.itertext())


def compile_text(raw):
    """aapt2's rules for a string value: escapes, double-quoted spans keep whitespace, otherwise whitespace collapses."""
    out = []
    quoted = False
    pending_space = False
    i = 0
    while i < len(raw):
        c = raw[i]
        if c == "\\" and i + 1 < len(raw):
            n = raw[i + 1]
            if n == "u" and re.fullmatch(r"[0-9a-fA-F]{4}", raw[i + 2:i + 6] or ""):
                ch, i = chr(int(raw[i + 2:i + 6], 16)), i + 6
            else:
                ch, i = {"n": "\n", "t": "\t"}.get(n, n), i + 2
            if pending_space and out:
                out.append(" ")
            pending_space = False
            out.append(ch)
            continue
        if c == '"':
            quoted = not quoted
            i += 1
            continue
        if not quoted and c in " \t\n\r":  # only ASCII whitespace collapses; no-break spaces stay
            pending_space = True
            i += 1
            continue
        if pending_space and out:
            out.append(" ")
        pending_space = False
        out.append(c)
        i += 1
    return "".join(out)


def load(res):
    tables = {}
    for folder, tag in LANGUAGES.items():
        table = {"strings": {}, "plurals": {}, "arrays": {}}
        for path in sorted((res / folder).glob("*.xml")):
            root = ET.parse(path).getroot()
            for el in root:
                name = el.get("name")
                if name is None:
                    continue
                if tag != "en" and el.get("translatable") == "false":
                    continue
                if el.tag == "string":
                    table["strings"][name] = el
                elif el.tag == "plurals":
                    table["plurals"][name] = {item.get("quantity"): compile_text(element_text(item)) for item in el.findall("item")}
                elif el.tag == "string-array":
                    table["arrays"][name] = [element_text(item) for item in el.findall("item")]
        tables[tag] = table
    return tables


def resolve(tables):
    """Compiles strings and resolves `@string/x` references within each language, falling back to English."""
    raw_strings = {tag: dict(table["strings"]) for tag, table in tables.items()}
    raw_arrays = {tag: dict(table["arrays"]) for tag, table in tables.items()}
    for tag, table in tables.items():
        def text_of(name, seen=(), own=raw_strings[tag]):
            el = own.get(name, raw_strings["en"].get(name))
            raw = element_text(el).strip()
            if raw.startswith("@string/") and name not in seen:
                return text_of(raw[len("@string/"):], seen + (name,))
            return compile_text(element_text(el))

        def item(raw):
            raw = raw.strip()
            return text_of(raw[len("@string/"):]) if raw.startswith("@string/") else compile_text(raw)

        table["strings"] = {name: text_of(name) for name in table["strings"]}
        # An array defined only in values/ still resolves its @string items in this language, as Android does.
        arrays = {**raw_arrays["en"], **raw_arrays[tag]}
        table["arrays"] = {name: [item(x) for x in items] for name, items in arrays.items()}
    return tables


def kotlin_r(names):
    lines = ["// Generated from app/src/main/res by shell-desktop/gen_strings.py. Do not edit.",
             "@file:Suppress(\"ClassName\", \"ObjectPropertyName\")", "", "package com.limelight", "", "object R {"]
    for kind, base in BASES.items():
        lines.append(f"    object {kind} {{")
        lines += [f"        const val {n} = 0x{base + i:08x}" for i, n in enumerate(names[kind])]
        lines.append("    }")
    lines.append("}")
    return "\n".join(lines) + "\n"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--res", required=True, type=pathlib.Path)
    parser.add_argument("--out", required=True, type=pathlib.Path)
    args = parser.parse_args()
    tables = resolve(load(args.res))
    en = tables["en"]
    names = {"string": sorted(en["strings"]), "plurals": sorted(en["plurals"]), "array": sorted(en["arrays"])}
    kotlin = args.out / "kotlin/com/limelight/R.kt"
    kotlin.parent.mkdir(parents=True, exist_ok=True)
    kotlin.write_text(kotlin_r(names))
    data = args.out / "resources/delos/strings"
    data.mkdir(parents=True, exist_ok=True)
    (data / "ids.json").write_text(json.dumps(names, ensure_ascii=False))
    for tag, table in tables.items():
        (data / f"{tag}.json").write_text(json.dumps(table, ensure_ascii=False, sort_keys=True))


if __name__ == "__main__":
    main()
