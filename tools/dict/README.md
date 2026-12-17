# Dictionaries

The keyboard's word lists are built here, on a computer, never on the phone.

1. **Count** the words of a language in Wikipedia. The dump is read as it downloads
   and nothing big is saved: only the counts (a few hundred MB).

   ```
   tools/dict/count-wikipedia.sh it ~/alfaglyph-data
   ```

   English reads the first six parts of the dump (about 2.5 GB compressed), not all of it.

2. **Build** the dictionary file that goes in the app:

   ```
   python3 tools/dict/build.py --lang it --counts ~/alfaglyph-data/it --out app/dictionaries/it.dict
   ```

3. **Measure** the decoders with simulated input: `evaluate.py` for taps and autocorrect,
   `swipe.py` for swipe typing (same rules as the app's `Decoder.kt` and `SwipeDecoder.kt`).

Every script works: `build.py` keeps the words written in the language's own script (`SCRIPT`,
Latin by default). The counts drop links to files, categories and other languages in any
language ("[[Category:…]]", "[[பகுப்பு:…]]"); counts made before 17/12/2026 kept the category
names of languages other than English and Italian and are being made again.

Files in `app/dictionaries` become resources of their language at build time (see
`dictionaryResources` in `app/build.gradle.kts`), so Play installs only the phone's languages.
`release.sh` publishes them as a GitHub release, which the build fetches and users can import.

The format of `.dict` files is described at the top of `build.py`; the app reads them in
`app/src/main/java/app/alfaglyph/dict/Dictionary.kt`.

Licences: the counts and the dictionaries come from Wikipedia text and are under
CC BY-SA 4.0, like Wikipedia (https://dumps.wikimedia.org/legal.html). See docs/fonti.md.
Python 3, nothing else.
