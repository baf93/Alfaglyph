#!/usr/bin/env python3
"""
Phrases in the strip (AlfaglyphIme.phrase()): after a word, when the next words are very
likely together ("ci vediamo" -> "domani"), one tap writes them all. How often the phrase
offered is right, and how many words it writes, at several thresholds.

    phrases.py --dict it.dict --next it.next --sentences ita_sentences.tsv.bz2
"""
import argparse, math, re
import sentences as se

WORD = re.compile(r"[^\W\d_]+(?:['’][^\W\d_]+)*['’]?")


def phrase(m, prev2, prev, threshold, longest=3):
    """The likeliest run of 2..longest words after (prev2, prev), if P >= threshold; else None."""
    words, lp = [], 0.0
    a, b = prev2, prev
    while len(words) < longest:
        ctx = m.context(a, b)
        if not ctx:
            break
        w, p = max(ctx.items(), key=lambda kv: kv[1])
        if lp + p < math.log(threshold):
            break
        words.append(w); lp += p
        a, b = b, w
    return words if len(words) >= 2 else None


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dict", required=True)
    ap.add_argument("--next", required=True)
    ap.add_argument("--sentences", required=True)
    ap.add_argument("--count", type=int, default=2000)
    a = ap.parse_args()
    m = se.Model(a.dict, a.next)
    sents = [WORD.findall(s.lower()) for s in se.sentences(a.sentences, a.count, 1)]
    total = sum(len(s) for s in sents)
    for th in (0.05, 0.1, 0.2, 0.3):
        shown = right = saved = 0
        for s in sents:
            for i in range(len(s) - 1):
                prev2 = s[i - 1] if i > 0 else "<s>"
                ph = phrase(m, prev2, s[i], th)
                if not ph:
                    continue
                shown += 1
                k = len(ph)
                if s[i + 1:i + 1 + k] == ph:
                    right += 1; saved += k - 1  # words beyond the one the strip offers anyway
        print(f"threshold {th}: offered after {100 * shown / total:.1f}% of words, right {100 * right / max(1, shown):.1f}%, "
              f"extra words written {100 * saved / total:.2f}% of all")


if __name__ == "__main__":
    main()
