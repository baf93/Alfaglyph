# How Alfaglyph works

*A technical overview of a private, offline keyboard for Android.*
*December 2026. Numbers come from the measurement tools in `tools/dict`; they are simulations
unless the text says otherwise.*

## Abstract

Alfaglyph is an Android keyboard that offers the features people expect from a modern
keyboard (word completion, next-word prediction, autocorrect, swipe typing, learning from the
user) without any network access. The app declares no network permission, so the operating
system enforces the privacy promise rather than the code. Everything is written from scratch in
Kotlin, with no libraries in the app. Touches and swipes are turned into words by
probabilistic decoders that search a compact trie dictionary, weighted by word frequencies and
next-word statistics counted from Wikipedia and Tatoeba. Every change to the decoders is
measured on a computer with simulated typing before it reaches a phone. This document
describes the architecture, the models, how the dictionaries are built, and what we measured.

## 1. Goals and constraints

1. **No network, ever.** No `INTERNET` permission or any other network permission in the
   manifest. Anyone can check this, and Android blocks any attempt to go online.
2. **Learning stays local**, and never happens in password fields or in fields flagged
   `IME_FLAG_NO_PERSONALIZED_LEARNING`.
3. **Open data only**, under licences compatible with GPLv3 and with distribution on Google
   Play: Wikipedia (CC BY-SA 4.0), Tatoeba (CC BY 2.0 FR), Unicode data, Hunspell word lists
   where their licence allows. No subtitles or other protected text.
4. **No inherited code.** The keyboard is not a fork of AOSP LatinIME or of any keyboard
   derived from it, so its design can be simple and fully understood.
5. **Every script.** Layouts, folding rules and dictionaries must work for Latin, Cyrillic,
   Greek, Arabic, Hebrew, the Indic scripts and others, not only for English.
6. **Measured, not guessed.** Decoders live in plain Kotlin with no Android API, so the same
   rules can be reproduced and measured on a computer.

## 2. Architecture

```
 touches / gestures ──▶ [touch model] ──▶ [decoder] ◀── [dictionary trie]
                                            │   ▲
                                            │   └── [next-word data] ◀── [local learning]
                                            ▼
                                  scored candidates
                                            │
                             [correction policy] ──▶ suggestion strip
                                            │
                                            ▼
                               [input method service] ──▶ the app's text field
```

The guiding idea is that **taps and swipes go through the same language model**: only the
measure of "how well these points fit this word" changes. Dictionary, next-word statistics,
learning and the suggestion strip are shared, so any improvement to one helps both.

| Package | Role |
|---|---|
| `ime` | `InputMethodService`: field state, composing text, commit, undo/redo history, apostrophes and elisions, composers for Korean (Hangul) and Vietnamese (Telex), password-manager chips |
| `keyboard` | one `View` drawn on a `Canvas`: keys, previews, popups, gestures, emoji, clipboard and menu panels, the suggestion strip |
| `dict` | dictionary reader, tap decoder, swipe decoder, next-word data, user model, touch model, shortcuts |
| `layout`, `theme` | parsers for the plain-text layout and theme files |
| `settings`, `backup` | settings activity, welcome and practice, encrypted backup |

The view is drawn by hand rather than built from one Android view per key. This keeps the
work per frame small and predictable: the key map is computed once per layout, nothing is
allocated while drawing, and a key is drawn pressed within one frame of the touch. Decoding of
swipes runs on its own thread; any input that arrives meanwhile waits for the result, so words
are never written out of order.

## 3. Layouts and scripts

A layout is a text file in `assets/layouts`: pages (`letters`, `symbols`, `symbols2`,
`numbers`, `phone`) made of rows of keys with relative widths, long-press alternatives,
optional slide directions, and the languages it suits. A layout can inherit missing pages from
a `base`. The view places the keys in real millimetres from the screen density, so the same
file works on a small phone, a tablet, in landscape (split in two halves) and in one-handed
mode. An optional number row is built from the layout's own digits (١٢٣ for Arabic).

There are 41 layouts for 56 languages. The InScript layouts of the Indic scripts are derived
from the Hindi one by `tools/layouts/inscript.py`, because InScript puts the same letter of
every Indic script on the same key. Korean is composed into syllables from jamo; Vietnamese
uses Telex (`aa` → â, `dd` → đ, tones on the right vowel).

**Folding.** Dictionaries are keyed by a folded form of each word: lower case, without
apostrophes and without combining accents, so that "perche" finds "perché" and "dont" finds
"don't". Combining marks are *not* removed in the scripts of India and South-East Asia
(U+0900–U+109F): there they are vowel signs with keys of their own, and removing them would
merge different words (मैं, में). The same `fold` function exists in Kotlin and in the Python
builder, and they must match.

## 4. Dictionaries

### 4.1 Counting

`tools/dict/count-wikipedia.sh` streams a Wikipedia dump while it downloads, decompresses it,
strips the markup and counts words and pairs of consecutive words. Nothing large is stored:
only the counts. Templates, references, tables, and links to files, categories and other
language editions are removed in any language. Matching these namespace links in every
language, not only by their English names, matters: otherwise the local word for "Category"
or "File" ends up among the most frequent words of the language.

Encyclopaedic text is not how people chat, so the counts are merged with the sentences of
Tatoeba (`merge-counts.py`), with a weight of 20. Tatoeba sentences whose id ends in 0 are kept
out of the counts and used only for measurement.

### 4.2 Building

`tools/dict/build.py` keeps the 200,000 most frequent words written in the language's own
script, drops noise (single letters that are not words, fake elisions from quotes, words in
another script), optionally filters them with a Hunspell spelling list, and writes two files:

- **`.dict`**, a trie keyed by the folded word. Every node stores the words ending there (each
  with its frequency, 1–255 on a log scale, and its written form in a string pool) and its
  children (each with the highest frequency below it, so a search can stop early). About
  6.7 MB per language. The app maps it into memory; nothing is parsed at start-up.
- **`.next`**, for the 47,000 most frequent words and for the start of a sentence, the 16 words
  that most often follow, with their probabilities. About 7–9 MB per language.

The files are attached to a GitHub release and listed with their SHA-256 in
`app/dictionaries.txt`; the Gradle build downloads and checks them. The app never downloads
anything.

## 5. Decoding taps

Each touch is kept as a point, not as a letter. For a candidate word, the cost of a tap is the
squared distance from the touch to the key's centre in key widths, as a Gaussian
log-likelihood. The decoder runs a best-first search on the trie, extending prefixes whose
letters are close to the touches, and allows one slip per word: a missing, extra, doubled or
swapped letter. The total score adds the word's frequency and, when there is one, the
probability of the word after the previous one, all in nats.

**Personal touch model.** For each layout, orientation and one-handed mode, the keyboard
learns the average offset of the user's touches from each key's centre, only from words kept
as written. A key's offset counts in full only after about thirty taps on it. In simulation, a user who
always presses 0.4 keys off goes from 91.3% to 96.5% of correct words; a user who presses in
the centre stays at 97%.

**Keys that grow.** A touch near the border between two letters goes to the one that more
often follows the letters already typed, according to the trie. In simulation this raises
correct letters from 86.6% to 91.8%, and dictionary words typed exactly from 53% to 72%.

Measured with simulated imprecise taps, the intended word is first in 96–99% of cases, against
65% for the plain keys touched.

## 6. Decoding swipes

The swipe decoder follows the well-known approach of shape writing (Kristensson and Zhai,
SHARK², 2004). The path is resampled to 48 points. A best-first search on the trie aligns the
letters of each prefix, in order, to points of the path (each within 1.3 keys); the first
letter must be at the start, the last at the end, and every sharp turn of the path (over 70°)
must be a letter. The score combines the average distance between the path and the word's
ideal path through the key centres, the distance of the letters from the path, the word's
frequency and the previous word. Learned words that are not in the dictionary are candidates
too. In Italian, French and Catalan a single gesture can write an elided word and the next
("l'amico").

With simulated gestures (aim off by a quarter of a key, corners cut), the right word is first
in 86% of cases in Italian and 89% in English, and among the first three in 97–98%. On a
mid-range phone a word takes 11–35 ms.

## 7. When to correct

A wrong correction costs much more than an uncorrected typo, so the policy is conservative and
explainable:

- corrections happen only at the end of a word (space or punctuation), never in the middle;
- a word no dictionary knows is replaced only if the best candidate is much more probable than
  the letters typed and clearly ahead of the second; a real but rare word only if a far more
  common one is a single slip away ("teh" → "the");
- never in URLs, e-mail addresses, passwords, or on the user's own words;
- missing accents and apostrophes are restored from context ("questo e" → "questo è",
  "lamico" → "l'amico", "un altra" → "un'altra");
- delete right after a correction brings back what was typed, and the correction is not
  repeated; a tap on the original word in the strip does the same.

Three levels are offered: off, prudent (default) and decisive. On simulated typing with one
wrong key, prudent corrects about 85 errors in 100 and spoils about 2 correct words in 100.
On real Tatoeba sentences typed with simulated noise, words come out exactly right in 85.8% of
cases in Italian.

## 8. Predictions

After a space the strip offers the most probable next words from the `.next` data; while a
word is being typed, the previous word favours its usual followers. When two or three next
words together have a probability of at least 0.3, the strip offers them as a phrase. Merging
Tatoeba into the counts raised the words predicted before typing them from 15% to 33% in
Italian and from 19% to 33% in English, and the taps saved by the strip from 34% to 45% and
from 37% to 47%.

## 9. Local learning

The user model is a small text file in the app's credential-encrypted storage, so it cannot be
read before the phone is unlocked after a restart. It holds the words the user writes, the
word before each, rejected corrections and the date each word was last used. A word unknown to
the dictionaries is learned after it is written three times, or at once when the user picks it
or undoes its correction. Old habits fade: counts are halved when the file grows past its
limits, and unused words are forgotten after a period the user chooses. The settings show what
was learned, with search and a way to forget each word. Nothing is learned in password fields,
in fields that ask not to learn, or during the private mode. In simulation, learning adds 4–5
points to predictions and 2–3 to correction and swipe.

## 10. Privacy beyond the network

- The clipboard panel keeps copied texts only in memory, each for an hour; texts marked
  sensitive by the app that copied them are shown as dots and forgotten after two minutes.
- Undo history is kept only in memory and never in password fields.
- Password-manager suggestions are drawn by the password manager in its own views through
  Android's inline autofill: the keyboard never sees the passwords.
- Backup is off until the user turns it on. Android's backup is used only when the system
  encrypts it end to end with the screen lock; the alternative is a file encrypted with a
  password the user chooses (PBKDF2 and AES-GCM).
- Voice typing is offered by switching to a voice keyboard the user already has, since
  Alfaglyph itself cannot go online.

## 11. Teaching the gestures

Gestures are powerful but invisible, so the first start opens a short welcome: setup, languages
and theme, then one step per gesture. Each step has a field where the gesture can be tried. The
field passes a private option (`privateImeOptions`) to the keyboard, which then draws a ghost
finger doing the gesture on its real keys until the user touches them. The step recognises
when the gesture was done from the field alone (for example, more than two letters removed in
one change means words were deleted by sliding). On the Gestures page each gesture has a switch
and a small animated copy of the user's own keyboard (their layout, theme and accent colour),
drawn by the same code that draws the keyboard's icons.

## 12. Measuring

`tools/dict/evaluate.py`, `swipe.py`, `sentences.py`, `touch.py`, `keybias.py` and
`phrases.py` reproduce the app's rules in Python and run them on simulated input: taps with
Gaussian noise, slips, swipes with imprecise aim and cut corners, held-out Tatoeba sentences.
They report correct words, harmful corrections, saved taps and the rank of the right word. A
change to a decoder is kept only if these numbers improve. Unit tests in `app/src/test` run the
Kotlin decoders on the real dictionaries.

## 13. Limits and next steps

- Dictionaries ship today for Italian, English and Spanish; dozens more are being counted and
  built. They will be delivered as per-language packs, so each user downloads only theirs
  through Google Play.
- Languages written without spaces (Thai, Lao, Khmer, Burmese) need word segmentation before
  they can have predictions. Korean and Vietnamese need their decoders to map keys to the
  composed letters.
- The touch and swipe models are tuned on simulations; tuning on real use, with the user's
  consent and only on the device, is planned.
- A small neural language model could improve predictions, but only if it can run on the phone
  within the same privacy rules.

## References

- P. O. Kristensson and S. Zhai, *SHARK²: A Large Vocabulary Shorthand Writing System for
  Pen-based Computers*, UIST 2004.
- Wikimedia dumps, https://dumps.wikimedia.org, CC BY-SA 4.0.
- Tatoeba, https://tatoeba.org, CC BY 2.0 FR.
- Unicode emoji data, https://unicode.org, Unicode License v3.
- Sources and licences in detail: [docs/fonti.md](docs/fonti.md) (Italian).
