# Alfaglyph

A private keyboard for Android, written from scratch. Your words stay yours.

- **No internet.** The app has no network permission at all: Android itself prevents it from sending anything.
- **Nothing leaves the phone.** Learning (when it comes) stays on the device and never happens in password or incognito fields.
- **Every alphabet.** Layouts are plain text files: adding a language means adding a file ([format](app/src/main/assets/layouts/README.md)).
- **Your look.** Themes are plain text files too ([format](app/src/main/assets/themes/README.md)).

Status: early development. Predictions, correction and swipe typing for Italian, English and Spanish; keyboards for many alphabets; more languages on the way.

## Build

Android Studio's JDK and the Android SDK are needed; the app has no dependencies.

```
./gradlew assembleDebug
```

The dictionaries are too big for git: the first build downloads them from a [GitHub release](https://github.com/baf93/Alfaglyph/releases) and checks them against the SHA-256 sums in [app/dictionaries.txt](app/dictionaries.txt). The tools that make them are in [tools/dict](tools/dict); `tools/dict/release.sh` publishes a new set. The app itself never goes online.

Tests run on the computer, with the real dictionaries (JUnit, for the tests only: it is not in the app):

```
./gradlew testDebugUnitTest
```

Privacy: see [PRIVACY.md](PRIVACY.md).

## Licence

GNU General Public License, version 3 only (see [LICENSE](LICENSE)). Version 3 only, not "or later",
because word data derived from Creative Commons BY-SA sources can be combined with GPL version 3 only.

Design notes (in Italian) are in [docs/](docs/).
