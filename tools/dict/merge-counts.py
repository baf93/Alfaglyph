#!/usr/bin/env python3
"""
Adds up counts folders (words.tsv, pairs.tsv, triples.tsv from count.py or
count-tatoeba.py), each with a weight, into one folder for build.py: a small corpus of
everyday sentences can weigh like a bigger one.

    python3 tools/dict/merge-counts.py OUT ~/alfaglyph-data/it ~/alfaglyph-data/it-tatoeba:20
"""
import os
import sys
from collections import Counter


def main():
    out, sources = sys.argv[1], sys.argv[2:]
    os.makedirs(out, exist_ok=True)
    for name in ("words.tsv", "pairs.tsv", "triples.tsv"):
        total = Counter()
        for src in sources:
            path, _, weight = src.partition(":")
            weight = float(weight or 1)
            f = os.path.join(path, name)
            if not os.path.exists(f):
                continue
            with open(f, encoding="utf-8") as fh:
                for line in fh:
                    k, _, c = line.rstrip("\n").rpartition("\t")
                    total[k] += round(int(c) * weight)
        if not total:
            continue
        with open(os.path.join(out, name), "w", encoding="utf-8") as fh:
            for k, c in sorted(total.items(), key=lambda kv: -kv[1]):
                fh.write(f"{k}\t{c}\n")
        print(f"{name}: {len(total):,}", file=sys.stderr)


if __name__ == "__main__":
    main()
