#!/usr/bin/env python3
"""
Counts words, pairs and triples in Tatoeba's sentences for one language, in the same
format as count.py (words.tsv, pairs.tsv, triples.tsv), for build.py --extra: everyday
conversation, which Wikipedia lacks ("come stai", "ci vediamo").

Sentences with Tatoeba's stock characters (Tom, Mary, Sami...) are left out: there are
so many that they would make "Tom" one of the most common words. Sentences whose id ends
in 0 are left out too: sentences.py measures on those (--held-out).
Tatoeba: tatoeba.org, CC BY 2.0 FR (docs/fonti.md).

    python3 tools/dict/count-tatoeba.py --lang it \\
        --sentences ~/alfaglyph-data/tatoeba/ita_sentences.tsv.bz2 --out ~/alfaglyph-data/it-tatoeba
"""
import argparse
import bz2
import os
import sys
from collections import Counter

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import count  # noqa: E402


STOCK = {"Tom", "Mary", "John", "Alice", "Sami", "Layla", "Marie", "Jim", "Ken", "Bob", "Dan", "Linda",
         "Tom's", "Mary's", "Sami's", "Layla's"}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--lang", required=True)
    ap.add_argument("--sentences", required=True)
    ap.add_argument("--out", required=True)
    args = ap.parse_args()
    texts = []
    opener = bz2.open if args.sentences.endswith(".bz2") else open
    with opener(args.sentences, "rt", encoding="utf-8") as f:
        for line in f:
            parts = line.rstrip("\n").split("\t")
            if len(parts) < 3 or parts[0].endswith("0"):
                continue
            if any(t in STOCK for t in parts[2].replace("'", " ").replace(",", " ").replace(".", " ").split()):
                continue
            texts.append(parts[2])
    words, pairs, triples = count.count_batch((texts, args.lang))
    os.makedirs(args.out, exist_ok=True)
    count.write(os.path.join(args.out, "words.tsv"), words, 1)
    count.write(os.path.join(args.out, "pairs.tsv"), pairs, 1)
    count.write(os.path.join(args.out, "triples.tsv"), triples, 1)
    with open(os.path.join(args.out, "info.txt"), "w") as f:
        f.write(f"lang {args.lang}\nsource tatoeba\nsentences {len(texts)}\ntokens {sum(words.values())}\n")
    print(f"{args.lang}: {len(texts)} sentences, {sum(words.values()):,} words", file=sys.stderr)


if __name__ == "__main__":
    main()
