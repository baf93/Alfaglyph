#!/usr/bin/env python3
"""
The swipe decoder on the Mac, to tune it before it goes in the app
(app/.../dict/SwipeDecoder.kt follows the same rules: change both together).

A gesture is the finger's path over the keys. For each word whose keys the path passes
near, in order (found by walking the dictionary's trie), the decoder builds the word's
ideal path through the key centres and compares the two, point by point, after
resampling both to the same number of points; the closer and the more common the word,
the better. The scheme is the one in the literature (SHARK2, Kristensson and Zhai, 2004).

Here gestures are simulated: the finger aims near each key (Gaussian noise), the path
between aims is smoothed like a real finger cutting corners, and points are sampled
along it.

    python3 tools/dict/swipe.py app/src/main/assets/dict/it.dict --words 400

Units are key widths across and key heights down (keys are 1 wide and 1.4 tall here).
"""
import argparse
import heapq
import math
import random
import sys
import time

sys.path.insert(0, __file__.rsplit("/", 1)[0])
import evaluate as e  # noqa: E402

KEYS = e.KEYS
KW, KH = e.KW, e.KH

# --- the decoder's constants (same names in SwipeDecoder.kt) ---
POINTS = 48          # both paths are resampled to this many points
NEAR = 1.3           # a letter may sit on a point at most this far from its key (key sizes)
NEAR_ENDS = 1.3      # the first and last letter: how close the start and end must be
LOCATION = 6.0       # weight of the mean squared distance between the two paths
PASS = 1.0           # weight of the letters' squared distances from the path, summed
NATS_PER_STEP = 0.025  # weight of one step of the dictionary's frequency (as for taps)
MAX_EXPANDED = 20000
CORNER = 70          # a turn sharper than this (degrees) must be at a letter
CORNER_SPAN = 3      # measured over this many points before and after


def dist2(p, c):
    dx = (p[0] - c[0]) / KW
    dy = (p[1] - c[1]) / KH
    return dx * dx + dy * dy


def resample(path, n):
    """n points evenly spaced along the path (a single point repeated if it has no length)."""
    if len(path) == 1:
        return [path[0]] * n
    seg = [math.dist(path[i], path[i + 1]) for i in range(len(path) - 1)]
    total = sum(seg)
    if total == 0:
        return [path[0]] * n
    out = []
    step = total / (n - 1)
    i, acc = 0, 0.0
    for k in range(n):
        target = k * step
        while i < len(seg) - 1 and acc + seg[i] < target:
            acc += seg[i]
            i += 1
        t = 0.0 if seg[i] == 0 else min(1.0, (target - acc) / seg[i])
        a, b = path[i], path[i + 1]
        out.append((a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t))
    return out


def dedupe(letters):
    out = []
    for ch in letters:
        if not out or out[-1] != ch:
            out.append(ch)
    return out


# Elision (Italian, French, Catalan): a swipe may write "l'amico" in one go, as "l'" + "amico".
ELISION_LANGS = {"it", "fr", "ca"}
ELISION_START = set("aeiouh")
ELISION = 0.3  # nats: a little less likely than a single word
ELISION_UNSEEN = 1.5  # more nats for a pair the next-word data does not have after the elided word
ELISION_CONTEXT = 0.2  # nats per nat of ln P(word | elided word) above -7, for the pairs it has


def decode(d, gesture, limit=3, elision=None):
    """
    Words for a gesture (a list of points), best first, with their scores (lower is better).

    Best-first walk of the trie. For a prefix, align[j] is the least cost of placing its
    letters on gesture points in order, the last one on point j (cost: squared distance
    from the point to the letter's key); the first letter sits on the first point, the
    word's last letter on the last point. A prefix's lower bound is its best alignment
    minus the frequency bonus of the most common word below it: the walk stops when no
    prefix can beat the words already found.

    elision, for Italian, French and Catalan: a function giving, for an elided word, the
    words that follow it and ln P of each ("c'" -> è, era...; the next-word data), or None
    for a word that only looks elided ("po'"): then a swipe may write "c'è" in one go. Pairs it does not have cost more: else an elided word before any word would make up
    pairs like "m'anni".
    """
    g = resample(gesture, POINTS)
    n = len(g)
    inf = float("inf")
    corner = corners(g)
    near = {ch: [dist2(p, c) for p in g] for ch, c in KEYS.items()}
    heap = []
    top = []  # (score, word)
    seen = {}
    tick = 0

    def push(node, folded, last, align, best_q, prefix=""):
        nonlocal tick
        lb = PASS * min(align) - best_q * NATS_PER_STEP
        tick += 1
        heapq.heappush(heap, (lb, tick, node, folded, last, align, prefix))

    def step(align, dd):
        """The alignment after one more letter, whose distances to the points are dd."""
        new = [inf] * n
        run = inf
        for j in range(1, n):
            # A sharp turn of the path is a letter: the next letter cannot skip past one.
            run = align[j - 1] if corner[j - 1] else min(run, align[j - 1])
            if run < inf and dd[j] <= NEAR * NEAR:
                new[j] = run + dd[j]
        return new

    words, kids = d.node(d.root)
    for ch, mx, child in kids:
        dd = near.get(ch)
        if dd is None or dd[0] > NEAR_ENDS * NEAR_ENDS:
            continue
        align = [inf] * n
        align[0] = dd[0]
        push(child, ch, ch, align, mx)
    expanded = 0
    global LAST_EXPANDED
    while heap and expanded < MAX_EXPANDED:
        lb, _, node, folded, last, align, prefix = heapq.heappop(heap)
        if len(top) >= limit and lb >= top[limit - 1][0]:
            break
        expanded += 1
        words, kids = d.node(node)
        if words and align[-1] < inf:
            s = LOCATION * location(g, folded) + PASS * align[-1] + (ELISION if prefix else 0.0)
            allowed = elision(prefix) if prefix else None
            for w, q in words:
                extra = 0.0
                if allowed is not None:
                    p = allowed.get(w.lower())
                    extra = ELISION_UNSEEN if p is None else -ELISION_CONTEXT * max(0.0, p + 7.0)
                w = prefix + w
                sc = s + extra - q * NATS_PER_STEP
                if seen.get(w, inf) > sc:
                    seen[w] = sc
                    top = sorted([t for t in top if t[1] != w] + [(sc, w)])[:max(limit, 8)]
        if elision and not prefix:
            # An elided word ("l'", "dell'") here: the path may go on with a word starting
            # with a vowel or h, from the top of the trie.
            for w, _ in words:
                if not w.endswith("'") or elision(w) is None:
                    continue
                _, top_kids = d.node(d.root)
                for ch, mx, child in top_kids:
                    if ch not in ELISION_START or ch not in near:
                        continue
                    new = align if ch == last else step(align, near[ch])
                    if min(new) < inf:
                        push(child, folded + ch, ch, new, mx, w)
        for ch, mx, child in kids:
            if ch == last:  # a double letter: same key, same place in the path
                push(child, folded + ch, ch, align, mx, prefix)
                continue
            dd = near.get(ch)
            if dd is None:
                continue
            new = step(align, dd)
            # The word's last letter must be near the end: kept only if it is, or as a step.
            if min(new) < inf:
                push(child, folded + ch, ch, new, mx, prefix)
    LAST_EXPANDED = expanded
    return [(w, sc) for sc, w in top[:limit]]


LAST_EXPANDED = 0


def shape(gesture, folded):
    """
    How far the gesture is from one given word (folded), as decode() scores it without the
    frequency; None if the path cannot spell it. For the words the user taught the keyboard,
    which the dictionary may not have.
    """
    g = resample(gesture, POINTS)
    n = len(g)
    inf = float("inf")
    corner = corners(g)
    if not folded or any(ch not in KEYS for ch in folded):
        return None
    dd = [dist2(p, KEYS[folded[0]]) for p in g]
    if dd[0] > NEAR_ENDS * NEAR_ENDS:
        return None
    align = [inf] * n
    align[0] = dd[0]
    last = folded[0]
    for ch in folded[1:]:
        if ch == last:
            continue
        dd = [dist2(p, KEYS[ch]) for p in g]
        new = [inf] * n
        run = inf
        for j in range(1, n):
            run = align[j - 1] if corner[j - 1] else min(run, align[j - 1])
            if run < inf and dd[j] <= NEAR * NEAR:
                new[j] = run + dd[j]
        align = new
        last = ch
        if min(align) == inf:
            return None
    if align[-1] == inf:
        return None
    return LOCATION * location(g, folded) + PASS * align[-1]


def corners(g):
    """
    The points where the path turns sharply (more than CORNER degrees over CORNER_SPAN
    points on each side): a finger turns there because a letter is there.
    """
    n = len(g)
    out = [False] * n
    k = CORNER_SPAN
    for i in range(k, n - k):
        ax, ay = (g[i][0] - g[i - k][0]) / KW, (g[i][1] - g[i - k][1]) / KH
        bx, by = (g[i + k][0] - g[i][0]) / KW, (g[i + k][1] - g[i][1]) / KH
        la, lb = math.hypot(ax, ay), math.hypot(bx, by)
        if la < 0.2 or lb < 0.2:
            continue
        cos = (ax * bx + ay * by) / (la * lb)
        if cos < math.cos(math.radians(CORNER)):
            out[i] = True
    # Only the sharpest point of each turn.
    sharp = [False] * n
    i = 0
    while i < n:
        if out[i]:
            j = i
            while j + 1 < n and out[j + 1]:
                j += 1
            def turn(m):
                ax, ay = g[m][0] - g[m - k][0], g[m][1] - g[m - k][1]
                bx, by = g[m + k][0] - g[m][0], g[m + k][1] - g[m][1]
                return (ax * bx + ay * by) / (math.hypot(ax, ay) * math.hypot(bx, by) + 1e-9)
            sharp[min(range(i, j + 1), key=turn)] = True
            i = j + 1
        else:
            i += 1
    return sharp


def location(g, folded):
    """Mean squared distance between the gesture and the word's ideal path, point by point."""
    t = resample([KEYS[ch] for ch in dedupe(folded)], len(g))
    return sum(dist2(a, b) for a, b in zip(g, t)) / len(g)


# --- simulated gestures ---

def smooth(path, sigma):
    """Gaussian smoothing along the path: corners are cut by about sigma points, ends kept."""
    if sigma <= 0 or len(path) < 3:
        return path
    r = int(3 * sigma)
    w = [math.exp(-0.5 * (k / sigma) ** 2) for k in range(-r, r + 1)]
    out = []
    for i in range(len(path)):
        sx = sy = sw = 0.0
        for k in range(-r, r + 1):
            j = min(len(path) - 1, max(0, i + k))
            sx += path[j][0] * w[k + r]; sy += path[j][1] * w[k + r]; sw += w[k + r]
        out.append((sx / sw, sy / sw))
    out[0], out[-1] = path[0], path[-1]
    return out


def simulate(folded, rnd, aim=0.25, cut=0.35):
    """
    A finger's path for the word: aims near each key (Gaussian, aim key sizes), straight
    lines between them with corners cut by about cut key sizes, points every 0.1 keys.
    """
    letters = dedupe(folded)
    shift = (rnd.gauss(0, 0.1) * KW, rnd.gauss(0, 0.1) * KH)
    aims = [(KEYS[ch][0] + shift[0] + rnd.gauss(0, aim) * KW, KEYS[ch][1] + shift[1] + rnd.gauss(0, aim) * KH)
            for ch in letters]
    length = sum(math.dist(a, b) for a, b in zip(aims, aims[1:]))
    pts = resample(aims, max(2, int(length / 0.1) + 2))
    pts = smooth(pts, cut / 0.1)
    return [(x + rnd.gauss(0, 0.02), y + rnd.gauss(0, 0.02)) for x, y in pts]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("dict")
    ap.add_argument("--words", type=int, default=400)
    ap.add_argument("--aim", type=float, default=0.25)
    ap.add_argument("--seed", type=int, default=1)
    args = ap.parse_args()
    d = e.Dict(args.dict)
    rnd = random.Random(args.seed)
    words = [(w, q) for w, q in d.all_words()
             if len(e.fold(w)) >= 2 and all(ch in KEYS for ch in e.fold(w))]
    weights = [math.exp(q * 0.065) for _, q in words]
    sample = [w for w, _ in rnd.choices(words, weights=weights, k=args.words)]
    first = top3 = 0
    misses = []
    slowest = 0.0
    expanded = []
    t0 = time.time()
    for w in sample:
        f = e.fold(w)
        s = time.time()
        got = decode(d, simulate(f, rnd, args.aim))
        slowest = max(slowest, time.time() - s)
        expanded.append(LAST_EXPANDED)
        folded = [e.fold(x) for x, _ in got]
        if folded and folded[0] == f:
            first += 1
        elif len(misses) < 15:
            misses.append((w, [x for x, _ in got]))
        top3 += f in folded
    n = len(sample)
    print(f"words {n}  aim {args.aim}")
    print(f"first {100 * first / n:.1f}%   top 3 {100 * top3 / n:.1f}%")
    print(f"python: {1000 * (time.time() - t0) / n:.0f} ms a word, slowest {1000 * slowest:.0f} ms;"
          f" trie nodes a word: mean {sum(expanded) / n:.0f}, max {max(expanded)}")
    for m in misses:
        print("  miss", m)


if __name__ == "__main__":
    main()
