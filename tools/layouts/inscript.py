#!/usr/bin/env python3
"""
Writes the InScript layouts of the Indian scripts from the Devanagari one (hindi.txt).
InScript puts the same letter of every Indian script on the same key, and Unicode
orders the Indian blocks alike, so a letter moves to another script by an offset.
Letters a script doesn't have are left out. Runs on the Mac; the result is plain
layout files in app/src/main/assets/layouts.

    python3 tools/layouts/inscript.py
"""
import os
import re
import unicodedata

HERE = os.path.dirname(os.path.abspath(__file__))
LAYOUTS = os.path.join(HERE, "..", "..", "app", "src", "main", "assets", "layouts")

# script block start, file, name shown, languages
SCRIPTS = [
    (0x0980, "bengali", "বাংলা ইনস্ক্রিপ্ট", "bn as"),
    (0x0A00, "gurmukhi", "ਗੁਰਮੁਖੀ ਇਨਸਕ੍ਰਿਪਟ", "pa"),
    (0x0A80, "gujarati", "ગુજરાતી ઇનસ્ક્રિપ્ટ", "gu"),
    (0x0B00, "odia", "ଓଡ଼ିଆ ଇନସ୍କ୍ରିପ୍ଟ", "or"),
    (0x0B80, "tamil", "தமிழ் இன்ஸ்கிரிப்ட்", "ta"),
    (0x0C00, "telugu", "తెలుగు ఇన్‌స్క్రిప్ట్", "te"),
    (0x0C80, "kannada", "ಕನ್ನಡ ಇನ್‌ಸ್ಕ್ರಿಪ್ಟ್", "kn"),
    (0x0D00, "malayalam", "മലയാളം ഇൻസ്ക്രിപ്റ്റ്", "ml"),
]
SHARED = {"।", "॥"}  # danda and double danda: used by every script


def move(text, base):
    """The text in the other script, or None if a letter is missing there."""
    out = []
    for c in text:
        cp = ord(c)
        if 0x0900 <= cp <= 0x097F and c not in SHARED:
            n = chr(cp - 0x0900 + base)
            if unicodedata.category(n) == "Cn" or not unicodedata.name(n, ""):
                return None
            out.append(n)
        else:
            out.append(c)
    return "".join(out)


# Scripts whose own standard layout comes first: InScript is there, but chosen by hand.
NOT_SUGGESTED = {"tamil"}  # Tamil99 (tamil99.txt)


def main():
    src = open(os.path.join(LAYOUTS, "hindi.txt"), encoding="utf-8").read().splitlines()
    for base, file, name, langs in SCRIPTS:
        out = [f"# {file.capitalize()}: InScript, made by tools/layouts/inscript.py from hindi.txt. Do not edit by hand.",
               f"name = {name}", f"languages = {langs}", "direction = ltr", "case = none", "base = common"]
        if file in NOT_SUGGESTED:
            out.append("suggested = no")
        section = None
        for line in src:
            s = line.strip()
            if not s or s.startswith("#") or re.match(r"^(name|languages|direction|case|base)\s*=", s):
                continue
            if s.startswith("["):
                section = s
                out += ["", s]
                continue
            toks = s.split()
            if section == "[letters]":
                kept = [t if t.startswith("!") else move(t, base) for t in toks]
                out.append(" ".join(t for t in kept if t))
            elif section in ("[shift]", "[long]"):
                key = move(toks[0], base)
                vals = [v for v in (move(t, base) for t in toks[2:]) if v]
                if key and vals:
                    out.append(f"{key} = {' '.join(vals)}")
        with open(os.path.join(LAYOUTS, f"{file}.txt"), "w", encoding="utf-8") as f:
            f.write("\n".join(out) + "\n")
        print(file)


if __name__ == "__main__":
    main()
