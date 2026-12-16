# Layout files

Each keyboard layout is a plain text file. Adding a language or a layout means adding a file: no code changes.

```
# Comments start with '#'.
name = QWERTY
languages = it en        # ISO 639 codes, used for case rules and (later) dictionaries
direction = ltr          # ltr or rtl
base = common            # optional: start from the sections of another file (e.g. symbols)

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
- Special keys start with `!`: `!shift`, `!delete`, `!enter`, `!space`, `!globe` (switch keyboard, hidden when the system does not need it; the built-in layouts leave it out: a long press on the space bar does the same), `!symbols`, `!symbols2`, `!letters`.
- `\` makes the next character literal: `\!` types an exclamation mark, `\#` a hash, `\\` a backslash.

Pages: `letters` (required), `symbols`, `symbols2`, `numbers` (number fields), `phone` (phone fields). A page missing in a layout is taken from its `base`.
