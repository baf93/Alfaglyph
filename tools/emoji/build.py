#!/usr/bin/env python3
"""
Writes app/src/main/assets/emoji/emoji.txt from Unicode's emoji-test.txt
(https://unicode.org/Public/emoji/latest/emoji-test.txt, Unicode License v3).

    curl -o /tmp/emoji/emoji-test.txt https://unicode.org/Public/emoji/latest/emoji-test.txt
    python3 tools/emoji/build.py /tmp/emoji/emoji-test.txt

Output: one "[group]" line per category, then one line per emoji: the emoji, then its
skin-tone versions if it has any, separated by spaces. Only fully-qualified emoji; the
app hides those the phone's font cannot draw.
"""
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "..", "app", "src", "main", "assets", "emoji", "emoji.txt")

GROUPS = {
    "Smileys & Emotion": "smileys",
    "People & Body": "people",
    "Animals & Nature": "nature",
    "Food & Drink": "food",
    "Travel & Places": "travel",
    "Activities": "activities",
    "Objects": "objects",
    "Symbols": "symbols",
    "Flags": "flags",
}
TONES = {chr(c) for c in range(0x1F3FB, 0x1F400)}


def main():
    src = sys.argv[1]
    groups = {}  # name -> {base: [variants]}
    keys_of = {}  # name -> {base without FE0F: base}
    group = None
    version = ""
    notice = ""
    for line in open(src, encoding="utf-8"):
        if line.startswith("# ©") and not notice:
            notice = line.strip()
        if line.startswith("# Version:"):
            version = line.split(":", 1)[1].strip()
        m = re.match(r"# group: (.+)", line)
        if m:
            group = GROUPS.get(m.group(1).strip())
            if group:
                groups.setdefault(group, {})
            continue
        if not group or line.startswith("#") or ";" not in line:
            continue
        codes, rest = line.split(";", 1)
        if not rest.strip().startswith("fully-qualified"):
            continue
        emoji = "".join(chr(int(c, 16)) for c in codes.split())
        # The base without tones; the variation selector FE0F is left out of the match,
        # since "🖐️" has it and "🖐🏻" does not.
        key = "".join(c for c in emoji if c not in TONES and c != "\ufe0f")
        entries = groups[group]
        keys = keys_of.setdefault(group, {})
        if emoji == "".join(c for c in emoji if c not in TONES) or key not in keys:
            entries.setdefault(emoji, [])
            keys.setdefault(key, emoji)
        else:
            entries[keys[key]].append(emoji)
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "w", encoding="utf-8") as f:
        f.write(f"# Emoji {version}, from Unicode's emoji-test.txt. Made by tools/emoji/build.py.\n")
        f.write(f"{notice} Unicode License v3: https://www.unicode.org/license.txt\n")
        for name, entries in groups.items():
            f.write(f"[{name}]\n")
            for base, variants in entries.items():
                f.write(" ".join([base] + variants[:25]) + "\n")
    print(OUT, sum(len(e) for e in groups.values()), "emoji")


if __name__ == "__main__":
    main()
