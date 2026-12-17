#!/usr/bin/env python3
"""
Builds the keyboard's dictionary for one language from the counts made by count.py:

    python3 tools/dict/build.py --lang it --counts ~/alfaglyph-data/it \
        --out app/dictionaries/it.dict

The file is a trie (a tree of prefixes) read by app/.../dict/Dictionary.kt. It is
keyed by the "folded" word: lower case, without accents and apostrophes, so that
"perche" leads to "perché" and "dont" to "don't". Format, all numbers big-endian:

    header   "AGD1"  u16 version (1)  u8 len + language (ASCII)
             u32 root offset  u32 word count
    pool     the words as written: u8 length + UTF-8 bytes, one after the other
    nodes    children before their parent, the root last. A node is:
               u8 number of words ending here; for each: u8 frequency, u24 pool offset
               u8 number of children; for each: u16 character (UTF-16 unit),
                  u8 highest frequency below it, u32 node offset

Frequencies are 1-255 on a log scale. Runs on the Mac only (Python 3, nothing else).
"""
import argparse
import os
import math
import struct
import sys
import unicodedata
from collections import defaultdict

# Words of one letter that exist; the others are noise from initials and lists.
SINGLE = {
    "it": {"a", "e", "è", "i", "o", "d"},
    "en": {"a", "I"},
}

# Words that end in an apostrophe are kept only when they are real elisions ("l'amico",
# "un po'"); others come from words in quotes ('li', città').
ELISIONS = {
    "it": set("l d c s m t v n un dell all dall nell sull coll quest quell anch com dov senz tutt mezz po bell sant buon nessun qualcun ciascun grand quand ch gl"
              .split()),
    "fr": set("l d j m t s c n qu jusqu lorsqu puisqu quoiqu presqu quelqu".split()),
    "ca": set("l d m t s n".split()),
}


def fold(word):
    """Must match Dictionary.fold in the app: marks are accents except in the scripts of
    India and South-East Asia (U+0900 to U+109F), where they are vowels with keys of their own."""
    s = unicodedata.normalize("NFD", word)
    s = "".join(c for c in s if c not in "'’"
                and not (unicodedata.category(c) == "Mn" and not "\u0900" <= c <= "\u109f"))
    return s.lower()


# The script of each language not written in Latin letters (the prefix of the Unicode
# character names). A word with a letter of another script is not a word of the language.
# Names of HTML entities and table attributes that Wikipedia text leaves behind ("&nbsp;",
# "colspan=2"): not words in any language. Real words that are also markup ("small",
# "style") stay.
MARKUP = {"nbsp", "ndash", "mdash", "thinsp", "emsp", "ensp", "hellip", "zwj", "zwnj", "shy",
          "lrm", "rlm", "amp", "quot", "px", "colspan", "rowspan", "cellpadding", "cellspacing",
          "bgcolor", "valign", "nowrap", "wikitable", "br"}

SCRIPT = {
    "ru": "CYRILLIC", "uk": "CYRILLIC", "bg": "CYRILLIC", "mk": "CYRILLIC", "sr": "CYRILLIC",
    "el": "GREEK", "ka": "GEORGIAN", "hy": "ARMENIAN", "he": "HEBREW", "ar": "ARABIC", "fa": "ARABIC",
    "ko": "HANGUL", "hi": "DEVANAGARI", "mr": "DEVANAGARI", "ne": "DEVANAGARI", "bn": "BENGALI",
    "as": "BENGALI", "pa": "GURMUKHI", "gu": "GUJARATI", "or": "ORIYA", "ta": "TAMIL", "te": "TELUGU",
    "kn": "KANNADA", "ml": "MALAYALAM",
}


def in_script(word, script):
    for c in word:
        # Apostrophes belong to Latin and Cyrillic words ("l'amico", Ukrainian "м'ясо");
        # elsewhere they are noise.
        if c == "'" and script in ("LATIN", "CYRILLIC"):
            continue
        if not (c.isalpha() or unicodedata.category(c) in ("Mn", "Mc")) \
                or not unicodedata.name(c, "").startswith(script):
            return False
    return True


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--lang", required=True)
    ap.add_argument("--counts", required=True, help="folder with words.tsv and pairs.tsv")
    ap.add_argument("--out", required=True)
    ap.add_argument("--max-words", type=int, default=200_000)
    ap.add_argument("--min-count", type=int, default=5)
    ap.add_argument("--next-per-word", type=int, default=NEXT_PER_WORD, help="words kept after each word")
    ap.add_argument("--spell", help="a Hunspell .dic (with its .aff): lower-case words it lacks are slips "
                    "or rarer; see spelling.py")
    ap.add_argument("--unlisted", type=float, default=UNLISTED, help="with --spell: count factor of words the list lacks")
    args = ap.parse_args()
    lang = args.lang
    script = SCRIPT.get(lang, "LATIN")

    # How often each word opens a sentence: there it has a capital it may not really have.
    initial = defaultdict(int)
    try:
        with open(f"{args.counts}/pairs.tsv", encoding="utf-8") as f:
            for line in f:
                if line.startswith("<s>\t"):
                    _, w, c = line.rstrip("\n").split("\t")
                    initial[w] += int(c)
    except FileNotFoundError:
        pass

    groups = defaultdict(dict)  # lower case -> {form: count}
    with open(f"{args.counts}/words.tsv", encoding="utf-8") as f:
        for line in f:
            w, c = line.rstrip("\n").split("\t")
            c = int(c)
            if c < args.min_count:
                break
            if len(w) > 24 or not in_script(w, script) or w in MARKUP:
                continue
            if w.endswith("'") and lang not in ("it", "fr", "ca"):
                continue
            if w.startswith("'"):
                continue
            groups[w.lower()][w] = c

    # Languages without a SINGLE list keep the one-letter words written in lower case that
    # are as common as a frequent word (a fiftieth of the most frequent): "i", "u", "v", "в".
    most = max((sum(forms.values()) for forms in groups.values()), default=1)
    single = SINGLE.get(lang) or {low for low, forms in groups.items()
                                  if len(low) == 1 and forms.get(low, 0) >= most / 50}
    entries = []
    for low, forms in groups.items():
        total = sum(forms.values())
        # The form people really write: the most frequent once sentence starts are discounted.
        form = max(forms, key=lambda f: (forms[f] - initial.get(f, 0), f == low))
        # Titles capitalise common words ("Ciao", a song): a word written in lower case at
        # least a fifth as often is a common word, and capitals come from the sentence.
        if form != low and forms.get(low, 0) >= 0.2 * forms[form]:
            form = low
        if low.endswith("'") and low[:-1] not in ELISIONS.get(lang, set()):
            continue
        # Single letters are mostly noise, except real words and elided articles (l', d', s').
        if len(low.replace("'", "")) == 1 and not low.endswith("'") and form not in single and low not in single:
            continue
        if len(form) > 1 and form.isupper() and total < 200:
            continue  # rare acronyms
        entries.append((total, form))
    if args.spell:
        entries = spell_check(entries, args.spell, args.unlisted)
    entries.sort(reverse=True)
    entries = entries[: args.max_words]
    top = entries[0][0]
    print(f"{lang}: {len(entries)} words, most frequent {entries[0][1]!r} ({top}), "
          f"least {entries[-1][1]!r} ({entries[-1][0]})", file=sys.stderr)

    def quant(c):
        return max(1, min(255, 1 + round(254 * math.log(c) / math.log(top))))

    # Trie on the folded word, by UTF-16 units like the app.
    root = {}
    for total, form in entries:
        key = fold(form).encode("utf-16-be")
        node = root
        for i in range(0, len(key), 2):
            node = node.setdefault(struct.unpack(">H", key[i:i + 2])[0], {})
        node.setdefault(None, []).append((quant(total), form))

    pool = bytearray()
    pool_at = {}

    def intern(form):
        if form not in pool_at:
            b = form.encode("utf-8")
            pool_at[form] = len(pool)
            pool.extend(bytes([len(b)]) + b)
        return pool_at[form]

    for _, form in entries:
        intern(form)

    nodes = bytearray()

    def emit(node):
        """Writes the children, then the node; returns (offset, highest frequency below)."""
        kids = []
        best = 0
        for ch in sorted(k for k in node if k is not None):
            off, mx = emit(node[ch])
            kids.append((ch, mx, off))
            best = max(best, mx)
        words = sorted(node.get(None, []), reverse=True)[:255]
        for q, _ in words:
            best = max(best, q)
        if len(kids) > 255:
            kids = sorted(kids, key=lambda k: -k[1])[:255]
        out = bytearray([len(words)])
        for q, form in words:
            p = pool_at[form]
            out += bytes([q]) + p.to_bytes(3, "big")
        out.append(len(kids))
        for ch, mx, off in kids:
            out += struct.pack(">HBI", ch, mx, off)
        at = len(nodes)
        nodes.extend(out)
        return at, best

    sys.setrecursionlimit(10000)
    root_off, _ = emit(root)

    lang_b = lang.encode("ascii")
    header_len = 4 + 2 + 1 + len(lang_b) + 4 + 4
    pool_start = header_len
    nodes_start = pool_start + len(pool)

    # Node offsets were relative to the node area: make them absolute.
    fixed = bytearray(nodes)
    i = 0
    while i < len(fixed):
        nw = fixed[i]; i += 1 + 4 * nw
        nk = fixed[i]; i += 1
        for _ in range(nk):
            off = struct.unpack(">I", fixed[i + 3:i + 7])[0]
            fixed[i + 3:i + 7] = struct.pack(">I", off + nodes_start)
            i += 7
    # Pool offsets in word entries: relative to the pool, made absolute too.
    i = 0
    while i < len(fixed):
        nw = fixed[i]; i += 1
        for _ in range(nw):
            p = int.from_bytes(fixed[i + 1:i + 4], "big") + pool_start
            fixed[i + 1:i + 4] = p.to_bytes(3, "big")
            i += 4
        nk = fixed[i]; i += 1 + 7 * nk

    with open(args.out, "wb") as f:
        f.write(b"AGD1" + struct.pack(">HB", 1, len(lang_b)) + lang_b)
        f.write(struct.pack(">II", root_off + nodes_start, len(entries)))
        f.write(pool)
        f.write(fixed)
    print(f"{args.out}: {nodes_start + len(fixed):,} bytes", file=sys.stderr)

    write_next(args, {low_of(form): form for _, form in entries})


UNLISTED = 0.25
SLIP_SHARE = 0.5


def spell_check(entries, dic, unlisted):
    """
    With a spelling list: a lower-case word it lacks goes when a word with the same letters
    but other accents or apostrophes is in it and at least twice as common ("perchè" next
    to "perché", "qual'è" next to "quale"); else it stays, its count times unlisted (slang, loanwords and
    slips alike, so not out). Names (capitals) and elided words ("dell'") are left alone.
    """
    import spelling
    listed = spelling.forms(dic, keep={f.lower() for _, f in entries})
    by_fold = defaultdict(int)  # folded letters -> count of the most common listed word with them
    for total, form in entries:
        if form.lower() in listed:
            by_fold[fold(form)] = max(by_fold[fold(form)], total)
    out, dropped, lowered = [], [], 0
    for total, form in entries:
        low = form.lower()
        if form != low or low in listed or low.endswith("'") or not any(c.isalpha() for c in low):
            out.append((total, form))
            continue
        # A slip is much rarer than the word it misspells; a real variant ("café" next to
        # "cafe", Argentine "tenés") is not.
        if total < SLIP_SHARE * by_fold.get(fold(form), 0):
            dropped.append((total, form))
            continue
        out.append((max(1, int(total * unlisted)), form))
        lowered += 1
    dropped.sort(reverse=True)
    print(f"spelling: {len(listed):,} words listed; {len(dropped):,} slips dropped "
          f"({', '.join(f for _, f in dropped[:12])}...), {lowered:,} unlisted lowered", file=sys.stderr)
    return out


def low_of(form):
    return form.lower()


NEXT_PER_WORD = 16   # words kept after each word
NEXT_MIN_PREV = 300  # a word needs this many pairs to have predictions
NEXT_PER_PAIR = 8    # words kept after each pair of words
NEXT_MIN_PAIR = 200  # a pair of words needs this many triples to have predictions
NEXT_SCALE = 25      # q = 255 + ln(P) * NEXT_SCALE


def write_next(args, form_of):
    """
    Writes <out>.next: for each frequent word (and "<s>", the start of a sentence) the words
    that most often follow it, with how likely each is: P(next | word). With triples.tsv,
    also for frequent pairs of words, keyed "first second" (lower case, one space; "<s> il"
    after a sentence start): P(next | first second). The app looks up the pair first.

    Format "AGN1", big-endian: u32 count, then count u32 offsets (absolute) to entries
    sorted by the UTF-8 bytes of their word; an entry is u8 length + UTF-8 word (lower
    case), u8 n, then n times u8 q + u8 length + UTF-8 next word, most likely first.
    q = 255 + ln(P) * 25 (so P = exp((q - 255) / 25)), at least 1.
    """
    path = f"{args.counts}/pairs.tsv"
    if not os.path.exists(path):
        return
    follow = defaultdict(lambda: defaultdict(int))
    totals = defaultdict(int)
    with open(path, encoding="utf-8") as f:
        for line in f:
            a, b, c = line.rstrip("\n").split("\t")
            a = a if a == "<s>" else a.lower()
            if a != "<s>" and a not in form_of:
                continue
            c = int(c)
            totals[a] += c
            nb = form_of.get(b.lower())
            if nb is not None:
                follow[a][nb] += c
    pair_follow = defaultdict(lambda: defaultdict(int))
    pair_totals = defaultdict(int)
    tpath = f"{args.counts}/triples.tsv"
    if os.path.exists(tpath):
        with open(tpath, encoding="utf-8") as f:
            for line in f:
                a, b, w, c = line.rstrip("\n").split("\t")
                a = a if a == "<s>" else a.lower()
                b = b.lower()
                if (a != "<s>" and a not in form_of) or b not in form_of:
                    continue
                c = int(c)
                key = a + " " + b
                pair_totals[key] += c
                nb = form_of.get(w.lower())
                if nb is not None:
                    pair_follow[key][nb] += c
    table = []
    pairs_kept = 0
    for key, nexts in pair_follow.items():
        total = pair_totals[key]
        if total < NEXT_MIN_PAIR:
            continue
        items = []
        for w, c in sorted(nexts.items(), key=lambda kv: -kv[1])[:NEXT_PER_PAIR]:
            q = round(255 + math.log(c / total) * NEXT_SCALE)
            if q >= 1:
                items.append((min(255, q), w))
        if items and len(key.encode("utf-8")) < 256:
            table.append((key.encode("utf-8"), items))
            pairs_kept += 1
    for a, nexts in follow.items():
        if totals[a] < NEXT_MIN_PREV:
            continue
        best = sorted(nexts.items(), key=lambda kv: -kv[1])[:args.next_per_word]
        items = []
        for w, c in best:
            q = round(255 + math.log(c / totals[a]) * NEXT_SCALE)
            if q >= 1:
                items.append((min(255, q), w))
        if items:
            table.append((a.encode("utf-8"), items))
    table.sort()
    body = bytearray()
    offsets = []
    start = 4 + 4 + 4 * len(table)
    for key, items in table:
        offsets.append(start + len(body))
        body += bytes([len(key)]) + key + bytes([len(items)])
        for q, w in items:
            wb = w.encode("utf-8")
            body += bytes([q, len(wb)]) + wb
    out = os.path.splitext(args.out)[0] + ".next"
    with open(out, "wb") as f:
        f.write(b"AGN1" + struct.pack(">I", len(table)))
        f.write(b"".join(struct.pack(">I", o) for o in offsets))
        f.write(body)
    print(f"{out}: {len(table) - pairs_kept} words and {pairs_kept} pairs with predictions, {start + len(body):,} bytes", file=sys.stderr)


if __name__ == "__main__":
    main()
