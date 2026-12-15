# Theme files

A theme is a plain text file, one setting per line. Anything not set takes a sensible default,
and a wrong line is ignored (the settings show which one).

```
# My theme
name = Night            # name shown in the settings
name.it = Notte         # optional, per language
background = #101418    # behind the keys
key = #1C2228
key.text = #E8EAED
special = #263038       # shift, delete, symbols...
action = #7FB2FF        # the enter key
key.radius = 8dp
```

Colours: `#RRGGBB`, `#AARRGGBB` (with transparency), or a colour from the wallpaper on Android 12+
such as `@system:accent1_600`, with a fallback for older phones: `@system:accent1_600 | #1A73E8`
(families `accent1`, `accent2`, `accent3`, `neutral1`, `neutral2`; shades `0`, `10`, `50`, `100` … `1000`).

| Setting | What it colours or sets | Default |
|---|---|---|
| `background` | behind the keys | light grey |
| `strip`, `strip.text` | the bar above the keys | as `background`, `key.text` |
| `key`, `key.text` | letter keys | white, near black |
| `key.hint` | the small hint in the corner of a key | `key.text` at 45% |
| `key.pressed` | a key while touched | `special` |
| `special`, `special.text` | shift, delete, symbols, globe | grey, `key.text` |
| `action`, `action.text` | the enter key | blue, white |
| `preview`, `preview.text` | the bubble above the finger | `key`, `key.text` |
| `popup`, `popup.text` | long-press alternatives | `key`, `key.text` |
| `popup.selected`, `popup.selected.text` | the alternative under the finger | `action`, white |
| `shadow` | a thin shadow under each key | none |
| `border` | an outline around each key | none |
| `key.radius` | corner radius, in dp (0–40) | 6 |
| `key.gap` | space between keys, in dp (0–12) | 3 |
| `text.size` | size of the labels, in % (50–200) | 100 |
