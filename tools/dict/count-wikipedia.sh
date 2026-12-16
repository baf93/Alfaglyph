#!/bin/sh
# Counts words in Wikipedia for one language, reading the dump as it downloads:
# nothing big is saved; it stops after 600 million words (count.py --max-tokens). Usage: tools/dict/count-wikipedia.sh it|en [out-dir]
# English uses the first parts of the dump (the oldest, most read articles), not all 26 GB.
set -e
lang=$1
out=${2:-"$HOME/alfaglyph-data"}/$lang
here=$(dirname "$0")
# Wikipedia's own code, where it differs from the language's (Norwegian Bokmål is "no").
case $lang in nb) wiki=no ;; *) wiki=$lang ;; esac
base=https://dumps.wikimedia.org/${wiki}wiki/latest
agent="Alfaglyph-dict-builder (open source keyboard)"
case $lang in
  en) files="enwiki-latest-pages-articles1.xml-p1p41242.bz2 enwiki-latest-pages-articles2.xml-p41243p151573.bz2
            enwiki-latest-pages-articles3.xml-p151574p311329.bz2 enwiki-latest-pages-articles4.xml-p311330p558391.bz2
            enwiki-latest-pages-articles5.xml-p558392p958045.bz2 enwiki-latest-pages-articles6.xml-p958046p1483661.bz2" ;;
  *) files="${wiki}wiki-latest-pages-articles.xml.bz2" ;;
esac
for f in $files; do curl -sS --retry 5 -A "$agent" "$base/$f" | bzcat 2>/dev/null; done \
  | python3 "$here/count.py" --lang "$lang" --out "$out"
