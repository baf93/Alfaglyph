#!/usr/bin/env python3
"""
Measures the keyboard on real sentences, word after word, with the word before as
context, as the app does (AlfaglyphIme.kt): what the strip predicts before a word is
started, how many taps the strip saves, how many words come out right when typed with
imprecise taps and slips (strip, then autocorrect), and how many come out right when
swiped.

Sentences come from Tatoeba (tatoeba.org, CC BY 2.0 FR), only to measure: they do not
go in the app. One sentence per line in "id<TAB>lang<TAB>text" (Tatoeba's export).

    python3 tools/dict/sentences.py --dict app/dictionaries/it.dict \\
        --sentences ~/alfaglyph-data/tatoeba/ita_sentences.tsv.bz2 --count 500

Constants mirror the app's: change both together.
"""
import argparse
import bz2
import heapq
import math
import os
import random
import struct
import sys

sys.path.insert(0, __file__.rsplit("/", 1)[0])
import count as counting  # noqa: E402
import evaluate as e  # noqa: E402
import swipe as sw  # noqa: E402

# AlfaglyphIme.kt
COMPLETION = 0.5
CONTEXT = 1.0
CONTEXT_FLOOR = 7.0
BACKOFF = 2.0       # Scores.BACKOFF: words after the last word, when the pair is known
SL_KNOWN, SL_SCALE, SL_MAX, SL_WORDS = 1.5, 0.5, 2.5, 8  # SentenceLanguage
SL_PRIOR = 0.0     # evidence the first writing language starts with
SL_HISTORY = 0.5   # weight of the words of the sentence before (SentenceLanguage.HISTORY)
SL_TYPED = 1       # the word as typed loses its language's penalty too, at least frequency 1 (AlfaglyphIme.correction); 0: as before
PRUDENT = 1.0
PRUDENT_AHEAD = 0.0
COMMON_WORD = 180
PRUDENT_REAL = 2.0
PRUDENT_COMMON = 3.5
CORRECTION_CONTEXT = 0.5  # weight of the words before when correcting
MODEL_CORRECTION_CONTEXT = 0.75  # the same two with the neural model (--lm)
MODEL_PRUDENT_REAL = 1.5
DECODED = 10
LONG = 1.0          # PRUDENT_LONG
LONG_AHEAD = 1.0    # PRUDENT_LONG_AHEAD


class Next:
    """The .next file: words that follow a word (or a pair "a b"), with ln P."""

    def __init__(self, path):
        self.b = open(path, "rb").read()
        assert self.b[:4] == b"AGN1"
        self.n = struct.unpack(">I", self.b[4:8])[0]
        self.cache = {}

    def _key(self, i):
        at = struct.unpack(">I", self.b[8 + 4 * i:12 + 4 * i])[0]
        ln = self.b[at]
        return self.b[at + 1:at + 1 + ln], at

    def after(self, word):
        if word in self.cache:
            return self.cache[word]
        key = word.encode()
        lo, hi = 0, self.n - 1
        out = []
        while lo <= hi:
            mid = (lo + hi) // 2
            k, at = self._key(mid)
            if k < key:
                lo = mid + 1
            elif k > key:
                hi = mid - 1
            else:
                p = at + 1 + self.b[at]
                n = self.b[p]; p += 1
                for _ in range(n):
                    q, ln = self.b[p], self.b[p + 1]
                    out.append((self.b[p + 2:p + 2 + ln].decode(), (q - 255) / 25))
                    p += 2 + ln
                break
        self.cache[word] = out
        return out


def complete(d, prefix, limit):
    """The most common words starting with the folded prefix: (word, frequency)."""
    node = d.root
    for ch in prefix:
        _, kids = d.node(node)
        nxt = [off for c, _, off in kids if c == ch]
        if not nxt:
            return []
        node = nxt[0]
    heap = [(-255, 0, node, None)]
    tick = 1
    out = []
    while heap and len(out) < limit:
        q, _, at, word = heapq.heappop(heap)
        if word is not None:
            out.append((word, -q))
            continue
        words, kids = d.node(at)
        for w, fq in words:
            heapq.heappush(heap, (-fq, tick, None, w)); tick += 1
        for _, mx, off in kids:
            heapq.heappush(heap, (-mx, tick, off, None)); tick += 1
    return out


# A learned word the dictionary lacks counts, for swipe, like a word of this frequency step.
LEARNED_Q = 120


class Learned:
    """UserModel.kt: the words the user writes and the word after each word."""
    KNOWN = 3
    WORD_NATS = 0.8
    CAP = 3.0
    SMOOTHING = 2

    def __init__(self):
        self.words = {}   # folded -> {form: count}
        self.pairs = {}   # previous -> {next: count}

    def learn(self, word, prev):
        forms = self.words.setdefault(e.fold(word), {})
        forms[word] = forms.get(word, 0) + 1
        if prev is not None:
            nxt = self.pairs.setdefault(prev, {})
            nxt[word.lower()] = nxt.get(word.lower(), 0) + 1

    def count(self, word):
        return sum(c for f, c in self.words.get(e.fold(word), {}).items() if f.lower() == word.lower())

    def bonus(self, word):
        c = self.count(word)
        return -self.WORD_NATS * min(math.log(1 + c), self.CAP) if c > 0 else 0.0

    def known(self, word):
        return self.count(word) >= self.KNOWN

    def entries(self):
        for f, forms in self.words.items():
            c = sum(forms.values())
            if c >= self.KNOWN:
                yield max(forms, key=forms.get), f, c

    def after(self, prev):
        nxt = self.pairs.get(prev, {})
        total = sum(nxt.values()) + self.SMOOTHING
        return {w: math.log(c / total) for w, c in nxt.items()}


class Model:
    """What the app knows: the dictionary, the next words, and what it learned."""

    def __init__(self, dict_path, next_path, learn=False, lm=None):
        self.d = e.Dict(dict_path)
        self.next = Next(next_path)
        self.user = Learned() if learn else None
        # The neural model (neural.py; needs PyTorch) and the words of the sentence before.
        self.lm = None
        if lm:
            import neural
            self.lm = neural.Lm(lm)
        self.words_before = []
        self.sentence = []
        # Other writing languages (--also): (language, dictionary, next words), and the
        # penalty of each language for the sentence so far (SentenceLanguage), "" the main one.
        self.others = []
        self.pen = {}
        self._rows = (None, None)

    def penalties(self, words, lang, history=(), primary=""):
        """As SentenceLanguage.penalties, on the last words of the sentence (as written)."""
        self.pen = {}
        if not self.others or (not words and not SL_PRIOR and not (SL_HISTORY and history)):
            return

        def split(words):
            ws = []
            for w in words:
                w = w.strip("'’")
                cut = max(w.rfind("'"), w.rfind("’"))
                ws += [w, w[cut + 1:]] if cut > 0 else [w]
            return [w for w in ws if w]
        ws = split(words)[-SL_WORDS:]
        hs = split(history)[-SL_WORDS:] if SL_HISTORY else []
        evidence = {}
        for name, d in [("", self.d)] + [(l, d) for l, d, _ in self.others]:
            def ev_of(ws):
                ev = 0.0
                for w in ws:
                    q = max((q for f, q in variants(d, e.fold(w)) if f.lower() == w.lower()), default=0)
                    if q > 0:
                        ev += SL_KNOWN + q * e.NATS_PER_STEP
                return ev
            evidence[name] = ev_of(ws) + SL_HISTORY * ev_of(hs) + (SL_PRIOR if name == primary else 0.0)
        best = max(evidence.values())
        self.pen = {k: min(SL_MAX, (best - v) * SL_SCALE) for k, v in evidence.items()}

    def model_next(self):
        """The neural model's 30 likeliest next words with ln P, as LanguageModel.next."""
        import torch
        # The rows of the whole sentence at once: each depends only on the words before it.
        sentence, rows = self._rows
        if sentence is not self.sentence:
            with torch.no_grad():
                rows = self.lm.log_probs(self.lm.ids(self.sentence))
            self._rows = (self.sentence, rows)
        top = rows[len(self.words_before)].topk(33)
        return [(self.lm.words[j], v) for j, v in zip(top.indices.tolist(), top.values.tolist()) if j > 2][:30]

    def context(self, prev2, prev):
        """ln P(word | context) for likely next words: the pair before if known, else the word."""
        out = {}
        if prev2 is not None and prev is not None:
            for w, p in self.next.after(prev2 + " " + prev):
                out[w] = p
        if prev is not None:
            backoff = BACKOFF if out else 0.0
            for w, p in self.next.after(prev):
                out.setdefault(w, p - backoff)
            if self.lm is not None:
                # As AlfaglyphIme.context: P = MIX P(model) + (1 - MIX) P(table).
                import neural
                guessed = dict(self.model_next())
                out = {w: math.log(neural.MIX * (math.exp(guessed[w]) if w in guessed else 0.0)
                                   + (1 - neural.MIX) * (math.exp(out[w]) if w in out else 0.0))
                       for w in set(out) | set(guessed)}
            if self.others:
                main = self.pen.get("", 0.0)
                out = {w: p - main for w, p in out.items()}
                for lang, _, nxt in self.others:
                    pen = self.pen.get(lang, 0.0)
                    pair = nxt.after(prev2 + " " + prev) if prev2 is not None else []
                    table = dict(pair)
                    for w, p in nxt.after(prev):
                        table.setdefault(w, p - (BACKOFF if pair else 0.0))
                    for w, p in table.items():
                        if out.get(w, -1e9) < p - pen:
                            out[w] = p - pen
            if self.user:
                for w, p in self.user.after(prev).items():
                    if out.get(w, -1e9) < p:
                        out[w] = p
        return out

    def bonus(self, w):
        return self.user.bonus(w) if self.user else 0.0

    def elision(self, elided):
        """
        For swipe (swipe.decode): the words the next-word data has after an elided word, with
        ln P; None if it is not really an elision, like "po'" (most words after it do not
        start with a vowel or h). As AlfaglyphIme.elisionNext().
        """
        cache = self.__dict__.setdefault("_elision", {})
        if elided not in cache:
            after = self.next.after(elided.lower())
            vowel = sum(1 for w, _ in after[:10] if e.fold(w)[:1] in sw.ELISION_START)
            cache[elided] = {w.lower(): p for w, p in after} if after and vowel * 2 > min(10, len(after)) else None
        return cache[elided]

    def learned_candidates(self, taps, typed):
        """Learned words that fit the taps letter for letter."""
        if not self.user or len(typed) < 2 or len(taps) != len(typed):
            return []
        own = e.literal_cost(taps, typed)
        out = []
        for form, f, _ in self.user.entries():
            if len(f) == len(typed) and all(ch in e.KEYS for ch in f):
                cost = e.literal_cost(taps, f)
                if cost - own <= 4.0:
                    out.append((form, cost))
        return out


def bonus(ctx, w):
    p = ctx.get(w)
    if p is None:
        p = ctx.get(w.lower())
    return CONTEXT * max(0.0, p + CONTEXT_FLOOR) if p is not None else 0.0


def strip(m, ctx, typed_letters, taps):
    """The three words the strip shows after typing these letters (folded) with these taps."""
    found = {}

    def offer(w, s):
        k = w.lower()
        s -= bonus(ctx, w)
        s += m.bonus(w)
        if found.get(k, (None, 1e9))[1] > s:
            found[k] = (w, s)

    typed_cost = e.literal_cost(taps, typed_letters) if taps else 0.0
    for w, q in complete(m.d, typed_letters, 6):
        longer = len(e.fold(w)) > len(typed_letters)
        offer(w, typed_cost - q * e.NATS_PER_STEP + (COMPLETION if longer else 0.0))
    if taps and len(typed_letters) >= 2:
        for w, s in e.decode_scored(m.d, taps, 6):
            offer(w, s + m.pen.get("", 0.0))
    for lang, d, _ in m.others:
        pen = m.pen.get(lang, 0.0)
        for w, q in complete(d, typed_letters, 6):
            offer(w, typed_cost - q * e.NATS_PER_STEP + (COMPLETION if len(e.fold(w)) > len(typed_letters) else 0.0) + pen)
        if taps and len(typed_letters) >= 2:
            for w, sc in e.decode_scored(d, taps, 6):
                offer(w, sc + pen)
    if m.user:
        for form, f, c in m.user.entries():
            if f.startswith(typed_letters):
                offer(form, typed_cost + (COMPLETION if len(f) > len(typed_letters) else 0.0))
        for w, s in m.learned_candidates(taps, typed_letters):
            offer(w, s)
    return [w for w, _ in sorted(found.values(), key=lambda x: x[1])]


def correction(m, ctx, typed, taps):
    """What the space writes for the letters typed (folded), as AlfaglyphIme.correction()."""
    weight = MODEL_CORRECTION_CONTEXT if m.lm is not None else CORRECTION_CONTEXT
    # How common the word as typed is, each language's frequency less its penalty for this
    # sentence: an English word in an Italian sentence counts as a rare one (SL_TYPED).
    def pen_steps(lang):
        return m.pen.get(lang, 0.0) / e.NATS_PER_STEP if SL_TYPED else 0.0
    fs = [frequency(m.d, typed) - (pen_steps("") if frequency(m.d, typed) else 0)] + \
         [frequency(d, typed) - (pen_steps(l) if frequency(d, typed) else 0) for l, d, _ in m.others]
    freq = max(fs)
    if SL_TYPED and freq <= 0 and any(f != 0 for f in fs):
        freq = 1 if SL_TYPED == 1 else 0
    if freq == 0 and m.user and m.user.known(typed):  # the user's own word, no dictionary has it
        return typed
    if not typed:
        return typed
    cands = [(w, sc + m.pen.get("", 0.0)) for w, sc in e.decode_scored(m.d, taps, DECODED)] + m.learned_candidates(taps, typed)
    for lang, d, _ in m.others:
        cands += [(w, sc + m.pen.get(lang, 0.0)) for w, sc in e.decode_scored(d, taps, DECODED)]
    cands = sorted(((w, sc + m.bonus(w)) for w, sc in cands), key=lambda c: c[1])
    if not cands:
        return typed

    def r(c):
        return c[1] - weight * bonus(ctx, c[0])
    ranked = sorted(cands, key=r)
    if freq > 0:  # a real word: only for one far more likely here
        other = next((c for c in ranked if e.fold(c[0]) != typed), None)
        own = e.literal_cost(taps, typed) - freq * e.NATS_PER_STEP + m.bonus(typed) - weight * bonus(ctx, typed)
        ahead = PRUDENT_COMMON if freq >= COMMON_WORD else (MODEL_PRUDENT_REAL if m.lm is not None else PRUDENT_REAL)
        if other and r(other) + ahead <= own:
            return e.fold(other[0])
        return typed
    best = ranked[0]
    gap = (r(ranked[1]) if len(ranked) > 1 else 1e9) - r(best)
    margin = best[1] - e.literal_cost(taps, typed)
    if (margin <= PRUDENT and gap >= PRUDENT_AHEAD) or (margin - LONG * max(0, len(typed) - 4) <= PRUDENT and gap >= LONG_AHEAD):
        return e.fold(best[0])
    return typed


ACCENT_STEPS = 45    # before (--accent-old): an accented form had to be this many steps more common
ACCENT_MARGIN = 1.0  # AlfaglyphIme: now, with the words before, this many nats more likely (tried 0.6-2.4)


def variants(d, f):
    """The dictionary's forms of the folded letters f ("e": e, è, E...), with their frequency steps."""
    node = d.root
    for ch in f:
        _, kids = d.node(node)
        nxt = [off for c, _, off in kids if c == ch]
        if not nxt:
            return []
        node = nxt[0]
    return d.node(node)[0]


def accent(m, ctx, letters, old=False):
    """
    The form the space writes for these letters (folded, as typed without accents), as
    AlfaglyphIme.correction(): an accented form ("è", "perché") when it is far more likely
    than the letters as typed, by its frequency and (unless old) the words before.
    """
    vs = variants(m.d, letters)
    as_typed = max((q for w, q in vs if w.lower() == letters), default=0)
    others = [(w, q) for w, q in vs if w.lower() != letters and w[:1].islower()]
    if not others:
        return letters
    if old:
        w, q = max(others, key=lambda x: x[1])
        return w if q >= as_typed + ACCENT_STEPS else letters

    def score(w, q):
        return q * e.NATS_PER_STEP + bonus(ctx, w)
    w, q = max(others, key=lambda x: score(*x))
    own = score(letters, as_typed) if as_typed > 0 else float("-inf")
    return w if score(w, q) >= own + ACCENT_MARGIN else letters


ELISION_MIN_Q = 100  # "lamico" -> "l'amico" only when the word after the apostrophe is this common
JOINED_MAX_Q = 80    # ...and the letters as typed are no word, or one this rare
PRONOUNS = {"t'", "m'", "s'", "c'", "v'", "n'", "j'"}  # Elision.PRONOUNS
JOINED_AHEAD = 50    # ...and the word after the apostrophe this many steps more common
ELISION_GAP = 2.0    # nats: "un altra" -> "un'altra", "qual'è" -> "qual è" only this far ahead


def best_form(d, f):
    """The most common lower-case form of folded letters f, with its step; (None, 0) if none."""
    vs = [(w, q) for w, q in variants(d, f) if w[:1].islower() or not w[:1].isalpha()]
    return max(vs, key=lambda x: x[1]) if vs else (None, 0)


def joined(m, word):
    """
    "lamico" -> "l'amico": letters typed without the apostrophe of an elision, when they are
    no word themselves. As AlfaglyphIme.joinedElision(). None if nothing fits.
    """
    # Letters that are a word only as a rare slip or name ("luomo", "Dellacqua") count as none.
    own = max((q for w, q in variants(m.d, word) if w[:1].islower()), default=0)
    if own >= JOINED_MAX_Q or len(word) < 3:
        return None
    best = None
    for k in range(1, min(6, len(word) - 1)):
        head, tail = word[:k], word[k:]
        if tail[0] not in sw.ELISION_START:
            continue
        el = next((w for w, _ in variants(m.d, head) if w.endswith("'") and w[:1].islower()), None)
        if el is None or m.elision(el) is None:
            continue
        form, q = best_form(m.d, tail)
        if form is None or q < ELISION_MIN_Q or q < own + JOINED_AHEAD:
            continue
        p = m.elision(el).get(form.lower())
        if p is None and el.lower() in PRONOUNS:  # pronouns: only pairs the texts have ("t'el" is no Italian)
            continue
        score = q * e.NATS_PER_STEP + (CONTEXT * max(0.0, p + CONTEXT_FLOOR) if p is not None else 0.0)
        if best is None or score > best[0]:
            best = (score, el + form)
    return best[1] if best else None


def spaced(m, prev, word):
    """
    "un altra" -> "un'altra" and "qual'è" -> "qual è": the pair the texts have far more
    often wins. prev and word as typed; returns the new text for "prev word" (or for word,
    when it holds the apostrophe), or None. As AlfaglyphIme.spacedElision().
    """
    if "'" in word[1:-1]:
        head, tail = word.split("'", 1)
        if not variants(m.d, e.fold(head)) or not tail:
            return None
        lp = dict(m.next.after(head.lower())).get(tail.lower())
        le = dict(m.next.after(head.lower() + "'")).get(tail.lower())
        if lp is not None and (le is None or lp > le + ELISION_GAP):
            return head + " " + tail
        return None
    if prev is None or not word or e.fold(word)[:1] not in sw.ELISION_START:
        return None
    el = prev + "'"
    if not any(w == el.lower() for w, _ in variants(m.d, e.fold(prev))):
        return None
    if m.elision(el.lower()) is None:
        return None
    le = m.elision(el.lower()).get(word.lower())
    lp = dict(m.next.after(prev.lower())).get(word.lower())
    if le is not None and (lp is None or le > lp + ELISION_GAP):
        return el + word
    return None


def frequency(d, f):
    node = d.root
    for ch in f:
        _, kids = d.node(node)
        nxt = [off for c, _, off in kids if c == ch]
        if not nxt:
            return 0
        node = nxt[0]
    words = d.node(node)[0]
    return max((q for _, q in words), default=0)


def sentences(path, count, seed, held_out=True):
    """Sentences to measure on: those count-tatoeba.py left out (id ending in 0)."""
    opener = bz2.open if path.endswith(".bz2") else open
    with opener(path, "rt", encoding="utf-8") as f:
        lines = [p[-1] for p in (line.rstrip("\n").split("\t") for line in f) if not held_out or p[0].endswith("0")]
    rnd = random.Random(seed)
    rnd.shuffle(lines)
    return lines[:count]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dict", required=True)
    ap.add_argument("--next")
    ap.add_argument("--second-first", action="store_true", help="with --also: that language is first in the user's list")
    ap.add_argument("--also", action="append", default=[], help="another writing language (its .dict and .next in app/dictionaries), as the app with two")
    ap.add_argument("--lm", help="the neural model (.lm, neural.py) mixed in, as the app does; needs PyTorch")
    ap.add_argument("--sentences", required=True)
    ap.add_argument("--lang", default="it")
    ap.add_argument("--count", type=int, default=500)
    ap.add_argument("--noise", type=float, default=0.3)
    ap.add_argument("--errors", type=float, default=0.15)
    ap.add_argument("--hard", action="store_true", help="harder slips (evaluate.py --hard): neighbouring keys, several per word")
    ap.add_argument("--edits-at", default="5,8", help="taps from which 2 and 3 slips are allowed")
    ap.add_argument("--max-cost", type=float, default=16.0)
    ap.add_argument("--long", type=float, default=1.0, help="autocorrect margin added per letter beyond 4")
    ap.add_argument("--prudent", type=float, default=1.0)
    ap.add_argument("--ahead", type=float, default=0.0)
    ap.add_argument("--long-ahead", type=float, default=1.0, help="how far ahead of the second the long-word fix must be")
    ap.add_argument("--swipe", action="store_true", help="also measure swipe (slow)")
    ap.add_argument("--seed", type=int, default=1)
    ap.add_argument("--show", action="store_true", help="examples of the words the space gets wrong")
    ap.add_argument("--learn", action="store_true", help="learn from each sentence, as the app does")
    ap.add_argument("--accent-old", action="store_true", help="accents by frequency alone, as before")
    ap.add_argument("--no-elision", action="store_true", help="swipe elided words apart, as before")
    ap.add_argument("--learned-swipe", action="store_true", help="with --learn: learned words are swipe candidates too")
    args = ap.parse_args()
    e.HARD = args.hard
    e.EDITS_AT = tuple(int(x) for x in args.edits_at.split(','))
    e.MAX_COST = args.max_cost
    global LONG, LONG_AHEAD, PRUDENT, PRUDENT_AHEAD
    PRUDENT = args.prudent
    PRUDENT_AHEAD = args.ahead
    LONG = args.long
    LONG_AHEAD = args.long_ahead
    m = Model(args.dict, args.next or args.dict.rsplit(".", 1)[0] + ".next", args.learn, args.lm)
    base = os.path.dirname(args.dict)
    for lang in args.also:
        m.others.append((lang, e.Dict(f"{base}/{lang}.dict"), Next(f"{base}/{lang}.next")))
    rnd = random.Random(args.seed)
    n = exact_right = predicted = typed_right = strip_right = swiped_right = swiped_n = elided_n = elided_right = 0
    taps_used = taps_full = 0
    by_slips = {}
    kinds = {"spoiled": 0, "missed": 0, "wrong": 0}
    examples = {k: [] for k in kinds}
    history, last_words = [], []
    for sentence in sentences(args.sentences, args.count, args.seed):
        words = counting.tokens(sentence, args.lang)
        history, last_words = last_words, words  # the sentence before: as in a message being written
        # What a swipe writes at each word: an elided word and the next together ("l'amico"),
        # as the app's decoder offers them; None for a word already swiped with the one before.
        elide = args.lang in sw.ELISION_LANGS and not args.no_elision
        targets = []
        for i, w in enumerate(words):
            if targets and targets[-1] is not None and targets[-1] != words[i - 1]:
                targets.append(None)
            elif elide and w.endswith("'") and i + 1 < len(words) and e.fold(words[i + 1])[:1] in sw.ELISION_START:
                targets.append(w + words[i + 1])
            else:
                targets.append(w)
        prev2, prev = None, "<s>"
        for wi, w in enumerate(words):
            f = e.fold(w)
            if not f or any(ch not in e.KEYS for ch in f):
                prev2, prev = prev, w.lower()
                continue
            n += 1
            m.sentence, m.words_before = words, words[:wi]
            m.penalties(words[:wi], args.lang, history, "" if not args.second_first else args.also[0])
            ctx = m.context(prev2, prev)
            # Before a letter: the predictions.
            preds = [x for x, _ in sorted(ctx.items(), key=lambda kv: -kv[1])][:3]
            hit = f in [e.fold(x) for x in preds]
            predicted += hit
            # Taps saved: the first point where the strip shows the word (exact taps).
            used = len(f) + 1
            if hit:
                used = 1
            else:
                for i in range(1, len(f)):
                    exact = [e.KEYS[ch] for ch in f[:i]]
                    if f in [e.fold(x) for x in strip(m, ctx, f[:i], exact)[:3]]:
                        used = i + 1
                        break
            taps_used += used
            taps_full += len(f) + 1
            # Typed whole with imprecise taps and slips: strip, then what the space writes.
            taps = e.taps_for(f, rnd, args.noise, args.errors)
            letters = e.typed_of(taps)
            if f in [e.fold(x) for x in strip(m, ctx, letters, taps)[:3]]:
                strip_right += 1
            fixed = correction(m, ctx, letters, taps)
            if fixed == f:
                typed_right += 1
            elif letters == f:
                kinds["spoiled"] += 1
                if len(examples["spoiled"]) < 40: examples["spoiled"].append(f"{prev} {letters}->{fixed}")
            elif fixed == letters:
                kinds["missed"] += 1
                if len(examples["missed"]) < 40: examples["missed"].append(f"{prev} {letters} (want {f})")
            else:
                kinds["wrong"] += 1
                if len(examples["wrong"]) < 40: examples["wrong"].append(f"{prev} {letters}->{fixed} (want {f})")
            k = min(e.LAST_SLIPS, 3)
            by_slips.setdefault(k, [0, 0, 0])
            by_slips[k][0] += 1
            by_slips[k][1] += fixed == f
            by_slips[k][2] += f in [e.fold(x) for x in strip(m, ctx, letters, taps)[:3]]
            # Written exactly, accents and apostrophes included.
            exact_right += accent(m, ctx, fixed, args.accent_old).lower() == w.lower().replace("’", "'")
            target = targets[wi]
            tf = e.fold(target) if target else ""
            if args.swipe and len(tf) >= 2 and all(ch in e.KEYS for ch in tf):
                swiped_n += 1
                gesture = sw.simulate(tf, rnd)
                got = sw.decode(m.d, gesture, 6, elision=m.elision if elide else None)
                if m.user and args.learned_swipe:
                    # Learned words the dictionary may lack (AlfaglyphIme.swipeInner).
                    have = {x for x, _ in got}
                    for form, fl, _ in m.user.entries():
                        if form in have or fl[0] != tf[0] or fl[-1] != tf[-1]:
                            continue
                        sh = sw.shape(gesture, fl)
                        if sh is not None:
                            got.append((form, sh - LEARNED_Q * sw.NATS_PER_STEP))
                ranked = sorted(got, key=lambda c: c[1] - bonus(ctx, c[0]) + m.bonus(c[0]))
                ok = bool(ranked) and e.fold(ranked[0][0]) == tf
                swiped_right += ok
                if "'" in target[:-1]:
                    elided_n += 1
                    elided_right += ok
            if m.user:
                m.user.learn(w, prev)
            prev2, prev = prev, w.lower()
    print(f"words {n}")
    print(f"predicted before typing (in the 3)  {100 * predicted / n:5.1f}%")
    print(f"taps saved by the strip             {100 * (1 - taps_used / taps_full):5.1f}%")
    print(f"typed with errors: word in strip    {100 * strip_right / n:5.1f}%")
    print(f"typed with errors: right after space{100 * typed_right / n:5.1f}%")
    print(f"typed with errors: written exactly  {100 * exact_right / n:5.1f}%  (accents, apostrophes)")
    for k in sorted(by_slips):
        t, r, st = by_slips[k]
        print(f"  {k}{'+' if k == 3 else ' '} slips: {t:5} words, right after space {100 * r / t:5.1f}%, in strip {100 * st / t:5.1f}%")
    print("failures:", kinds)
    if args.show:
        for k, v in examples.items():
            print(k + ":", "; ".join(v))
    if args.swipe:
        print(f"swiped: right                       {100 * swiped_right / max(1, swiped_n):5.1f}%  ({swiped_n} swipes)")
        if elided_n:
            print(f"swiped: elided pairs right          {100 * elided_right / elided_n:5.1f}%  ({elided_n})")


if __name__ == "__main__":
    main()
