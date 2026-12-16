#!/bin/sh
# Counts every language given, one after the other, skipping those already counted
# (an info.txt in their folder). Usage: tools/dict/count-all.sh out-dir lang...
# Languages without spaces between words (Thai, Lao, Khmer, Burmese, Chinese, Japanese)
# need word splitting first: not counted here.
here=$(dirname "$0")
out=$1; shift
for lang in "$@"; do
  if [ -f "$out/$lang/info.txt" ]; then echo "$lang: already counted"; continue; fi
  echo "$lang: start $(date '+%H:%M')"
  if "$here/count-wikipedia.sh" "$lang" "$out" 2> "$out/$lang.log"; then
    echo "$lang: done $(date '+%H:%M') $(grep tokens "$out/$lang/info.txt")"
  else
    echo "$lang: failed, see $out/$lang.log"
  fi
done
