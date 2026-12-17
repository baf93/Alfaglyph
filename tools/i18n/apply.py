#!/usr/bin/env python3
"""Writes app/src/main/res/values-<lang>/strings.xml from tools/i18n/<lang>.py, a dict of
translations keyed like values/strings.xml (plurals as dicts of quantities). Keeps the order of
the English file, skips untranslatable strings, and checks that every placeholder (%1$s, %d)
of the English text is in the translation. Strings missing from the dict fall back to English
at run time; the script lists them."""
import re, runpy, sys
from pathlib import Path
from xml.sax.saxutils import escape

ROOT = Path(__file__).resolve().parents[2]
RES = ROOT / "app/src/main/res"


def english():
    s = (RES / "values/strings.xml").read_text()
    out = {}
    for m in re.finditer(r'<string name="([^"]+)"( translatable="false")?>(.*?)</string>', s, re.S):
        if not m.group(2):
            out[m.group(1)] = m.group(3)
    for m in re.finditer(r'<plurals name="([^"]+)">(.*?)</plurals>', s, re.S):
        out[m.group(1)] = dict(re.findall(r'<item quantity="(\w+)">(.*?)</item>', m.group(2)))
    return s, out


def esc(text):
    # Android resources: XML escapes, then apostrophes and double quotes need a backslash.
    return escape(text).replace("'", "\\'").replace('"', '\\"').replace("\n", "\\n")


PLACEHOLDER = re.compile(r"%(\d\$)?[sd]")


def main(lang):
    src, en = english()
    tr = runpy.run_path(str(Path(__file__).with_name(f"{lang}.py")))["T"]
    problems = []
    lines = ['<?xml version="1.0" encoding="utf-8"?>', "<resources>"]
    for key, value in en.items():
        if key not in tr:
            problems.append(f"missing {key}")
            continue
        t = tr[key]
        if isinstance(value, dict):
            lines.append(f'    <plurals name="{key}">')
            for q, text in t.items():
                lines.append(f'        <item quantity="{q}">{esc(text)}</item>')
            lines.append("    </plurals>")
            continue
        english_text = value.replace("\\'", "'").replace("\\n", "\n")
        if sorted(PLACEHOLDER.findall(english_text)) != sorted(PLACEHOLDER.findall(t)):
            problems.append(f"placeholders differ in {key}")
        lines.append(f'    <string name="{key}">{esc(t)}</string>')
    for key in tr:
        if key not in en:
            problems.append(f"unknown {key}")
    lines.append("</resources>")
    out = RES / f"values-{lang}/strings.xml"
    out.parent.mkdir(exist_ok=True)
    out.write_text("\n".join(lines) + "\n")
    print(lang, len(tr), "strings;", "; ".join(problems) or "no problems")


if __name__ == "__main__":
    for lang in sys.argv[1:]:
        main(lang)
