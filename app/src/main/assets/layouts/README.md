# Layout files

Each keyboard layout is a plain text file. Adding a language or a layout means adding a file: no code changes.

```
# Comments start with '#'.
name = QWERTY
languages = en it        # ISO 639 codes: the languages these keys are made for
direction = ltr          # ltr or rtl
case = none              # optional: the script has no capital letters (Georgian, Arabic, Hebrew): Shift changes nothing
base = common            # optional: start from the sections of another file (which may have its own base)

[letters]                # a page; one line per row, keys separated by spaces
q w e r t y u i o p
a s d f g h j k l
!shift*1.5 z x c v b n m !delete*1.5
!symbols*1.5 , . !space*5 !enter*1.5

[long]                   # long-press alternatives, for every page; the first one is shown as a hint
e = 3 è é ê ë
```

Keys:
- Any text is a key that types that text (`q`, `,`, `ß`, `क्ष`).
- `*N` after a key sets its width in key units (default 1). Rows are centred.
- Special keys start with `!`: `!shift`, `!delete`, `!enter`, `!space`, `!globe` (switch keyboard, hidden when the system does not need it; the built-in layouts leave it out: a long press on the space bar does the same), `!symbols`, `!symbols2`, `!letters`, `!emoji` (opens the emoji page).
- `\` makes the next character literal: `\!` types an exclamation mark, `\#` a hash, `\\` a backslash; `\u202F` is the character with that number, for characters with no shape of their own.

Keys and languages are two different things. A file with `languages` shows up in the settings under Keyboards; a file without it (like `common`) only lends pages to others. With more than one keyboard on, a long press on the space bar picks one. The languages the user writes in are chosen apart (settings, Languages): any language works on any keyboard. `languages` only says which keyboards suit which languages (to pick sensible ones at first) and gives the case rules when the keys belong to a language, like the Turkish i/İ.

`[shift]` says what a key types with Shift when that is not simply the capital letter (Korean `ㅂ = ㅃ`, InScript `क = ख`). `composer = hangul` joins Korean letters into syllables while typing; `composer = telex` turns plain letters into Vietnamese ones (aa → â, dd → đ, s f r x j for the tones; see `TelexComposer.kt`).

`[slide]` gives keys that type by sliding: `e = c d u m p h g b` lists what sliding from `e` up-left, up, up-right, left, right, down-left, down and down-right types, `-` for nothing (`\-` for a hyphen). A tap still types the key itself. On a letters page with slides there is no swipe typing. `heights = 1.3 1.3 1.3 1` sets the rows of the letters page taller or shorter (in normal rows); the other pages stretch to the same height. `suggested = no` keeps a layout from being picked by itself for its languages: the user chooses it (see `grid.txt`).

Pages: `letters` (required), `symbols`, `symbols2`, `numbers` (number fields), `phone` (phone fields). A page missing in a layout is taken from its `base`.

The Lao, Khmer, Burmese, Urdu and Sinhala layouts come from xkeyboard-config (MIT licence), converted with `tools/layouts/xkb.py` (Urdu: `symbols/pk urd-phonetic`; Sinhala: `symbols/lk sin_phonetic`, keysym names written out by hand). Tamil99 follows the Tamil Nadu standard; `composer = tamil99` and `composer = sinhala` put vowel signs and viramas together while typing (`AbugidaComposer.kt`). The Tibetan layout is the Dzongkha standard keyboard of Bhutan (`symbols/bt`), Mongolian the Mongolian standard (`symbols/mn`). `composer = ethiopic` turns a consonant and the vowel after it into the Ethiopic syllable (`EthiopicComposer.kt`).

The traditional Mongolian layout follows the Chinese standard (`symbols/cn`, variant `mon_trad`). Keys for characters with no shape of their own (NNBSP, ZWNJ, the Mongolian variation selectors) show their name. `composer = multitap` makes a phone keypad: a key of several letters (`abc`) goes to its next letter when tapped again soon (`MultiTapComposer.kt`). `composer = t9` reads such keys as T9: one tap per letter, and the dictionaries of the user's languages say which word the keys spell (`T9Composer.kt`).
