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

With --plain, the files are plain text, one sentence a line (Common Voice's sentences,
CC0), and --held-out leaves out the ones that are also among Tatoeba's sentences kept for
measuring: some were copied from there.

    python3 tools/dict/count-tatoeba.py --lang it --plain --out ~/alfaglyph-data/it-cv \\
        --held-out ~/alfaglyph-data/tatoeba/ita_sentences.tsv.bz2 \\
        --sentences ~/alfaglyph-data/commonvoice/it/*.txt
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
    ap.add_argument("--sentences", required=True, nargs="+")
    ap.add_argument("--out", required=True)
    ap.add_argument("--plain", action="store_true", help="plain text, one sentence a line")
    ap.add_argument("--held-out", help="Tatoeba's file: leave out its sentences kept for measuring")
    args = ap.parse_args()
    held_out = set()
    if args.held_out:
        for parts in tatoeba(args.held_out):
            if parts[0].endswith("0"):
                held_out.add(parts[2].strip().lower())
    texts = []
    for path in args.sentences:
        rows = ([None, None, line.rstrip("\n")] for line in open(path, encoding="utf-8")) if args.plain \
            else tatoeba(path)
        for parts in rows:
            if parts[0] is not None and parts[0].endswith("0"):
                continue
            if not parts[2].strip() or parts[2].strip().lower() in held_out:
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
        f.write(f"lang {args.lang}\nsource {'plain' if args.plain else 'tatoeba'}\nsentences {len(texts)}\ntokens {sum(words.values())}\n")
    print(f"{args.lang}: {len(texts)} sentences, {sum(words.values()):,} words", file=sys.stderr)


def tatoeba(path):
    """Tatoeba's rows: id, language, sentence."""
    opener = bz2.open if path.endswith(".bz2") else open
    with opener(path, "rt", encoding="utf-8") as f:
        for line in f:
            parts = line.rstrip("\n").split("\t")
            if len(parts) >= 3:
                yield parts


if __name__ == "__main__":
    main()
