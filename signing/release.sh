#!/bin/zsh
# Signed build for Play: asks for the password, derives the key into a temporary folder,
# builds the AAB (and an APK to try it), then deletes the key. Nothing stays on disk.
#   signing/release.sh   → app/build/outputs/bundle/release/app-release.aab (+ apk/release/app-release.apk)
set -euo pipefail
cd "${0:A:h}/.."
export JAVA_HOME="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
EXPECTED=signing/upload-cert.sha256

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
store=$(openssl rand -hex 16)

read -rs "pw?Alfaglyph key password: "; echo
if [[ ! -f $EXPECTED ]]; then
  read -rs "pw2?Again (first time): "; echo
  [[ "$pw" == "$pw2" ]] || { echo "They do not match."; exit 1; }
  unset pw2
fi
echo "Deriving the key (a few seconds)…"
fp=$(print -r -- "$pw" | "$JAVA_HOME/bin/java" signing/DeriveUploadKey.java "$tmp/upload.p12" "$store")
unset pw

if [[ -f $EXPECTED ]]; then
  [[ "$fp" == "$(<$EXPECTED)" ]] || { echo "Wrong password: the fingerprint is not the one recorded."; exit 1; }
else
  print -r -- "$fp" > $EXPECTED
  echo "First time: fingerprint saved in $EXPECTED (it goes in the repository, it is not secret)."
fi
echo "Key: $fp"

ALFAGLYPH_KEYSTORE="$tmp/upload.p12" ALFAGLYPH_STORE_PASSWORD="$store" ./gradlew -q bundleRelease assembleRelease
ls -1 app/build/outputs/bundle/release/*.aab app/build/outputs/apk/release/*.apk
