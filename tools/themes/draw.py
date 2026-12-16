#!/usr/bin/env python3
"""Draws the pictures of the built-in themes that use pictures (Pillow needed).

Runs on the computer, not in the app; the pictures are ours, drawn here:
    python3 tools/themes/draw.py            # all themes
    python3 tools/themes/draw.py neon       # one theme
Output: app/src/main/assets/themes/<theme>/*.png (the theme.txt files are written by hand).
Pictures are made for a 3x screen: 3 pixels are 1 dp on the phone.
"""
import math
import random
import sys
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parents[2] / "app/src/main/assets/themes"
S = 4  # supersampling for smooth edges


def down(img, size):
    return img.resize(size, Image.LANCZOS)


def blank(w, h):
    return Image.new("RGBA", (w, h), (0, 0, 0, 0))


def noise(w, h, base, amount, seed, blur=0.8):
    random.seed(seed)
    img = Image.new("RGB", (w, h), base)
    px = img.load()
    for y in range(h):
        for x in range(w):
            n = random.randint(-amount, amount)
            px[x, y] = tuple(max(0, min(255, c + n)) for c in base)
    return img.filter(ImageFilter.GaussianBlur(blur)) if blur else img


# ---------------------------------------------------------------- typewriter

def typewriter(out):
    def keycap(size, face, ring, shine, pressed=False):
        big = size * S
        img = blank(big, big)
        d = ImageDraw.Draw(img)
        m = big * 0.06
        shadow = blank(big, big)
        ImageDraw.Draw(shadow).ellipse((m, m + big * 0.05, big - m, big - m + big * 0.03), fill=(0, 0, 0, 0 if pressed else 140))
        img.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(big * 0.03)))
        off = big * 0.03 if pressed else 0
        d.ellipse((m, m + off, big - m, big - m + off), fill=ring)
        r = big * 0.11
        d.ellipse((m + r, m + r + off, big - m - r, big - m - r + off), fill=face)
        glow = blank(big, big)
        ImageDraw.Draw(glow).ellipse((m + r * 1.6, m + r * 1.3 + off, big - m - r * 1.6, big * 0.42 + off), fill=shine)
        img.alpha_composite(glow.filter(ImageFilter.GaussianBlur(big * 0.025)))
        return down(img, (size, size))

    def space_bar(w, h):
        big = blank(w * S, h * S)
        d = ImageDraw.Draw(big)
        m = h * S * 0.18
        d.rounded_rectangle((m, m, w * S - m, h * S - m), radius=h * S * 0.32, fill=(70, 62, 54, 255))
        d.rounded_rectangle((m * 1.6, m * 1.5, w * S - m * 1.6, h * S * 0.5), radius=h * S * 0.2, fill=(196, 190, 180, 255))
        d.rounded_rectangle((m * 1.6, h * S * 0.45, w * S - m * 1.6, h * S - m * 1.5), radius=h * S * 0.2, fill=(150, 144, 136, 255))
        return down(big, (w, h))

    keycap(120, (238, 230, 212, 255), (40, 40, 42, 255), (255, 255, 255, 110)).save(out / "key.png")
    keycap(120, (214, 205, 186, 255), (40, 40, 42, 255), (255, 255, 255, 60), pressed=True).save(out / "key-pressed.png")
    keycap(120, (60, 56, 52, 255), (24, 24, 26, 255), (255, 255, 255, 50)).save(out / "special.png")
    keycap(120, (176, 42, 36, 255), (32, 28, 28, 255), (255, 210, 200, 90)).save(out / "action.png")
    space_bar(600, 120).save(out / "space.png")
    noise(128, 128, (44, 34, 28), 9, 7).save(out / "background.png")


# ---------------------------------------------------------------------- neon

def neon(out):
    def glow_key(size, color, fill_alpha=0, width=0.035):
        big = size * S
        m = big * 0.16
        r = big * 0.16
        line = blank(big, big)
        ImageDraw.Draw(line).rounded_rectangle((m, m, big - m, big - m), radius=r, outline=color + (255,), width=int(big * width))
        img = blank(big, big)
        if fill_alpha:
            ImageDraw.Draw(img).rounded_rectangle((m, m, big - m, big - m), radius=r, fill=color + (fill_alpha,))
        halo = line.filter(ImageFilter.GaussianBlur(big * 0.05))
        img.alpha_composite(halo)
        img.alpha_composite(halo)
        img.alpha_composite(line)
        # A white-hot core in the middle of the tube.
        core = blank(big, big)
        ImageDraw.Draw(core).rounded_rectangle((m, m, big - m, big - m), radius=r, outline=(255, 255, 255, 170), width=max(1, int(big * width * 0.35)))
        img.alpha_composite(core)
        return down(img, (size, size))

    cyan, magenta, lime = (40, 230, 255), (255, 60, 200), (120, 255, 90)
    glow_key(120, cyan).save(out / "key.png")
    glow_key(120, cyan, fill_alpha=90).save(out / "key-pressed.png")
    glow_key(120, magenta).save(out / "special.png")
    glow_key(120, magenta, fill_alpha=90).save(out / "special-pressed.png")
    glow_key(120, lime, fill_alpha=40).save(out / "action.png")
    glow_key(120, lime, fill_alpha=130).save(out / "action-pressed.png")
    # Background: a dark floor with a faint grid, one cell per tile.
    tile = Image.new("RGB", (96, 96), (8, 6, 18))
    d = ImageDraw.Draw(tile)
    d.line((0, 0, 95, 0), fill=(28, 18, 52), width=1)
    d.line((0, 0, 0, 95), fill=(28, 18, 52), width=1)
    tile.save(out / "background.png")


# --------------------------------------------------------------------- pixel

def pixel(out):
    """8-bit keys: a 12x12 grid of 4x4 pixel blocks, shown without smoothing."""
    def cap(face, light, dark, outline, pressed=False):
        g = 12
        img = blank(g, g)
        px = img.load()
        for y in range(g):
            for x in range(g):
                if x in (0, g - 1) and y in (0, g - 1):
                    continue
                if x in (0, g - 1) or y in (0, g - 1):
                    px[x, y] = outline
                elif pressed:
                    px[x, y] = dark if y == 1 or x == 1 else face
                elif y == g - 2 or x == g - 2:
                    px[x, y] = dark
                elif y == 1 or x == 1:
                    px[x, y] = light
                else:
                    px[x, y] = face
        return img.resize((g * 4, g * 4), Image.NEAREST)

    black = (20, 16, 32, 255)
    cap((206, 206, 214, 255), (255, 255, 255, 255), (130, 130, 146, 255), black).save(out / "key.png")
    cap((176, 176, 188, 255), (255, 255, 255, 255), (110, 110, 126, 255), black, pressed=True).save(out / "key-pressed.png")
    cap((92, 92, 120, 255), (140, 140, 170, 255), (52, 52, 72, 255), black).save(out / "special.png")
    cap((76, 76, 102, 255), (140, 140, 170, 255), (44, 44, 62, 255), black, pressed=True).save(out / "special-pressed.png")
    cap((88, 200, 72, 255), (170, 250, 140, 255), (40, 120, 40, 255), black).save(out / "action.png")
    cap((70, 170, 60, 255), (170, 250, 140, 255), (34, 100, 34, 255), black, pressed=True).save(out / "action-pressed.png")
    # Background: night sky with a few square stars.
    random.seed(3)
    sky = Image.new("RGB", (48, 48), (24, 20, 56))
    px = sky.load()
    for _ in range(5):
        px[random.randrange(48), random.randrange(48)] = random.choice([(255, 255, 255), (255, 220, 120), (150, 200, 255)])
    sky.resize((192, 192), Image.NEAREST).save(out / "background.png")


# --------------------------------------------------------------------- glass

def glass(out):
    w, h = 720, 480
    bg = Image.new("RGBA", (w, h), (34, 24, 74, 255))
    blobs = blank(w, h)
    d = ImageDraw.Draw(blobs)
    for (x, y, r, c) in [(120, 120, 230, (255, 80, 160)), (560, 160, 260, (40, 200, 255)),
                         (360, 460, 240, (120, 90, 255)), (700, 470, 180, (255, 170, 60))]:
        d.ellipse((x - r, y - r, x + r, y + r), fill=c + (200,))
    bg.alpha_composite(blobs.filter(ImageFilter.GaussianBlur(90)))
    bg.convert("RGB").save(out / "background.png")

    def pane(size, alpha, border, extra=0):
        big = size * S
        img = blank(big, big)
        m = big * 0.06
        r = big * 0.2
        ImageDraw.Draw(img).rounded_rectangle((m, m, big - m, big - m), radius=r, fill=(255, 255, 255, min(255, alpha + extra)))
        # A brighter edge on top, as light hitting glass, fading towards the bottom.
        hi = blank(big, big)
        ImageDraw.Draw(hi).rounded_rectangle((m, m, big - m, big - m), radius=r, outline=(255, 255, 255, border), width=int(big * 0.012))
        fade = Image.linear_gradient("L").resize((big, big)).point(lambda v: 255 - v)
        hi.putalpha(ImageChops.multiply(hi.getchannel("A"), fade))
        img.alpha_composite(hi)
        return down(img, (size, size))

    pane(120, 38, 220).save(out / "key.png")
    pane(120, 38, 240, 60).save(out / "key-pressed.png")
    pane(120, 16, 160).save(out / "special.png")
    pane(120, 16, 180, 60).save(out / "special-pressed.png")
    pane(120, 225, 255).save(out / "action.png")
    pane(120, 170, 255).save(out / "action-pressed.png")


# --------------------------------------------------------------------- paper

def paper(out):
    noise(160, 160, (246, 240, 226), 6, 11, blur=0.6).save(out / "background.png")

    def sketch(size, ink, strokes=3, seed=1, fill=None, card=(255, 253, 246, 235)):
        random.seed(seed)
        big = size * S
        img = blank(big, big)
        d = ImageDraw.Draw(img)
        m = big * 0.12
        # A card of slightly whiter paper under the pencil line, with a soft pencil shadow.
        shade = blank(big, big)
        ImageDraw.Draw(shade).rounded_rectangle((m + big * 0.03, m + big * 0.05, big - m + big * 0.02, big - m + big * 0.03), radius=big * 0.14, fill=(90, 80, 60, 45))
        img.alpha_composite(shade.filter(ImageFilter.GaussianBlur(big * 0.015)))
        d.rounded_rectangle((m, m, big - m, big - m), radius=big * 0.14, fill=card)
        if fill:
            d.rounded_rectangle((m + big * 0.02, m + big * 0.04, big - m, big - m - big * 0.02), radius=big * 0.14, fill=fill)
        for _ in range(strokes):
            pts = []
            # A wobbly square with round corners, drawn like a pencil going round.
            for i in range(80):
                t = i / 80 * 2 * math.pi
                c, s = math.cos(t), math.sin(t)
                x = math.copysign(abs(c) ** 0.25, c)
                y = math.copysign(abs(s) ** 0.25, s)
                j = big * 0.012
                pts.append((big / 2 + x * (big / 2 - m) + random.uniform(-j, j),
                            big / 2 + y * (big / 2 - m) + random.uniform(-j, j)))
            pts.append(pts[0])
            d.line(pts, fill=ink, width=int(big * 0.012), joint="curve")
        return down(img, (size, size))

    pencil = (70, 70, 78, 210)
    blue = (40, 70, 150, 220)
    red = (200, 40, 40, 230)
    marker = (255, 236, 90, 150)
    sketch(120, pencil, seed=1).save(out / "key.png")
    sketch(120, pencil, seed=1, fill=marker).save(out / "key-pressed.png")
    sketch(120, blue, seed=2).save(out / "special.png")
    sketch(120, blue, seed=2, fill=marker).save(out / "special-pressed.png")
    sketch(120, red, strokes=4, seed=3).save(out / "action.png")
    sketch(120, red, strokes=4, seed=3, fill=(255, 170, 160, 140)).save(out / "action-pressed.png")


# ---------------------------------------------------------------- mechanical

def mechanical(out):
    def cap(size, top, side, pressed=False):
        big = size * S
        img = blank(big, big)
        d = ImageDraw.Draw(img)
        m = big * 0.05
        r = big * 0.14
        # Shadow, then the skirt of the key, then its top, smaller and higher.
        sh = blank(big, big)
        ImageDraw.Draw(sh).rounded_rectangle((m, m + big * 0.04, big - m, big - m + big * 0.02), radius=r, fill=(0, 0, 0, 120))
        img.alpha_composite(sh.filter(ImageFilter.GaussianBlur(big * 0.02)))
        drop = big * 0.04 if pressed else 0
        d.rounded_rectangle((m, m + drop, big - m, big - m), radius=r, fill=side)
        t = big * 0.11
        d.rounded_rectangle((m + t, m + t * 0.5 + drop, big - m - t, big - m - t * 1.6 + drop * 0.5), radius=r * 0.7, fill=top)
        sheen = blank(big, big)
        ImageDraw.Draw(sheen).rounded_rectangle((m + t * 1.5, m + t + drop, big - m - t * 1.5, big * 0.4 + drop), radius=r * 0.5, fill=(255, 255, 255, 45))
        img.alpha_composite(sheen.filter(ImageFilter.GaussianBlur(big * 0.03)))
        return down(img, (size, size))

    cap(120, (236, 233, 226, 255), (196, 192, 184, 255)).save(out / "key.png")
    cap(120, (222, 219, 212, 255), (186, 182, 174, 255), pressed=True).save(out / "key-pressed.png")
    cap(120, (150, 148, 142, 255), (112, 110, 104, 255)).save(out / "special.png")
    cap(120, (138, 136, 130, 255), (104, 102, 96, 255), pressed=True).save(out / "special-pressed.png")
    cap(120, (240, 112, 52, 255), (190, 80, 34, 255)).save(out / "action.png")
    cap(120, (226, 100, 44, 255), (176, 72, 30, 255), pressed=True).save(out / "action-pressed.png")
    # Brushed aluminium: horizontal streaks.
    random.seed(5)
    al = Image.new("RGB", (256, 128), (58, 60, 64))
    d = ImageDraw.Draw(al)
    for y in range(128):
        v = 58 + random.randint(-6, 6)
        d.line((0, y, 255, y), fill=(v, v + 2, v + 6))
    al.filter(ImageFilter.GaussianBlur(0.5)).save(out / "background.png")


# --------------------------------------------------------------------- retro

def retro(out):
    """Round domed keycaps, seventies colours; shown whole (edge = fit), so they stay circles."""
    def dome(size, face, rim, pressed=False):
        big = size * S
        img = blank(big, big)
        m = big * 0.08
        sh = blank(big, big)
        ImageDraw.Draw(sh).ellipse((m, m + big * 0.05, big - m, big - m + big * 0.04), fill=(0, 0, 0, 0 if pressed else 110))
        img.alpha_composite(sh.filter(ImageFilter.GaussianBlur(big * 0.025)))
        drop = big * 0.03 if pressed else 0
        d = ImageDraw.Draw(img)
        d.ellipse((m, m + drop, big - m, big - m + drop), fill=rim)
        inset = big * 0.07
        d.ellipse((m + inset, m + inset * 0.6 + drop, big - m - inset, big - m - inset * 1.4 + drop), fill=face)
        hl = blank(big, big)
        ImageDraw.Draw(hl).ellipse((big * 0.3, big * 0.2 + drop, big * 0.62, big * 0.42 + drop), fill=(255, 255, 255, 80))
        img.alpha_composite(hl.filter(ImageFilter.GaussianBlur(big * 0.04)))
        return down(img, (size, size))

    def bar(w, h, face, rim):
        big = blank(w * S, h * S)
        d = ImageDraw.Draw(big)
        m = h * S * 0.12
        d.rounded_rectangle((m, m, w * S - m, h * S - m), radius=h * S * 0.5, fill=rim)
        i = h * S * 0.08
        d.rounded_rectangle((m + i, m + i * 0.6, w * S - m - i, h * S - m - i * 1.4), radius=h * S * 0.45, fill=face)
        return down(big, (w, h))

    cream, cream_rim = (244, 232, 206, 255), (206, 190, 160, 255)
    teal, teal_rim = (46, 140, 140, 255), (28, 98, 98, 255)
    orange, orange_rim = (236, 122, 44, 255), (180, 84, 24, 255)
    dome(120, cream, cream_rim).save(out / "key.png")
    dome(120, cream, cream_rim, pressed=True).save(out / "key-pressed.png")
    dome(120, teal, teal_rim).save(out / "special.png")
    dome(120, teal, teal_rim, pressed=True).save(out / "special-pressed.png")
    dome(120, orange, orange_rim).save(out / "action.png")
    dome(120, orange, orange_rim, pressed=True).save(out / "action-pressed.png")
    bar(600, 120, cream, cream_rim).save(out / "space.png")
    noise(128, 128, (52, 40, 34), 5, 13).save(out / "background.png")


THEMES = {f.__name__: f for f in (typewriter, neon, pixel, glass, paper, mechanical, retro)}

if __name__ == "__main__":
    for name in (sys.argv[1:] or THEMES):
        out = ROOT / name
        out.mkdir(parents=True, exist_ok=True)
        THEMES[name](out)
        print("drew", name)
