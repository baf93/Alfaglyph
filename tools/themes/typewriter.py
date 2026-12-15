#!/usr/bin/env python3
"""Draws the pictures of the built-in "typewriter" theme (Pillow needed).

Runs on the computer, not in the app:
    python3 tools/themes/typewriter.py app/src/main/assets/themes/typewriter
"""
import random
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter

S = 4  # supersampling


def keycap(size, face, ring, shine, pressed=False):
    """A round typewriter key: metal ring, slightly domed face, soft shadow."""
    big = size * S
    img = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    m = big * 0.06
    # Shadow under the key.
    shadow = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    ImageDraw.Draw(shadow).ellipse((m, m + big * 0.05, big - m, big - m + big * 0.03), fill=(0, 0, 0, 0 if pressed else 140))
    shadow = shadow.filter(ImageFilter.GaussianBlur(big * 0.03))
    img.alpha_composite(shadow)
    off = big * 0.03 if pressed else 0
    d.ellipse((m, m + off, big - m, big - m + off), fill=ring)
    r = big * 0.11
    d.ellipse((m + r, m + r + off, big - m - r, big - m - r + off), fill=face)
    # Shine on the upper half of the face.
    glow = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    ImageDraw.Draw(glow).ellipse((m + r * 1.6, m + r * 1.3 + off, big - m - r * 1.6, big * 0.42 + off), fill=shine)
    glow = glow.filter(ImageFilter.GaussianBlur(big * 0.025))
    img.alpha_composite(glow)
    return img.resize((size, size), Image.LANCZOS)


def space_bar(w, h):
    big = Image.new("RGBA", (w * S, h * S), (0, 0, 0, 0))
    d = ImageDraw.Draw(big)
    m = h * S * 0.18
    d.rounded_rectangle((m, m, w * S - m, h * S - m), radius=h * S * 0.32, fill=(70, 62, 54, 255))
    d.rounded_rectangle((m * 1.6, m * 1.5, w * S - m * 1.6, h * S * 0.5), radius=h * S * 0.2, fill=(196, 190, 180, 255))
    d.rounded_rectangle((m * 1.6, h * S * 0.45, w * S - m * 1.6, h * S - m * 1.5), radius=h * S * 0.2, fill=(150, 144, 136, 255))
    return big.resize((w, h), Image.LANCZOS)


def leather(size, seed=7):
    random.seed(seed)
    img = Image.new("RGB", (size, size), (44, 34, 28))
    px = img.load()
    for y in range(size):
        for x in range(size):
            n = random.randint(-9, 9)
            px[x, y] = (44 + n, 34 + n, 28 + n)
    return img.filter(ImageFilter.GaussianBlur(0.8))


def main(out):
    out = Path(out)
    out.mkdir(parents=True, exist_ok=True)
    keycap(120, (238, 230, 212, 255), (40, 40, 42, 255), (255, 255, 255, 110)).save(out / "key.png")
    keycap(120, (214, 205, 186, 255), (40, 40, 42, 255), (255, 255, 255, 60), pressed=True).save(out / "key-pressed.png")
    keycap(120, (60, 56, 52, 255), (24, 24, 26, 255), (255, 255, 255, 50)).save(out / "special.png")
    keycap(120, (176, 42, 36, 255), (32, 28, 28, 255), (255, 210, 200, 90)).save(out / "action.png")
    space_bar(600, 120).save(out / "space.png")
    leather(128).save(out / "background.png")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "app/src/main/assets/themes/typewriter")
