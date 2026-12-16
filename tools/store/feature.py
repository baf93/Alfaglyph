#!/usr/bin/env python3
"""
The Play Store feature graphic (1024 x 500) for each language: the icon from icon.png and
the name with a line, in Roboto (Apache 2.0; the copy that comes with Android Studio).
Needs Pillow.  python3 feature.py ICON.png FONT.ttf OUT-DIR
"""
import os
import sys
from PIL import Image, ImageDraw, ImageFont

INK = (0x1B, 0x1A, 0x1F)
CAP = (0xF2, 0xEE, 0xE8)
TEAL = (0x5F, 0xB8, 0xA6)
GREY = (0xB9, 0xB3, 0xAB)

TEXT = {
    "en-US": ("A keyboard for every alphabet", "No internet. Nothing leaves your phone."),
    "it-IT": ("Una tastiera per ogni alfabeto", "Niente internet. Niente esce dal telefono."),
}


def font(path, size, weight):
    f = ImageFont.truetype(path, size)
    try:
        f.set_variation_by_axes([weight])
    except Exception:
        pass  # not a variable font: its own weight
    return f


def main():
    icon_path, font_path, out = sys.argv[1:4]
    icon = Image.open(icon_path).convert("RGBA")
    for locale, (title, sub) in TEXT.items():
        im = Image.new("RGB", (1024, 500), INK)
        # The icon's own square, without its dark margin, as a key on the left.
        key = icon.crop((60, 60, 452, 452)).resize((300, 300), Image.LANCZOS)
        im.paste(key, (70, 100), key)
        d = ImageDraw.Draw(im)
        d.text((420, 120), "Alfaglyph", font=font(font_path, 92, 700), fill=CAP)
        d.text((424, 250), title, font=font(font_path, 38, 500), fill=TEAL)
        d.text((424, 310), sub, font=font(font_path, 28, 400), fill=GREY)
        dest = os.path.join(out, locale, "images")
        os.makedirs(dest, exist_ok=True)
        im.save(os.path.join(dest, "featureGraphic.png"))


if __name__ == "__main__":
    main()
