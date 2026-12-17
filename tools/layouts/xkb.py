#!/usr/bin/env python3
"""
Turns the "basic" variant of an XKB symbols file (xkeyboard-config, MIT licence) into
the rows of a layout file: the digit row and the three letter rows, the first level on
the keys and the second in a [shift] section. Prints them; the layout file around them
(header, bottom row, long presses) is written by hand.

    python3 -I tools/layouts/xkb.py symbols/la
    python3 -I tools/layouts/xkb.py symbols/pk urd-phonetic   # another variant than "basic"
"""
import re
import sys

NAMES = {"exclam": "!", "at": "@", "numbersign": "#", "dollar": "$", "percent": "%", "asciicircum": "^",
         "ampersand": "&", "asterisk": "*", "parenleft": "(", "parenright": ")", "minus": "-", "underscore": "_",
         "equal": "=", "plus": "+", "bracketleft": "[", "bracketright": "]", "braceleft": "{", "braceright": "}",
         "semicolon": ";", "colon": ":", "apostrophe": "'", "quotedbl": '"', "comma": ",", "period": ".",
         "slash": "/", "question": "?", "less": "<", "greater": ">", "backslash": "\\", "bar": "|",
         "grave": "`", "asciitilde": "~", "EuroSign": "€", "guillemotleft": "«", "guillemotright": "»"}
ROWS = [("AE", 12), ("AD", 12), ("AC", 11), ("AB", 10)]


def sym(s):
    s = s.strip()
    if re.fullmatch(r"0x100[0-9a-fA-F]{4,5}", s):  # Unicode keysym written as a number
        s = "U" + s[5:]
    if re.fullmatch(r"U[0-9a-fA-F]{4,5}", s):
        c = chr(int(s[1:], 16))
        return None if c in "‌‍" else c
    return NAMES.get(s)


def escape(c):
    return "\\" + c if c in "!#\\" else c


def main():
    text = open(sys.argv[1], encoding="utf-8").read()
    variant = sys.argv[2] if len(sys.argv) > 2 else "basic"
    block = re.search(r'xkb_symbols\s+"' + re.escape(variant) + r'"\s*\{(.*?)\n\};', text, re.S).group(1)
    keys = {}
    for name, body in re.findall(r"key\s+<(\w+)>\s*\{\s*\[([^\]]*)\]", block):
        keys[name] = [sym(x) for x in body.split(",")]
    shift = []
    for prefix, n in ROWS:
        row = []
        for i in range(1, n + 1):
            k = keys.get(f"{prefix}{i:02d}")
            if not k or not k[0]:
                continue
            row.append(escape(k[0]))
            if len(k) > 1 and k[1] and k[1] != k[0]:
                shift.append(f"{escape(k[0])} = {escape(k[1])}")
        print(" ".join(row))
    print("\n[shift]")
    print("\n".join(shift))


if __name__ == "__main__":
    main()
