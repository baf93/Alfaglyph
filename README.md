# Alfaglyph

**A private keyboard for Android, written from scratch. Your words stay yours.**

Alfaglyph is a free (GPLv3) keyboard with predictions, autocorrect and swipe typing that never
goes online: the app has no network permission at all, so Android itself stops it from sending
anything. It is not a fork of another keyboard; every line was written for this project.

## What it does

- **Private by construction.** No internet permission, no account, no statistics, no ads.
  What it learns from your writing stays on the phone, in encrypted app storage, and it never
  learns from password fields or from apps that ask it not to ([privacy policy](PRIVACY.md)).
- **Predictions, corrections and swipe typing** in Italian, English and Spanish, with more
  languages on the way. Several languages can be written together without switching.
- **Keyboards for many scripts:** 41 layouts for 56 languages, from QWERTY, AZERTY and QWERTZ
  to Greek, Cyrillic, Arabic, Hebrew, Georgian, Armenian, Devanagari and the other Indic
  scripts, Thai, Korean and Vietnamese (Telex). A layout is a plain text file
  ([format](app/src/main/assets/layouts/README.md)).
- **Gestures:** slide on the space bar to move the cursor, slide from delete to remove whole
  words, slide from ?123 to type one symbol, hold a letter for accents, write by swiping.
  Each gesture can be turned off, and the settings show it on a copy of your own keyboard.
- **Your look:** 23 themes, an accent colour of your choice, height and letter size; themes
  are text files too, with pictures if you like ([format](app/src/main/assets/themes/README.md)).
- **Everyday tools:** emoji with skin tones, a clipboard that forgets after an hour, undo and
  redo, text shortcuts, one-handed mode, a split keyboard in landscape, an optional number
  row, password-manager suggestions, a private mode, encrypted backup.
- **Welcome and practice:** a first-run guide that sets the keyboard up and lets you try each
  gesture on the real keys; every step can be skipped.
- **Settings in** English, Italian, Spanish, French, German and Portuguese.

## How it works

The keyboard is a single hand-drawn Android view and a decoder that turns touches and swipes
into words with dictionaries built from Wikipedia and Tatoeba. The details, with the numbers
we measured, are in **[How Alfaglyph works](PAPER.md)**: architecture, touch model, decoders,
autocorrect policy, learning, and how the dictionaries are made.

## Build

Android Studio's JDK and the Android SDK are needed; the app has no dependencies (no AndroidX,
no libraries).

```
./gradlew assembleDebug
```

The dictionaries are too big for git: the first build downloads them from a
[GitHub release](https://github.com/baf93/Alfaglyph/releases) and checks them against the
SHA-256 sums in [app/dictionaries.txt](app/dictionaries.txt). The build downloads them, on your
computer; the app itself never goes online. The tools that make them are in
[tools/dict](tools/dict).

Tests run on the computer, with the real dictionaries (JUnit is used for tests only):

```
./gradlew testDebugUnitTest
```

## Project layout

| Folder | What |
|---|---|
| `app/src/main/java/app/alfaglyph/ime` | the input method service: text, corrections, undo, composers (Korean, Telex) |
| `…/keyboard` | the keyboard view, drawn by hand: keys, gestures, panels, icons |
| `…/dict` | dictionaries, tap and swipe decoders, next-word data, learning |
| `…/layout`, `…/theme` | reading layout and theme files |
| `…/settings` | the settings, the welcome and the gestures page |
| `app/src/main/assets` | layouts, themes, emoji list (dictionaries are fetched at build time) |
| `tools/dict` | counting words, building and measuring dictionaries (Python, on a computer) |
| `tools/i18n` | translations of the settings |
| `docs/` | design notes, in Italian |

## Contributing

Issues and ideas are welcome, in English or in your language:
[open an issue](https://github.com/baf93/Alfaglyph/issues). Layouts, themes and translations
are plain text and are the easiest places to start. Data is accepted only under licences
compatible with GPLv3 (see [docs/fonti.md](docs/fonti.md)).

## Licence

GNU General Public License, version 3 only (see [LICENSE](LICENSE)). Version 3 only, not "or
later", because word data derived from Creative Commons BY-SA sources can be combined with GPL
version 3 only. Dictionaries are under CC BY-SA 4.0, like the Wikipedia text they come from.
