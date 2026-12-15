# Alfaglyph

A keyboard for Android, for every alphabet, written from scratch.

- **No internet.** The app has no network permission at all: Android itself prevents it from sending anything.
- **Nothing leaves the phone.** Learning (when it comes) stays on the device and never happens in password or incognito fields.
- **Every alphabet.** Layouts are plain text files: adding a language means adding a file ([format](app/src/main/assets/layouts/README.md)).
- **Your look.** Themes are plain text files too ([format](app/src/main/assets/themes/README.md)).

Status: early development. The basic keyboard works (QWERTY with accents, symbols, numbers, themes); predictions, correction, swipe typing and more alphabets are on the way.

## Build

Android Studio's JDK and the Android SDK are needed; the app has no dependencies.

```
./gradlew assembleDebug
```

## Licence

GNU General Public License, version 3 only (see [LICENSE](LICENSE)). Version 3 only, not "or later",
because word data derived from Creative Commons BY-SA sources can be combined with GPL version 3 only.

Design notes (in Italian) are in [docs/](docs/).
