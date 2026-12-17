#!/bin/sh
# Publishes the dictionaries in app/dictionaries as assets of a new GitHub release
# and writes app/dictionaries.txt (url and SHA-256 of each), which the build reads to fetch
# them. Needs the GitHub CLI, signed in (gh auth login). Usage: tools/dict/release.sh dict-YYYY-MM-DD
# With --list-only it writes app/dictionaries.txt and publishes nothing (to build before the release).
set -e
tag=$1
[ -n "$tag" ] || { echo "usage: $0 tag" >&2; exit 1; }
cd "$(dirname "$0")/../.."
dir=app/dictionaries
{
  echo "# The dictionaries (app/dictionaries) are too big for git: they are assets of"
  echo "# a GitHub release. The build downloads the ones missing or different (fetchDictionaries"
  echo "# in build.gradle.kts) and checks them against these SHA-256 sums."
  echo "# Made by tools/dict/release.sh."
  echo "url https://github.com/baf93/Alfaglyph/releases/download/$tag"
  for f in "$dir"/*.dict "$dir"/*.next; do echo "$(basename "$f") $(shasum -a 256 "$f" | cut -d' ' -f1)"; done
} > app/dictionaries.txt
[ "$2" = "--list-only" ] && exit 0
gh release create "$tag" "$dir"/*.dict "$dir"/*.next -R baf93/Alfaglyph \
  --title "Dictionaries $tag" --notes "Dictionaries, one .dict and one .next per language (ISO 639 code). Not an app release: the build fetches them (app/dictionaries.txt), and anyone can import them in the keyboard settings (Languages, Import a dictionary), e.g. with the F-Droid version. From Wikipedia text, CC BY-SA 4.0; sources in docs/fonti.md."
