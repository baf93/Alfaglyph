#!/usr/bin/env python3
"""
Writes app/src/main/assets/emoji/keywords/<lang>.txt, the words to search emoji by, from
Unicode CLDR's annotations (Unicode License v3), for every language of the layouts.

    python3 tools/emoji/keywords.py            # downloads from the cldr-json repository
    python3 tools/emoji/keywords.py --src DIR  # or reads DIR/<lang>/annotations.json and
                                               # DIR/<lang>/annotationsDerived.json

Output: the licence notice, then one line per emoji of emoji.txt: the emoji, a tab, its
name and keywords separated by "|", lower case. Skin-tone forms are left out: the search
shows the plain emoji, which keeps its tones on long press.
Runs on the computer only (Python 3, nothing else).
"""
import argparse
import json
import os
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "..", "..", "app", "src", "main", "assets")
OUT = os.path.join(ASSETS, "emoji", "keywords")
BASE = "https://raw.githubusercontent.com/unicode-org/cldr-json/main/cldr-json"
NOTICE = "# Emoji names and keywords from Unicode CLDR. Made by tools/emoji/keywords.py.\n" \
         "# © 2026 Unicode®, Inc. Unicode License v3: https://www.unicode.org/license.txt\n"
# CLDR's code where it differs from ours.
CLDR = {"nb": "no"}
TONES = {chr(c) for c in range(0x1F3FB, 0x1F400)}


def languages():
    langs = set()
    for f in os.listdir(os.path.join(ASSETS, "layouts")):
        if not f.endswith(".txt"):
            continue
        for line in open(os.path.join(ASSETS, "layouts", f), encoding="utf-8"):
            if line.startswith("languages"):
                langs.update(line.split("=", 1)[1].replace(",", " ").split())
    return sorted(langs)


def emoji_list():
    """The plain emoji of emoji.txt (first on each line), keyed without FE0F."""
    out = {}
    for line in open(os.path.join(ASSETS, "emoji", "emoji.txt"), encoding="utf-8"):
        if line.startswith("#") or line.startswith("[") or not line.strip():
            continue
        e = line.split()[0]
        out[e.replace("️", "")] = e
    return out


def fetch(lang, kind, src):
    name = "annotations" if kind == "annotations" else "annotationsDerived"
    if src:
        path = os.path.join(src, lang, name + ".json")
        return json.load(open(path, encoding="utf-8")) if os.path.exists(path) else None
    url = f"{BASE}/cldr-annotations{'' if kind == 'annotations' else '-derived'}-full/{name}/{lang}/annotations.json"
    try:
        with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "Alfaglyph-tools"})) as r:
            return json.load(r)
    except Exception:
        return None


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--src")
    args = ap.parse_args()
    known = emoji_list()
    os.makedirs(OUT, exist_ok=True)
    for lang in languages():
        words = {}
        for kind in ("annotations", "derived"):
            data = fetch(CLDR.get(lang, lang), kind, args.src)
            if not data:
                continue
            root = data.get("annotations") or data.get("annotationsDerived") or {}
            for e, a in root.get("annotations", {}).items():
                if any(c in TONES for c in e):
                    continue
                emoji = known.get(e.replace("️", ""))
                if emoji is None:
                    continue
                names = a.get("tts", []) + a.get("default", [])
                seen = words.setdefault(emoji, [])
                for w in names:
                    w = w.strip().lower()
                    if w and w not in seen and "|" not in w:
                        seen.append(w)
        if not words:
            print(lang, "nothing in CLDR")
            continue
        order = list(known.values())
        with open(os.path.join(OUT, lang + ".txt"), "w", encoding="utf-8") as f:
            f.write(NOTICE)
            for e in order:
                if e in words:
                    f.write(e + "\t" + "|".join(words[e]) + "\n")
        print(lang, len(words), "emoji")


if __name__ == "__main__":
    main()
