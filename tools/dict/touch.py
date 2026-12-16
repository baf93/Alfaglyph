#!/usr/bin/env python3
"""
How much the personal touch model (AlfaglyphIme TouchModel) helps someone who taps off
centre: words from Tatoeba typed with a steady offset, decoded with the key centres
moved by what was learned from the words before (as the app does), against without.

    touch.py --dict it.dict --sentences ita_sentences.tsv.bz2 --dx 0.25 --dy 0.3
"""
import argparse, bz2, random, re
import evaluate as e

PRIOR = 30     # taps of a key before its offset counts in full (TouchModel.PRIOR)
OUTLIER = 0.8  # taps further than this from the key, in key sizes, teach nothing


class Touch:
    def __init__(self):
        self.n, self.sx, self.sy = {}, {}, {}

    def learn(self, letters, taps):
        for ch, (x, y) in zip(letters, taps):
            c = e.KEYS.get(ch)
            if c is None:
                continue
            dx, dy = (x - c[0]) / e.KW, (y - c[1]) / e.KH
            if abs(dx) > OUTLIER or abs(dy) > OUTLIER:
                continue
            self.n[ch] = self.n.get(ch, 0) + 1
            self.sx[ch] = self.sx.get(ch, 0.0) + dx
            self.sy[ch] = self.sy.get(ch, 0.0) + dy

    def keys(self, base):
        out = dict(base)
        for ch, n in self.n.items():
            k = 1.0 / (n + PRIOR)  # mean shrunk toward the centre: sum / (n + PRIOR)
            out[ch] = (base[ch][0] + self.sx[ch] * k * e.KW, base[ch][1] + self.sy[ch] * k * e.KH)
        return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dict", required=True)
    ap.add_argument("--sentences", required=True)
    ap.add_argument("--lang", default="it")
    ap.add_argument("--words", type=int, default=3000)
    ap.add_argument("--noise", type=float, default=0.3)
    ap.add_argument("--dx", type=float, default=0.0, help="steady offset, in key widths")
    ap.add_argument("--dy", type=float, default=0.0, help="steady offset, in key heights")
    ap.add_argument("--seed", type=int, default=1)
    a = ap.parse_args()
    d = e.Dict(a.dict)
    rnd = random.Random(a.seed)
    words = []
    with bz2.open(a.sentences, "rt") as f:
        for line in f:
            p = line.rstrip("\n").split("\t")
            if len(p) == 3 and p[1] == {"it": "ita", "en": "eng", "es": "spa"}[a.lang]:
                words += [w for w in re.findall(r"[^\W\d_]+", p[2]) if all(c in e.KEYS for c in e.fold(w))]
    rnd.shuffle(words)
    words = words[: a.words]
    base = dict(e.KEYS)
    touch = Touch()
    right = {"plain": 0, "touch": 0}
    for i, w in enumerate(words):
        f = e.fold(w)
        e.KEYS = base
        taps = [(x + a.dx * e.KW, y + a.dy * e.KH) for x, y in e.taps_for(f, rnd, a.noise, 0)]
        for name, keys in (("plain", base), ("touch", touch.keys(base))):
            e.KEYS = keys
            e._scores.clear()
            r = e.decode(d, taps, 1)
            got = r[0] if r else None
            if isinstance(got, tuple): got = got[0]
            ok = got is not None and e.fold(got) == f
            right[name] += ok
            if name == "touch" and ok:
                e.KEYS = base
                touch.learn(f, taps)  # the app learns only words kept as written
    e.KEYS = base
    for k, v in right.items():
        print(f"{k:6} right {100 * v / len(words):.1f}%  ({len(words)} words, offset {a.dx},{a.dy})")


if __name__ == "__main__":
    main()
