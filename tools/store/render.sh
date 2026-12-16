#!/bin/sh
# Renders the Play Store pictures: the icon from tools/store/svg with macOS's Quick Look,
# the feature graphic with feature.py (Pillow),
# into fastlane/metadata/android/<locale>/images (the layout F-Droid and the Play Store tools read).
set -e
here=$(cd "$(dirname "$0")" && pwd)
root=$(cd "$here/../.." && pwd)
python3 "$here/icon.py"
tmp=$(mktemp -d)
for f in icon-512; do
  qlmanage -t -s 1024 -o "$tmp" "$here/svg/$f.svg" >/dev/null 2>&1
done
for l in en-US it-IT; do mkdir -p "$root/fastlane/metadata/android/$l/images"; done
sips -z 512 512 "$tmp/icon-512.svg.png" --out "$root/fastlane/metadata/android/en-US/images/icon.png" >/dev/null
cp "$root/fastlane/metadata/android/en-US/images/icon.png" "$root/fastlane/metadata/android/it-IT/images/icon.png"
font="/Applications/Android Studio.app/Contents/plugins/design-tools/resources/layoutlib/data/fonts/Roboto-Regular.ttf"
python3 "$here/feature.py" "$root/fastlane/metadata/android/en-US/images/icon.png" "$font" "$root/fastlane/metadata/android"
rm -rf "$tmp"
