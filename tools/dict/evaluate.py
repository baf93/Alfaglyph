#!/usr/bin/env python3
"""
Measures the tap decoder on the Mac: takes words, simulates imprecise taps on a
QWERTY keyboard (Gaussian noise around each key's centre), decodes them with the same
rules as app/.../dict/Decoder.kt, and reports how often the right word comes first
and in the top three.

    python3 tools/dict/evaluate.py app/dictionaries/en.dict --words 2000 --noise 0.35

Words are drawn from the dictionary by frequency (like real typing), or read from
--text (one sentence per line, e.g. Tatoeba). Change the constants here and in
Decoder.kt together.
"""
import argparse
import heapq
import math
import random
import re
import struct
import unicodedata

_scores = {}
SPREAD = 0.55
NATS_PER_STEP = 0.03
OMIT = 4.0
OMIT_DOUBLE = 2.0
EXTRA = 4.0
EXTRA_DOUBLE = 2.0
SWAP = 3.0
ERRORS = 0.0
HARD = False
LAST_SLIPS = 0
AGAIN = 0.5
EDITS_AT = (5, 8)  # taps from which 2 and 3 slips are allowed (Decoder.maxEdits)
MAX_TAP = 6.0
SWAP_TAP = 2.0  # swapped letters only on taps near their keys (Decoder.SWAP_TAP)
BEHIND = 8.0    # no path this many nats behind the best one (Decoder.BEHIND)
MAX_COST = 16.0
FAR = 8.0
BEAM = 600

ROWS = ["qwertyuiop", "asdfghjkl", "zxcvbnm"]
OFFSET = [0.0, 0.5, 1.5]


def centers():
    c = {}
    for r, (row, off) in enumerate(zip(ROWS, OFFSET)):
        for i, ch in enumerate(row):
            c[ch] = (off + i + 0.5, r * 1.4 + 0.7)  # keys are 1 wide, 1.4 tall
    return c


KEYS = centers()
KW, KH = 1.0, 1.4


def fold(word):
    """Must match Dictionary.fold in the app: marks are accents except in the scripts of
    India and South-East Asia (U+0900 to U+109F), where they are vowels with keys of their own."""
    s = unicodedata.normalize("NFD", word)
    s = "".join(c for c in s if c not in "'’"
                and not (unicodedata.category(c) == "Mn" and not "\u0900" <= c <= "\u109f"))
    return s.lower()


class Dict:
    def __init__(self, path):
        self.b = open(path, "rb").read()
        assert self.b[:4] == b"AGD1"
        ll = self.b[6]
        self.root, self.count = struct.unpack(">II", self.b[7 + ll:15 + ll])

    def node(self, o):
        b = self.b
        nw = b[o]; o += 1
        words = []
        for _ in range(nw):
            q = b[o]; p = int.from_bytes(b[o + 1:o + 4], "big")
            words.append((b[p + 1:p + 1 + b[p]].decode(), q)); o += 4
        nk = b[o]; o += 1
        kids = []
        for _ in range(nk):
            ch, mx, off = struct.unpack(">HBI", b[o:o + 7]); kids.append((chr(ch), mx, off)); o += 7
        return words, kids

    def all_words(self):
        out = []
        stack = [self.root]
        while stack:
            w, k = self.node(stack.pop())
            out += w
            stack += [off for _, _, off in k]
        return out


def spatial(tap, ch):
    c = KEYS.get(ch)
    if c is None:
        return FAR
    dx = (tap[0] - c[0]) / (KW * SPREAD)
    dy = (tap[1] - c[1]) / (KH * SPREAD)
    return 0.5 * (dx * dx + dy * dy)


def max_edits(n):
    """Slips allowed in a word of n taps: one in a short word, more in a long one."""
    return 1 if n < EDITS_AT[0] else 2 if n < EDITS_AT[1] else 3


def decode(d, taps, limit=3):
    """Same search as Decoder.kt: taps against the trie, with max_edits(n) slips at most."""
    n = len(taps)
    found = {}
    frontier = [(d.root, 0, 0.0, 0, "")]
    seen = {}
    most = max_edits(n)
    for _ in range(n + most + 1):
        if not frontier:
            break
        nxt = []
        bound = min(MAX_COST, min(s[2] for s in frontier) + BEHIND)

        def push(s):
            if s[2] > bound:
                return
            k = (s[0], s[1])
            if k in seen and seen[k] <= s[2]:
                return
            seen[k] = s[2]
            nxt.append(s)

        for node, t, cost, edits, last in frontier:
            words, kids = d.node(node)
            if t == n:
                for w, q in words:
                    sc = cost - q * NATS_PER_STEP
                    if w not in found or found[w] > sc:
                        found[w] = sc
            tap = taps[t] if t < n else None
            nxt_tap = taps[t + 1] if t + 1 < n else None
            for ch, _, child in kids:
                if tap is not None:
                    c = spatial(tap, ch)
                    if c < MAX_TAP:
                        push((child, t + 1, cost + c, edits, ch))
                if edits < most:
                    # A letter left out: cheaper when it doubles the one before ("helo").
                    push((child, t, cost + (OMIT_DOUBLE if ch == last else OMIT), edits + 1, ch))
                    # Two letters swapped ("teh"): this letter on the next tap, the next on this one.
                    if nxt_tap is not None:
                        c1 = spatial(nxt_tap, ch)
                        if c1 < SWAP_TAP:
                            for ch2, _, child2 in d.node(child)[1]:
                                c2 = spatial(tap, ch2)
                                if c2 < SWAP_TAP:
                                    push((child2, t + 2, cost + c1 + c2 + SWAP, edits + 1, ch2))
            if tap is not None and edits < most:
                # A tap too many: cheaper when it repeats the letter before ("helllo").
                extra = EXTRA_DOUBLE if last and spatial(tap, last) < 1.0 else EXTRA
                push((node, t + 1, cost + extra, edits + 1, last))
        frontier = sorted(nxt, key=lambda s: s[2])[:BEAM] if len(nxt) > BEAM else nxt
    global _scores
    _scores = found
    return [w for w, _ in sorted(found.items(), key=lambda kv: kv[1])[:limit]]


def taps_for(f, rnd, noise, errors):
    """
    Taps for the folded word f: Gaussian noise around each key, and with probability
    errors one slip: a letter left out, a letter doubled, or two letters swapped.
    With HARD (--hard), a slip can also be a tap on a key next to the right one, and
    after each slip another one comes with probability AGAIN, at most one in three
    letters: the "several letters wrong" a hurried thumb makes.
    """
    letters = list(f)
    near = []  # positions tapped on a neighbouring key
    slips = 0
    while errors and len(letters) >= 3 and rnd.random() < (errors if slips == 0 else AGAIN):
        if slips and slips >= len(f) // 3:
            break  # at most one slip in three letters
        kinds = ["omit", "omit", "double", "swap"] + (["near", "near"] if HARD else [])
        kind = rnd.choice(kinds)
        i = rnd.randrange(len(letters) - 1)
        if kind == "omit":
            del letters[i + 1]
        elif kind == "double":
            letters.insert(i, letters[i])
        elif kind == "swap":
            letters[i], letters[i + 1] = letters[i + 1], letters[i]
        else:
            letters[i] = neighbour(letters[i], rnd)
        slips += 1
        if not HARD:
            break
    global LAST_SLIPS
    LAST_SLIPS = slips
    return [(rnd.gauss(KEYS[ch][0], noise * KW), rnd.gauss(KEYS[ch][1], noise * KH)) for ch in letters]


def neighbour(ch, rnd):
    """A key next to ch's (the ones whose centres are within 1.2 key widths)."""
    x, y = KEYS[ch]
    near = [k for k, (a, b) in KEYS.items() if k != ch and math.hypot(a - x, (b - y) / KH) < 1.2]
    return rnd.choice(near) if near else ch


def decode_scored(d, taps, limit=3):
    # The same search, with scores: lower is better.
    global _scores
    words = decode(d, taps, limit)
    return [(w, _scores[w]) for w in words]


def known(d, f):
    """True if the folded word f ends at a node of the trie with a word."""
    node = d.root
    for ch in f:
        _, kids = d.node(node)
        nxt = [off for c, _, off in kids if c == ch]
        if not nxt:
            return False
        node = nxt[0]
    return bool(d.node(node)[0])


def typed_of(taps):
    return "".join(min(KEYS, key=lambda k: (KEYS[k][0] - x) ** 2 + ((KEYS[k][1] - y) / 1.4) ** 2) for x, y in taps)


def literal_cost(taps, typed):
    return sum(spatial(t, ch) for t, ch in zip(taps, typed))


def autocorrect_report(d, rnd, sample, noise, oov):
    """
    How the rule "replace an unknown word by the best candidate when best score minus the
    cost of the letters as typed is under D, and the second candidate is at least M worse"
    would do: typos fixed, typos changed into the wrong word, and unknown words typed on
    purpose (names, rare words: oov) spoilt. Same rule as AlfaglyphIme.correction().
    """
    def cases(words, want_typo):
        out = []
        for w in words:
            f = fold(w)
            if any(ch not in KEYS for ch in f):
                continue
            taps = taps_for(f, rnd, noise, ERRORS if want_typo else 0)
            typed = typed_of(taps)
            if want_typo and (typed == f or known(d, typed)):
                continue  # nothing to correct: right, or another real word
            if not want_typo and (typed != f or known(d, f)):
                continue  # only unknown words typed right
            got = decode_scored(d, taps)
            if not got:
                out.append((99, 0, False, len(f))); continue
            gap = got[1][1] - got[0][1] if len(got) > 1 else 99
            out.append((got[0][1] - literal_cost(taps, typed), gap, fold(got[0][0]) == f, len(typed)))
        return out
    typo = cases(sample, True)
    kept = cases(oov, False)
    print(f"typos {len(typo)}, unknown words typed on purpose {len(kept)}")
    print("    D     M  long   fixed  wrong  unknown spoilt")
    for t in (-0.5, 0, 0.5):
        for m in (0.2, 0.7):
            for lg in (0, 0.5, 1, 1.5, 2):
                ok = lambda b, n: b - lg * max(0, n - 4) <= t
                fixed = sum(1 for b, g, r, n in typo if ok(b, n) and g >= m and r)
                wrong = sum(1 for b, g, r, n in typo if ok(b, n) and g >= m and not r)
                spoilt = sum(1 for b, g, r, n in kept if ok(b, n) and g >= m)
                print(f"{t:5} {m:5} {lg:5} {100 * fixed / len(typo):6.1f}% {100 * wrong / len(typo):5.1f}% {100 * spoilt / max(1, len(kept)):6.1f}%")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("dict")
    ap.add_argument("--words", type=int, default=1000)
    ap.add_argument("--noise", type=float, default=0.35, help="tap spread, in key widths")
    ap.add_argument("--text", help="file of sentences to take words from")
    ap.add_argument("--seed", type=int, default=1)
    ap.add_argument("--errors", type=float, default=0.0, help="share of words with a slip: letter left out, doubled or swapped")
    ap.add_argument("--hard", action="store_true", help="slips can be a neighbouring key, and come several to a word (AGAIN)")
    ap.add_argument("--edits-at", default="5,8", help="taps from which 2 and 3 slips are allowed")
    ap.add_argument("--uniform", type=int, help="draw evenly from the N most frequent words instead")
    ap.add_argument("--autocorrect", metavar="WORDS_TSV", help="report autocorrect thresholds; rare words of this words.tsv are the unknown words typed on purpose")
    args = ap.parse_args()
    rnd = random.Random(args.seed)
    global ERRORS, HARD
    ERRORS = args.errors
    HARD = args.hard
    global EDITS_AT
    EDITS_AT = tuple(int(x) for x in args.edits_at.split(','))
    d = Dict(args.dict)

    if args.text:
        pool = [w for line in open(args.text, encoding="utf-8") for w in re.findall(r"[^\W\d_]+", line)]
        sample = [rnd.choice(pool) for _ in range(args.words)]
    else:
        words = sorted(((w, q) for w, q in d.all_words() if len(fold(w)) >= 2), key=lambda x: -x[1])
        weights = [math.exp(q * NATS_PER_STEP) for _, q in words]
        if args.uniform:
            sample = [w for w, _ in rnd.choices(words[: args.uniform], k=args.words)]
        else:
            sample = [w for w, _ in rnd.choices(words, weights=weights, k=args.words)]

    if args.autocorrect:
        rare = [l.split("\t")[0] for l in open(args.autocorrect, encoding="utf-8") if l.rstrip().split("\t")[-1].isdigit() and 6 <= int(l.rstrip().split("\t")[-1]) <= 15]
        rare = [w for w in rare if w.islower() and len(w) >= 3]
        autocorrect_report(d, rnd, sample, args.noise, rnd.sample(rare, min(1500, len(rare))))
        return

    typed_ok = top1 = top3 = damaged = 0
    misses = []
    for w in sample:
        f = fold(w)
        if any(ch not in KEYS for ch in f):
            continue
        taps = taps_for(f, rnd, args.noise, ERRORS)
        # What plain typing gives: the key under each tap.
        typed = "".join(min(KEYS, key=lambda k: (KEYS[k][0] - x) ** 2 + ((KEYS[k][1] - y) / 1.4) ** 2) for x, y in taps)
        typed_ok += typed == f
        got = [fold(x) for x in decode(d, taps)]
        top1 += bool(got) and got[0] == f
        top3 += f in got
        if typed == f and got and got[0] != f:
            damaged += 1
        if not got or got[0] != f:
            misses.append((w, typed, got[:3]))
    n = len(sample)
    print(f"words {n}  noise {args.noise}")
    print(f"plain keys right   {100 * typed_ok / n:5.1f}%")
    print(f"decoder first      {100 * top1 / n:5.1f}%")
    print(f"decoder in top 3   {100 * top3 / n:5.1f}%")
    print(f"right words spoilt {100 * damaged / max(1, typed_ok):5.1f}% (typed right, decoder put another first)")
    for m in misses[:15]:
        print("  miss", m)


if __name__ == "__main__":
    main()
