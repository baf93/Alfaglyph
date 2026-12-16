#!/usr/bin/env python3
"""
Reads a Hunspell spelling dictionary (.dic + .aff, as in LibreOffice) and expands it to
the words it accepts: each stem with the endings and beginnings its flags allow
("amico/..." -> amici, amica, amiche). build.py uses it to tell words spelled right from
slips that are frequent in the texts ("perchè", "qual'è"). Only what the lists of
Italian, English and Spanish use: suffixes and prefixes, cross products, one more suffix
after a suffix (continuation flags), FLAG long/num/UTF-8, AF aliases. Compounds are not
expanded.

    python3 tools/dict/spelling.py ~/alfaglyph-data/spell/it_IT.dic   # how many forms

Runs on the Mac only (Python 3, nothing else).
"""
import re
import sys
from collections import defaultdict


class Affix:
    __slots__ = ("strip", "add", "cont", "cond", "cross")

    def __init__(self, strip, add, cont, cond, cross):
        self.strip, self.add, self.cont, self.cond, self.cross = strip, add, cont, cond, cross


def _flags(s, kind, aliases):
    if not s:
        return []
    if aliases and s.isdigit():
        return aliases[int(s) - 1] if 0 < int(s) <= len(aliases) else []
    if kind == "long":
        return [s[i:i + 2] for i in range(0, len(s), 2)]
    if kind == "num":
        return [f for f in s.split(",") if f]
    return list(s)


def read_aff(path):
    kind, aliases = "char", []
    pfx, sfx = defaultdict(list), defaultdict(list)
    cross = {}
    lines = open(path, encoding="utf-8", errors="replace").read().splitlines()
    for line in lines:
        p = line.split()
        if p and p[0] == "FLAG" and len(p) > 1:
            kind = {"long": "long", "num": "num"}.get(p[1], "char")
    for line in lines:
        p = line.split()
        if p and p[0] == "AF" and len(p) > 1 and not p[1].isdigit():
            aliases.append(_flags(p[1], kind, None))
    for line in lines:
        p = line.split()
        if len(p) < 4 or p[0] not in ("PFX", "SFX"):
            continue
        table = pfx if p[0] == "PFX" else sfx
        if len(p) == 4 and p[2] in ("Y", "N"):
            cross[(p[0], p[1])] = p[2] == "Y"
            continue
        flag, strip, add = p[1], p[2], p[3]
        cond = p[4] if len(p) > 4 else "."
        add, _, cont = add.partition("/")
        strip = "" if strip == "0" else strip
        add = "" if add == "0" else add
        try:
            rx = re.compile(("^" + cond) if p[0] == "PFX" else (cond + "$"))
        except re.error:
            continue
        table[flag].append(Affix(strip, add, _flags(cont, kind, aliases), rx, cross.get((p[0], flag), False)))
    return kind, aliases, pfx, sfx


def _sfx(word, rules):
    for r in rules:
        if r.cond.search(word) and word.endswith(r.strip):
            yield word[:len(word) - len(r.strip)] + r.add, r


def _pfx(word, rules):
    for r in rules:
        if r.cond.search(word) and word.startswith(r.strip):
            yield r.add + word[len(r.strip):], r


class _Kept(set):
    """A set that takes only words (lower-cased) in keep: the expansion can run to tens of millions."""

    def __init__(self, keep):
        super().__init__()
        self.keep = keep

    def add(self, w):
        if self.keep is None or w.lower() in self.keep:
            super().add(w.lower())


def forms(dic_path, aff_path=None, keep=None):
    """
    Every word the dictionary accepts, in lower case (a set); with keep, only those in it
    (lower case): Italian expands to some 35 million forms, most of them with an elided
    article in front.
    """
    kind, aliases, pfx, sfx = read_aff(aff_path or dic_path[:-4] + ".aff")
    out = _Kept(keep)
    with open(dic_path, encoding="utf-8", errors="replace") as f:
        next(f)  # the count
        for line in f:
            line = line.strip()
            if not line or line.startswith("/") or line.startswith("#"):
                continue
            # "word/FLAGS  morphology": a slash escaped as "\/" is part of the word.
            entry = line.split()[0] if "\t" in line or " " in line else line
            word, _, fl = entry.replace("\\/", "\0").partition("/")
            word = word.replace("\0", "/")
            flags = _flags(fl, kind, aliases)
            out.add(word)
            prefixes = [r for fl_ in flags for r in pfx.get(fl_, ())]
            for fl_ in flags:
                for w1, r1 in _sfx(word, sfx.get(fl_, ())):
                    out.add(w1)
                    more = [w1]
                    for c in r1.cont:  # one more suffix after this one
                        for w2, _ in _sfx(w1, sfx.get(c, ())):
                            out.add(w2); more.append(w2)
                        for w2, _ in _pfx(w1, pfx.get(c, ())):
                            out.add(w2)
                    if r1.cross:
                        for w in more:
                            for w3, r3 in _pfx(w, prefixes):
                                if r3.cross:
                                    out.add(w3)
            for w1, r1 in _pfx(word, prefixes):
                out.add(w1)
                for c in r1.cont:
                    for w2, _ in _sfx(w1, sfx.get(c, ())):
                        out.add(w2)
    return out


if __name__ == "__main__":
    ask = {w.lower() for w in sys.argv[2:]}
    s = forms(sys.argv[1], keep=ask or None)
    print(f"{len(s):,} forms", file=sys.stderr)
    for w in sys.argv[2:]:
        print(w, w.lower() in s)
