# Theme files

A theme is a plain text file, one setting per line, optionally with pictures next to it. Anything not set takes a sensible default,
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

Colours: `#RRGGBB`, `#AARRGGBB` (with transparency), the short `#RGB` and `#ARGB`, or a colour from the wallpaper on Android 12+
such as `@system:accent1_600`, with a fallback for older phones: `@system:accent1_600 | #1A73E8`
(families `accent1`, `accent2`, `accent3`, `neutral1`, `neutral2`; shades `0`, `10`, `50`, `100` … `1000`).

| Setting | What it colours or sets | Default |
|---|---|---|
| `background` | behind the keys | light grey |
| `strip`, `strip.text` | the bar above the keys | as `background`, `key.text` |
| `strip.selected`, `strip.selected.text` | the suggestion the space bar will write, in a pill | `action`, `action.text` |
| `key`, `key.text` | letter keys | white, near black |
| `key.hint` | the small hint in the corner of a key | `key.text` at 45% |
| `key.pressed` | a key while touched | `special` |
| `special`, `special.text` | shift, delete, symbols, globe | grey, `key.text` |
| `action`, `action.text` | the enter key; leave `action` out and the theme takes the accent colour the user chose in the settings | the user's accent, readable text |
| `preview`, `preview.text` | the bubble above the finger | `key`, `key.text` |
| `popup`, `popup.text` | long-press alternatives | `key`, `key.text` |
| `popup.selected`, `popup.selected.text` | the alternative under the finger | `action`, white |
| `handle`, `handle.mark` | the bar that moves the floating keyboard, and the marks on it | `background`, `special.text` at 60% |
| `shadow` | a thin shadow under each key | none |
| `border` | an outline around each key | none |
| `border.width` | thickness of the outline, in dp (0.5–8) | 1 |
| `shadow.x`, `shadow.y` | where the shadow falls, in dp (−8–8): 3 and 3 give a hard offset shadow | 0, 1 |
| `key.hint.position` | the small digit: `corner`, `inside` (away from a drawn edge) or `top` (centred above the letter) | `corner` |
| `key.radius` | corner radius, in dp (0–40) | 6 |
| `key.gap` | space between keys, in dp (0–12) | 3 |
| `text.size` | size of the labels, in % (50–200) | 100 |
| `font` | font of the labels, from the phone's own: `sans`, `serif`, `mono`, `condensed`, `light`, `medium`, `casual`, `cursive`, `serif-mono`, `smallcaps` | `sans` |
| `font.bold` | `yes` or `no` | `no` |
| `key.shape` | `rounded` (by `key.radius`), `square`, `pill`, `circle` (wide keys become pills), `underline` (a line under the letter; the whole key shows when pressed) | `rounded` |
| `label.case` | `upper` shows letters in capitals on the keys (what is typed does not change) | `lower` |

## Pictures

A theme can use pictures (PNG, JPEG or WebP, at most 2 MB each). Put the theme file, named
`theme.txt`, and the pictures together in a `.zip`, and import it from the settings
("Import a theme"). Built-in themes with pictures are folders here, like [typewriter](typewriter/); their pictures
are drawn by [tools/themes/draw.py](../../../../../tools/themes/draw.py).
Pictures are drawn as made for a 3× screen: 3 pixels of picture are 1 dp.

```
background.image = wood.jpg       # behind the whole keyboard
background.image.mode = cover     # cover (fill, cropping), stretch, or tile (repeat)

key.image = key.png               # every letter key and the space bar
key.image.edge = 24               # the outer 24 pixels keep their shape when stretched
key.pressed.image = key-down.png  # optional: a touched key; without it the key is darkened
special.image = special.png       # shift, delete, symbols, globe (default: key.image)
special.pressed.image = ...
action.image = enter.png          # the enter key (default: special.image)
action.pressed.image = ...

key[a] = a.png                    # one key: the picture replaces the whole key, label included
key[space] = spacebar.png         # roles: shift, delete, enter, space, globe, symbols, symbols2, letters

images.smooth = no                # pixel art: enlarge without blurring
```

`*.edge = fit` shows the picture whole, keeping its proportions (round keys stay circles).
Otherwise `*.edge` works like a picture frame: the corners stay as they are, the sides and the middle
stretch to the size of the key, so a round corner stays round on keys of any width. With no
edge the whole picture is stretched. A picture for a single key (`key[...]`) is shown whole,
keeping its proportions, centred on the key; with shift on, `key[A]` is used if there is one.

Colours still matter with pictures: `key.text` and the others colour the labels drawn on top,
and every colour is the fallback when a picture is missing.
