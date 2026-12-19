#!/usr/bin/env python3
"""
A small neural language model of our own for the next word: trained on the Mac, run by
the app with hand-written code (app/.../dict/LanguageModel.kt), no library on the phone.

    train    learns from sentences (Tatoeba but the held-out ones, Common Voice):
             python neural.py train --lang it --out ~/alfaglyph-data/it.pt
    export   writes the app's file, weights in one byte each:
             python neural.py export --model it.pt --dict app/dictionaries/it.dict --out app/dictionaries/it.lm
    measure  reads the .lm back with the same arithmetic as the app and measures the next
             word among the three predicted on Tatoeba's held-out sentences, alone and
             mixed with the next-word table as the app mixes them:
             python neural.py measure --lm app/dictionaries/it.lm --lang it

Needs PyTorch (on the Mac only: `uv venv` + `uv pip install torch`, outside the repository).

The model: words (lower case) as vectors of E numbers, an LSTM of H cells reading the
sentence from its start, then a layer back to E numbers whose product with each word's
vector (the same vectors as at the input) gives the word's score. 30,000 words, E 128,
H 256: about 4.3 million numbers, one byte each.

Format "AGL1", big-endian:
    "AGL1"  u16 version (1)  u8 len + language (ASCII)  u32 V  u16 E  u16 H
    V words: u8 len + UTF-8, as the dictionary writes them; 0 "<pad>", 1 "<s>", 2 "<unk>"
    matrices emb (V x E), w_ih (4H x E), w_hh (4H x H), proj (E x H); each:
        u32 rows, u32 cols, rows f32 scales, rows x cols i8 (value = i8 * scale of its row)
    vectors b (4H: input and hidden biases added), proj_b (E), out_b (V); each: u32 n, n f32
The gates are in PyTorch's order: input, forget, cell, output.
"""
import argparse
import bz2
import os
import random
import struct
import sys
import time
from collections import Counter

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import count as counting  # noqa: E402
import evaluate as e  # noqa: E402
import sentences as S  # noqa: E402

DATA = os.path.expanduser("~/Projects/alfaglyph-data")
TATOEBA = {"it": "ita", "en": "eng"}
STOCK = {"Tom", "Mary", "John", "Alice", "Sami", "Layla", "Marie", "Jim", "Ken", "Bob", "Dan", "Linda"}
MAX_WORDS = 40      # words of a sentence learned from
BATCH_TOKENS = 3000  # per batch: the scores are BATCH_TOKENS x V numbers, in memory at once
MIX = 0.5           # weight of the model against the next-word table (LanguageModel.MIX)


def torch_model(V, E, H):
    import torch
    import torch.nn as nn

    class LM(nn.Module):
        def __init__(s):
            super().__init__()
            s.emb = nn.Embedding(V, E)
            s.rnn = nn.LSTM(E, H, batch_first=True)
            s.proj = nn.Linear(H, E)
            s.bias = nn.Parameter(torch.zeros(V))

        def forward(s, x, state=None):
            h, state = s.rnn(s.emb(x), state)
            return s.proj(h) @ s.emb.weight.T + s.bias, state
    return LM()


def tatoeba_file(lang):
    return f"{DATA}/tatoeba/{TATOEBA[lang]}_sentences.tsv.bz2"


def training_sentences(lang):
    """Tatoeba but the held-out sentences (id ending in 0), and Common Voice but those equal to them."""
    held = set(s.strip().lower() for s in S.sentences(tatoeba_file(lang), 10 ** 9, 1))
    out = []
    with bz2.open(tatoeba_file(lang), "rt", encoding="utf-8") as f:
        for line in f:
            p = line.rstrip("\n").split("\t")
            if len(p) >= 3 and not p[0].endswith("0"):
                out.append(p[2])
    cv = f"{DATA}/commonvoice/{lang}"
    for name in sorted(os.listdir(cv)) if os.path.isdir(cv) else []:
        for line in open(os.path.join(cv, name), encoding="utf-8"):
            if line.strip() and line.strip().lower() not in held:
                out.append(line.strip())
    return [s for s in out if not any(t in STOCK for t in counting.tokens(s, lang))]


def train(args):
    import torch
    import torch.nn as nn
    toks = [[w.lower() for w in counting.tokens(s, args.lang)] for s in training_sentences(args.lang)]
    freq = Counter(w for t in toks for w in t)
    itos = ["<pad>", "<s>", "<unk>"] + [w for w, _ in freq.most_common(args.vocab)]
    stoi = {w: i for i, w in enumerate(itos)}
    V = len(itos)
    data = sorted(([1] + [stoi.get(w, 2) for w in t])[:MAX_WORDS] for t in toks if t)
    data.sort(key=len)
    print(f"{args.lang}: {len(data)} sentences, {sum(map(len, toks)):,} words, {V} in the vocabulary", flush=True)
    dev = "mps" if torch.backends.mps.is_available() else "cpu"
    m = torch_model(V, args.emb, args.hidden).to(dev)
    print(f"{sum(p.numel() for p in m.parameters()):,} numbers", flush=True)
    opt = torch.optim.Adam(m.parameters(), lr=2e-3)
    batches, cur = [], []
    for s in data:
        if cur and (len(cur) + 1) * len(s) > BATCH_TOKENS:
            batches.append(cur)
            cur = []
        cur.append(s)
    batches.append(cur)
    for ep in range(args.epochs):
        random.Random(ep).shuffle(batches)
        t0, total = time.time(), 0.0
        for b in batches:
            L = max(map(len, b))
            x = torch.tensor([s + [0] * (L - len(s)) for s in b], device=dev)
            logits, _ = m(x[:, :-1])
            loss = nn.functional.cross_entropy(logits.reshape(-1, V), x[:, 1:].reshape(-1), ignore_index=0)
            opt.zero_grad()
            loss.backward()
            nn.utils.clip_grad_norm_(m.parameters(), 1.0)
            opt.step()
            total += loss.item()
        for g in opt.param_groups:
            g["lr"] *= 0.7
        print(f"epoch {ep + 1}: loss {total / len(batches):.3f} ({time.time() - t0:.0f} s)", flush=True)
        torch.save({"model": m.state_dict(), "itos": itos, "lang": args.lang,
                    "emb": args.emb, "hidden": args.hidden}, args.out)


def quantize(t):
    """Rows of int8 with a scale each."""
    import torch
    scale = t.abs().amax(dim=1).clamp(min=1e-8) / 127.0
    q = torch.round(t / scale[:, None]).clamp(-127, 127).to(torch.int8)
    return scale.float(), q


def export(args):
    import torch
    ck = torch.load(args.model, map_location="cpu")
    sd, itos = ck["model"], ck["itos"]
    E, H = ck["emb"], ck["hidden"]
    # Each word as the dictionary writes it ("roma" -> "Roma"): its most frequent form.
    forms = {}
    for form, q in e.Dict(args.dict).all_words():
        k = form.lower()
        if k not in forms or forms[k][0] < q:
            forms[k] = (q, form)
    words = [w if i < 3 else forms.get(w, (0, w))[1] for i, w in enumerate(itos)]
    lang = ck["lang"].encode("ascii")
    out = bytearray(b"AGL1" + struct.pack(">HB", 1, len(lang)) + lang + struct.pack(">IHH", len(words), E, H))
    for w in words:
        b = w.encode("utf-8")[:255]
        out += bytes([len(b)]) + b
    for name in ("emb.weight", "rnn.weight_ih_l0", "rnn.weight_hh_l0", "proj.weight"):
        scale, q = quantize(sd[name].float())
        out += struct.pack(">II", *q.shape)
        out += struct.pack(f">{len(scale)}f", *scale.tolist())
        out += bytes(q.flatten().view(torch.uint8).tolist())
    for v in (sd["rnn.bias_ih_l0"] + sd["rnn.bias_hh_l0"], sd["proj.bias"], sd["bias"]):
        v = v.float().tolist()
        out += struct.pack(">I", len(v)) + struct.pack(f">{len(v)}f", *v)
    with open(args.out, "wb") as f:
        f.write(out)
    print(f"{args.out}: {len(words)} words, {len(out):,} bytes", file=sys.stderr)


class Lm:
    """The .lm file, read back as the app reads it (the weights as their bytes say)."""

    def __init__(self, path):
        import torch
        b = open(path, "rb").read()
        assert b[:4] == b"AGL1", path
        n = b[6]
        self.lang = b[7:7 + n].decode()
        p = 7 + n
        V, E, H = struct.unpack(">IHH", b[p:p + 8])
        p += 8
        self.words = []
        for _ in range(V):
            ln = b[p]
            self.words.append(b[p + 1:p + 1 + ln].decode("utf-8"))
            p += 1 + ln
        mats = []
        for _ in range(4):
            rows, cols = struct.unpack(">II", b[p:p + 8])
            p += 8
            scale = torch.tensor(struct.unpack(f">{rows}f", b[p:p + 4 * rows]))
            p += 4 * rows
            q = torch.frombuffer(bytearray(b[p:p + rows * cols]), dtype=torch.int8).reshape(rows, cols)
            p += rows * cols
            mats.append(q.float() * scale[:, None])
        vecs = []
        for _ in range(3):
            k = struct.unpack(">I", b[p:p + 4])[0]
            vecs.append(torch.tensor(struct.unpack(f">{k}f", b[p + 4:p + 4 + 4 * k])))
            p += 4 + 4 * k
        self.emb, self.w_ih, self.w_hh, self.proj = mats
        self.b, self.proj_b, self.out_b = vecs
        self.H = H
        self.index = {}
        for i, w in enumerate(self.words):
            self.index.setdefault(w.lower(), i)

    def ids(self, words):
        return [1] + [self.index.get(w.lower(), 2) for w in words]

    def log_probs(self, ids):
        """ln P(next word) after each prefix of ids: one row per id."""
        import torch
        h = torch.zeros(self.H)
        c = torch.zeros(self.H)
        rows = []
        for i in ids:
            g = self.w_ih @ self.emb[i] + self.w_hh @ h + self.b
            ig, fg, cg, og = g.split(self.H)
            c = torch.sigmoid(fg) * c + torch.sigmoid(ig) * torch.tanh(cg)
            h = torch.sigmoid(og) * torch.tanh(c)
            scores = self.emb @ (self.proj @ h + self.proj_b) + self.out_b
            rows.append(torch.log_softmax(scores, dim=0))
        return rows


def measure(args):
    """Next word among the three predicted: the table alone, the model alone, both mixed."""
    import math
    import torch
    lm = Lm(args.lm)
    table = S.Model(f"app/dictionaries/{args.lang}.dict", args.next or f"app/dictionaries/{args.lang}.next")
    fold_of = [e.fold(w) for w in lm.words]
    mixes = (0.0, MIX, 1.0)
    hits = dict.fromkeys(mixes, 0)
    n = 0
    t0 = time.time()
    with torch.no_grad():
        for sentence in S.sentences(tatoeba_file(args.lang), args.count, 1):
            words = counting.tokens(sentence, args.lang)
            rows = lm.log_probs(lm.ids(words))
            prev2, prev = None, "<s>"
            for i, w in enumerate(words):
                f = e.fold(w)
                if not f or any(ch not in e.KEYS for ch in f):
                    prev2, prev = prev, w.lower()
                    continue
                n += 1
                ng = {}
                for k, lp in table.context(prev2, prev).items():
                    ng[e.fold(k)] = max(ng.get(e.fold(k), 0.0), math.exp(lp))
                top = rows[i].topk(30)
                nn_ = {}
                for j, lp in zip(top.indices.tolist(), top.values.tolist()):
                    if j > 2:
                        nn_[fold_of[j]] = nn_.get(fold_of[j], 0.0) + math.exp(lp)
                for a in mixes:
                    # Each only with its own words: a list shorter than three is not filled up
                    # with the other's (sorted for the same answer at every run).
                    cands = sorted(set(ng) if a == 0 else set(nn_) if a == 1 else set(ng) | set(nn_))
                    best = sorted(cands, key=lambda c: -(a * nn_.get(c, 0.0) + (1 - a) * ng.get(c, 0.0)))[:3]
                    hits[a] += f in best
                prev2, prev = prev, w.lower()
    names = {0.0: "next-word table alone", MIX: f"mixed ({MIX})", 1.0: "model alone"}
    for a in mixes:
        print(f"{args.lang}: next word among the 3 predicted, {names[a]:22} {100 * hits[a] / n:5.1f}%  ({n} words)")
    print(f"({time.time() - t0:.0f} s)", file=sys.stderr)


def main():
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)
    t = sub.add_parser("train")
    t.add_argument("--lang", required=True)
    t.add_argument("--out", required=True)
    t.add_argument("--vocab", type=int, default=30000)
    t.add_argument("--emb", type=int, default=128)
    t.add_argument("--hidden", type=int, default=256)
    t.add_argument("--epochs", type=int, default=8)
    x = sub.add_parser("export")
    x.add_argument("--model", required=True)
    x.add_argument("--dict", required=True)
    x.add_argument("--out", required=True)
    m = sub.add_parser("measure")
    m.add_argument("--lm", required=True)
    m.add_argument("--lang", required=True)
    m.add_argument("--next", help="the .next file (default: app/dictionaries/<lang>.next)")
    m.add_argument("--count", type=int, default=300)
    args = ap.parse_args()
    {"train": train, "export": export, "measure": measure}[args.cmd](args)


if __name__ == "__main__":
    main()
