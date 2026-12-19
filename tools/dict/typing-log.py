#!/usr/bin/env python3
"""
Reads the typing log of a test build (typing-log.txt, written by app/.../ime/TypingLog.kt)
and reports how the correction did on real typing: words the space changed and the user
took back, words left as typed and then fixed by hand, words picked from the strip.

    adb shell run-as app.alfaglyph.debug cat files/typing-log.txt > typing-log.txt
    python3 tools/dict/typing-log.py typing-log.txt --show

The log holds what the user typed: it stays on the Mac, out of the repository.
"""
import argparse
import json
from collections import Counter


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("log")
    ap.add_argument("--show", action="store_true", help="examples of each kind")
    args = ap.parse_args()
    events = [json.loads(l) for l in open(args.log, encoding="utf-8") if l.strip()]
    words = [e for e in events if e["e"] == "w" and not e.get("swiped")]
    kinds = Counter()
    examples = {}

    def note(kind, text):
        kinds[kind] += 1
        examples.setdefault(kind, []).append(text)

    # A word followed, before the next word, by deletes: fixed by hand (or deleted).
    for i, e in enumerate(events):
        if e["e"] != "w" or e.get("swiped"):
            continue
        changed = e["out"].strip() != e["typed"]
        nxt = events[i + 1:i + 4]
        undone = any(x["e"] == "undo" and x["typed"] == e["typed"] for x in nxt)
        swapped = next((x for x in nxt if x["e"] == "change" and x["typed"] == e["typed"]), None)
        dels = 0
        for x in events[i + 1:]:
            if x["e"] == "del":
                dels += 1
            elif x["e"] in ("w", "pick"):
                break
        ctx = " ".join(e.get("prev", [])[-1:])
        if changed and undone:
            note("fix taken back", f"{ctx} {e['typed']} -> {e['out'].strip()}")
        elif changed and swapped:
            note("fix swapped", f"{ctx} {e['typed']} -> {e['out'].strip()} -> {swapped['word']}")
        elif changed:
            note("fixed, kept", f"{ctx} {e['typed']} -> {e['out'].strip()}")
        elif dels >= 2:
            note("left, then deleted", f"{ctx} {e['typed']} (strip {e.get('strip')})")
        else:
            note("left, kept", f"{ctx} {e['typed']}")
    picks = [e for e in events if e["e"] == "pick"]
    places = Counter(e.get("at", -1) for e in picks)
    print(f"words typed {len(words)}, picked from the strip {len(picks)} (by place: {dict(places)})")
    for k, v in kinds.most_common():
        print(f"  {k:20} {v:6}  {100 * v / max(1, len(words)):5.1f}%")
    if args.show:
        for k, v in examples.items():
            if k != "left, kept":
                print(f"\n{k}:\n  " + "\n  ".join(v[:60]))


if __name__ == "__main__":
    main()
