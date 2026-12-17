#!/usr/bin/env python3
"""
Counts words and word pairs in a Wikipedia dump read from standard input, as it
arrives: nothing big is saved on disk.

    curl -s https://dumps.wikimedia.org/itwiki/latest/itwiki-latest-pages-articles.xml.bz2 \
      | bzcat | python3 tools/dict/count.py --lang it --out ~/alfaglyph-data/it

Writes <out>/words.tsv (word, count) and <out>/pairs.tsv (first, second, count),
most frequent first. "<s>" stands for the start of a sentence.

Only articles (namespace 0) are read; redirects, templates, tables, references
and links to files are left out. The counts come from Wikipedia text, so they are
under CC BY-SA 4.0 like the text (see docs/fonti.md).

Runs on the Mac only, with Python 3 and nothing else.
"""
import argparse
import html
import multiprocessing as mp
import threading
import os
import re
import unicodedata
import sys
import time
from collections import Counter

# ---------------------------------------------------------------- wiki text

TEMPLATE = re.compile(r"\{\{[^{}]*\}\}")
TABLE = re.compile(r"\{\|[\s\S]*?\|\}")
REF = re.compile(r"<ref[^>/]*/>|<ref[^>]*>[\s\S]*?</ref>", re.I)
COMMENT = re.compile(r"<!--[\s\S]*?-->")
DROP_TAGS = re.compile(r"<(math|code|pre|syntaxhighlight|source|gallery|timeline|score|chem|hiero|imagemap)\b[^>]*>[\s\S]*?</\1>", re.I)
TAG = re.compile(r"<[^>]+>")
# Links to a namespace (files, categories, other languages) in any language: "[[File:…]]",
# "[[பகுப்பு:…]]", "[[en:…]]". The prefix is one word (two for Vietnamese); a title with a
# colon after a space ("[[Star Wars: Episode IV]]") is an article and stays.
FILE_LINK = re.compile(r"\[\[(?:[^\[\]|:\s]+|th\u1ec3 lo\u1ea1i|t\u1eadp tin):[^\[\]]*(?:\[\[[^\[\]]*\]\][^\[\]]*)*\]\]", re.I)
LINK = re.compile(r"\[\[(?:[^\[\]|]*\|)?([^\[\]]*)\]\]")
EXTERNAL = re.compile(r"\[(?:https?|ftp)://[^\s\]]+\s*([^\]]*)\]")
URL = re.compile(r"https?://\S+")
QUOTES = re.compile(r"'{2,}")
HEADING = re.compile(r"^=+.*?=+\s*$", re.M)
LINE_START = re.compile(r"^[*#:;|!].*$", re.M)  # lists, indents, table rows: often not prose



def _marks():
    """
    A character class of every combining mark (Unicode categories Mn, Mc, Me), plus the
    zero-width joiners: Python's \\w leaves them out, and without them words in Indic
    scripts, Arabic with vowel marks or Hebrew with points fall apart ("हिन्दी": ह, न, द).
    """
    ranges = []
    start = prev = None
    for cp in range(0x300, 0x20000):
        if unicodedata.category(chr(cp)).startswith("M") or cp in (0x200C, 0x200D):
            if start is None:
                start = cp
            elif cp != prev + 1:
                ranges.append((start, prev))
                start = cp
            prev = cp
    if start is not None:
        ranges.append((start, prev))
    return "".join(re.escape(chr(a)) + ("-" + re.escape(chr(b)) if b > a else "") for a, b in ranges)


MARKS = _marks()
LETTER = r"(?:[^\W\d_]|[" + MARKS + "])"
WORD = re.compile(LETTER + r"+(?:['’]" + LETTER + r"+)*['’]?", re.U)
# Full stops of other scripts too: Devanagari and Bengali danda, Arabic question mark,
# Armenian full stop, Burmese section mark, CJK full stop.
SENTENCE_END = re.compile(r"[.!?…।॥؟։။。！？]+[\s\"»”)]*|\n\s*\n")


def clean(text):
    text = html.unescape(text)
    text = COMMENT.sub(" ", text)
    text = REF.sub(" ", text)
    text = DROP_TAGS.sub(" ", text)
    for _ in range(6):  # templates nest
        new = TEMPLATE.sub(" ", text)
        if new == text:
            break
        text = new
    text = TABLE.sub(" ", text)
    text = FILE_LINK.sub(" ", text)
    text = LINK.sub(r"\1", text)
    text = EXTERNAL.sub(r"\1", text)
    text = URL.sub(" ", text)
    text = TAG.sub(" ", text)
    text = QUOTES.sub("", text)
    text = HEADING.sub("\n\n", text)
    text = LINE_START.sub("\n\n", text)
    return text


def tokens(sentence, lang):
    out = []
    for m in WORD.finditer(sentence):
        w = m.group(0).replace("’", "'")
        if lang in ("it", "fr", "ca") and "'" in w[:-1]:
            # Elision: "l'amico" is "l'" + "amico"; the keyboard suggests them apart.
            head, tail = w.split("'", 1)
            out.append(head + "'")
            if tail:
                out.append(tail)
        else:
            out.append(w)
    return out


def count_batch(args):
    texts, lang = args
    words = Counter()
    pairs = Counter()
    triples = Counter()
    for raw in texts:
        for sentence in SENTENCE_END.split(clean(raw)):
            toks = tokens(sentence, lang)
            if len(toks) < 2:
                continue
            words.update(toks)
            prev2, prev = None, "<s>"
            for t in toks:
                pairs[prev + "\t" + t] += 1
                if prev2 is not None:
                    triples[prev2 + "\t" + prev + "\t" + t] += 1
                prev2, prev = prev, t
    return words, pairs, triples


# ---------------------------------------------------------------- dump reading

def articles(stream):
    """Yields the wiki text of each article (namespace 0, not a redirect)."""
    ns = None
    redirect = False
    buf = None
    for line in stream:
        if buf is not None:
            end = line.find("</text>")
            if end >= 0:
                buf.append(line[:end])
                if ns == "0" and not redirect:
                    yield "".join(buf)
                buf = None
            else:
                buf.append(line)
            continue
        s = line.lstrip()
        if s.startswith("<ns>"):
            ns = s[4:s.find("</ns>")]
        elif s.startswith("<redirect"):
            redirect = True
        elif s.startswith("<page>"):
            ns, redirect = None, False
        elif s.startswith("<text"):
            start = s.find(">") + 1
            if s.endswith("/>\n") or s.endswith("/>"):
                continue
            end = s.find("</text>", start)
            if end >= 0:
                if ns == "0" and not redirect:
                    yield s[start:end]
            else:
                buf = [s[start:]]


def batches(stream, lang, size):
    batch, chars = [], 0
    for text in articles(stream):
        batch.append(text)
        chars += len(text)
        if chars >= size:
            yield batch, lang
            batch, chars = [], 0
    if batch:
        yield batch, lang


# ---------------------------------------------------------------- main

def prune(counter, limit):
    """Keeps memory bounded: drops the rarest entries until under the limit."""
    floor = 1
    while len(counter) > limit:
        for k in [k for k, c in counter.items() if c <= floor]:
            del counter[k]
        floor += 1
    return floor - 1


def write(path, counter, min_count, split_pairs=False):
    tmp = path + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        for k, c in sorted(counter.items(), key=lambda kv: -kv[1]):
            if c < min_count:
                break
            f.write(f"{k}\t{c}\n")
    os.replace(tmp, path)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--lang", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--workers", type=int, default=max(1, (os.cpu_count() or 2) - 2))
    ap.add_argument("--max-words", type=int, default=3_000_000)
    ap.add_argument("--max-pairs", type=int, default=5_000_000)
    ap.add_argument("--max-triples", type=int, default=4_000_000)
    ap.add_argument("--batch-chars", type=int, default=4_000_000)
    ap.add_argument("--max-tokens", type=int, default=600_000_000,
                    help="stop after this many words: more text barely changes the counts")
    args = ap.parse_args()
    os.makedirs(args.out, exist_ok=True)

    stream = open(sys.stdin.fileno(), "r", encoding="utf-8", errors="replace", buffering=1 << 20)
    words, pairs, triples = Counter(), Counter(), Counter()
    dropped_words = dropped_pairs = dropped_triples = 0
    start = time.time()
    n = 0
    # The pool would read the whole dump into memory if counting is slower than reading
    # (it was: 35 GB for Hebrew). A few batches per worker at a time keep it small, and the
    # download waits.
    room = threading.Semaphore(args.workers * 3)

    def paced(gen):
        for batch in gen:
            room.acquire()
            yield batch

    with mp.Pool(args.workers) as pool:
        for w, p, t3 in pool.imap_unordered(count_batch, paced(batches(stream, args.lang, args.batch_chars)), chunksize=1):
            room.release()
            words.update(w)
            pairs.update(p)
            triples.update(t3)
            n += 1
            if len(triples) > args.max_triples * 1.5:
                dropped_triples = max(dropped_triples, prune(triples, args.max_triples))
            if len(pairs) > args.max_pairs * 1.5:
                dropped_pairs = max(dropped_pairs, prune(pairs, args.max_pairs))
            if len(words) > args.max_words * 1.5:
                dropped_words = max(dropped_words, prune(words, args.max_words))
            if n % 50 == 0:
                total = sum(words.values())
                print(f"{time.time() - start:7.0f}s  batches {n}  tokens {total:,}  words {len(words):,}  pairs {len(pairs):,}",
                      file=sys.stderr, flush=True)
            if n % 500 == 0:  # partial results, in case the stream breaks
                write(os.path.join(args.out, "words.tsv"), words, 2)
            if n % 10 == 0 and sum(words.values()) >= args.max_tokens:
                room.release(args.workers * 3)  # let the feeding thread end
                pool.terminate()
                break
    write(os.path.join(args.out, "words.tsv"), words, 2)
    write(os.path.join(args.out, "pairs.tsv"), pairs, 3)
    write(os.path.join(args.out, "triples.tsv"), triples, 3)
    with open(os.path.join(args.out, "info.txt"), "w") as f:
        f.write(f"lang {args.lang}\nbatches {n}\ntokens {sum(words.values())}\n"
                f"pruned words up to count {dropped_words}\npruned pairs up to count {dropped_pairs}\n"
                f"pruned triples up to count {dropped_triples}\n"
                f"seconds {time.time() - start:.0f}\n")
    print("done", file=sys.stderr)


if __name__ == "__main__":
    main()
