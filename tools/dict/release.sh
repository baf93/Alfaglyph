#!/bin/sh
# Publishes the dictionaries in app/src/main/assets/dict as assets of a new GitHub release
# and writes app/dictionaries.txt (url and SHA-256 of each), which the build reads to fetch
# them. Needs the GitHub CLI, signed in (gh auth login). Usage: tools/dict/release.sh dict-YYYY-MM-DD
set -e
tag=$1
[ -n "$tag" ] || { echo "usage: $0 tag" >&2; exit 1; }
cd "$(dirname "$0")/../.."
dir=app/src/main/assets/dict
{
  echo "# The dictionaries in app/src/main/assets/dict are too big for git: they are assets of"
  echo "# a GitHub release. The build downloads the ones missing or different (fetchDictionaries"
  echo "# in build.gradle.kts) and checks them against these SHA-256 sums."
  echo "# Made by tools/dict/release.sh."
  echo "url https://github.com/baf93/Alfaglyph/releases/download/$tag"
  for f in "$dir"/*.dict "$dir"/*.next; do echo "$(basename "$f") $(shasum -a 256 "$f" | cut -d' ' -f1)"; done
} > app/dictionaries.txt
gh release create "$tag" "$dir"/*.dict "$dir"/*.next -R baf93/Alfaglyph \
  --title "Dictionaries $tag" --notes "Dictionaries for the build (see app/dictionaries.txt and docs/fonti.md). Not an app release."
