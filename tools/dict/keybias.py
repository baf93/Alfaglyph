#!/usr/bin/env python3
"""
Keys that grow where a letter is likely (KeyboardView.letterOdds): a tap near the border
of two keys goes to the one whose letter more often follows the letters typed so far in
the dictionary. Measures letters typed right, and words typed exactly as meant, for
dictionary words and for words it does not know (names), against the nearest key.

    keybias.py --dict it.dict --sentences ita_sentences.tsv.bz2 --band 1.0 --weight 0.5
"""
import argparse, bz2, math, random, re
import evaluate as e


def nearest(tap):
    cs = sorted((e.spatial(tap, ch), ch) for ch in e.KEYS)
    return cs[0], cs[1]


def odds(d, prefix):
    """ln P(next letter | folded prefix), from the best word below each child; None past the trie."""
    node = d.root
    for ch in prefix:
        node = next((c for k, _, c in d.node(node)[1] if k == ch), None)
        if node is None:
            return None
    kids = d.node(node)[1]
    if not kids:
        return None
    ws = {k: math.exp(b * e.NATS_PER_STEP) for k, b, _ in kids}
    t = sum(ws.values())
    return {k: math.log(v / t) for k, v in ws.items()}


def typed(d, f, taps, band, weight):
    out = ""
    for i, tap in enumerate(taps):
        (c1, a), (c2, b) = nearest(tap)
        pick = a
        if i > 0 and band > 0 and c2 - c1 < band:
            o = odds(d, out)
            if o is not None:
                pa, pb = o.get(a, -12.0), o.get(b, -12.0)
                if c2 - weight * pb < c1 - weight * pa:
                    pick = b
        out += pick
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dict", required=True)
    ap.add_argument("--sentences", required=True)
    ap.add_argument("--lang", default="it")
    ap.add_argument("--words", type=int, default=3000)
    ap.add_argument("--noise", type=float, default=0.3)
    ap.add_argument("--band", type=float, default=1.0, help="nats: how close to a border a tap must be")
    ap.add_argument("--weight", type=float, default=0.5, help="weight of ln P(letter)")
    ap.add_argument("--seed", type=int, default=1)
    a = ap.parse_args()
    d = e.Dict(a.dict)
    rnd = random.Random(a.seed)
    words = []
    with bz2.open(a.sentences, "rt") as f:
        for line in f:
            p = line.rstrip("\n").split("\t")
            if len(p) == 3 and p[1] == {"it": "ita", "en": "eng", "es": "spa"}[a.lang]:
                words += [e.fold(w) for w in re.findall(r"[^\W\d_]+", p[2])]
    words = [w for w in words if len(w) >= 2 and all(c in e.KEYS for c in w)]
    rnd.shuffle(words)
    words = words[: a.words]
    # Words it does not know: letters shuffled, so they look like names it never saw.
    odd = ["".join(rnd.sample(w, len(w))) for w in words if len(w) >= 4][: a.words // 3]
    for name, ws in (("dictionary words", words), ("unknown words", odd)):
        r = {"nearest": [0, 0, 0], "grown": [0, 0, 0]}
        for w in ws:
            taps = [(rnd.gauss(e.KEYS[ch][0], a.noise * e.KW), rnd.gauss(e.KEYS[ch][1], a.noise * e.KH)) for ch in w]
            for k, band in (("nearest", 0), ("grown", a.band)):
                t = typed(d, w, taps, band, a.weight)
                r[k][0] += sum(x == y for x, y in zip(t, w)); r[k][1] += len(w); r[k][2] += t == w
        for k, (ok, n, whole) in r.items():
            print(f"{name:17} {k:8} letters {100 * ok / n:.1f}%  words exact {100 * whole / len(ws):.1f}%  (band {a.band}, weight {a.weight})")


if __name__ == "__main__":
    main()
