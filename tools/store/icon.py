#!/usr/bin/env python3
"""
The app icon, drawn once here: writes the Android vector drawables (foreground,
background, monochrome) and SVG files for the Play Store pictures, rendered to PNG with
macOS's Quick Look (render.sh; feature.py makes the feature graphic). Coordinates are in the 108-unit adaptive icon grid; the
part that always shows is the circle of diameter 66 in the middle.
"""
import os

INK = "#1B1A1F"
CAP = "#F2EEE8"
LIP = "#BDB5AA"
TEAL = "#2F8F7E"
TEAL_LIGHT = "#5FB8A6"

CAP_RECT = (29, 31, 79, 75, 10)      # left, top, right, bottom, radius
LIP_DROP = 4
A_PATH = "M38,66L46,41L54,66M41,58h10"
ALPHA_PATH = "M72.5,50c-2,-4.5 -10,-5 -11.5,2.5c-1.4,7 4.6,11 9,5c2,-3 3,-7 3,-9.5c0,5 1,11 3.5,12"
STROKE = 4.6


def rrect(l, t, r, b, rad):
    return (f"M{l + rad},{t}h{r - l - 2 * rad}a{rad},{rad} 0,0 1,{rad},{rad}v{b - t - 2 * rad}"
            f"a{rad},{rad} 0,0 1,-{rad},{rad}h-{r - l - 2 * rad}a{rad},{rad} 0,0 1,-{rad},-{rad}"
            f"v-{b - t - 2 * rad}a{rad},{rad} 0,0 1,{rad},-{rad}z")


def drawables(res):
    l, t, r, b, rad = CAP_RECT
    fg = f"""<?xml version="1.0" encoding="utf-8"?>
<!-- Made by tools/store/icon.py: a key with a Latin A and a Greek alpha, every alphabet. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <path android:fillColor="{LIP}" android:pathData="{rrect(l, t + LIP_DROP, r, b + LIP_DROP, rad)}" />
    <path android:fillColor="{CAP}" android:pathData="{rrect(l, t, r, b, rad)}" />
    <path android:strokeColor="{INK}" android:strokeWidth="{STROKE}" android:strokeLineCap="round" android:strokeLineJoin="round"
        android:pathData="{A_PATH}" />
    <path android:strokeColor="{TEAL}" android:strokeWidth="{STROKE}" android:strokeLineCap="round" android:strokeLineJoin="round"
        android:pathData="{ALPHA_PATH}" />
</vector>
"""
    mono = f"""<?xml version="1.0" encoding="utf-8"?>
<!-- Made by tools/store/icon.py: the icon in one colour, for themed icons (Android 13+). -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <path android:strokeColor="#FFFFFFFF" android:strokeWidth="3.4" android:strokeLineJoin="round"
        android:pathData="{rrect(l + 1.7, t + 1.7, r - 1.7, b - 1.7, rad - 1.7)}" />
    <path android:strokeColor="#FFFFFFFF" android:strokeWidth="{STROKE}" android:strokeLineCap="round" android:strokeLineJoin="round"
        android:pathData="{A_PATH}" />
    <path android:strokeColor="#FFFFFFFF" android:strokeWidth="{STROKE}" android:strokeLineCap="round" android:strokeLineJoin="round"
        android:pathData="{ALPHA_PATH}" />
</vector>
"""
    bg = f"""<?xml version="1.0" encoding="utf-8"?>
<!-- Made by tools/store/icon.py. -->
<shape xmlns:android="http://schemas.android.com/apk/res/android">
    <solid android:color="{INK}" />
</shape>
"""
    open(os.path.join(res, "drawable/ic_launcher_foreground.xml"), "w").write(fg)
    open(os.path.join(res, "drawable/ic_launcher_monochrome.xml"), "w").write(mono)
    open(os.path.join(res, "drawable/ic_launcher_background.xml"), "w").write(bg)


def icon_group():
    l, t, r, b, rad = CAP_RECT
    return f"""<path fill="{LIP}" d="{rrect(l, t + LIP_DROP, r, b + LIP_DROP, rad)}"/>
  <path fill="{CAP}" d="{rrect(l, t, r, b, rad)}"/>
  <path fill="none" stroke="{INK}" stroke-width="{STROKE}" stroke-linecap="round" stroke-linejoin="round" d="{A_PATH}"/>
  <path fill="none" stroke="{TEAL}" stroke-width="{STROKE}" stroke-linecap="round" stroke-linejoin="round" d="{ALPHA_PATH}"/>"""


def store_icon():
    # Play Store icon: 512 px, full square (the store rounds the corners itself).
    # The adaptive grid's middle 72 units fill it, as launchers show them.
    return f"""<svg xmlns="http://www.w3.org/2000/svg" width="512" height="512" viewBox="18 18 72 72">
  <rect x="0" y="0" width="108" height="108" fill="{INK}"/>
  {icon_group()}
</svg>
"""


def main():
    here = os.path.dirname(os.path.abspath(__file__))
    root = os.path.dirname(os.path.dirname(here))
    drawables(os.path.join(root, "app/src/main/res"))
    out = os.path.join(here, "svg")
    os.makedirs(out, exist_ok=True)
    open(os.path.join(out, "icon-512.svg"), "w").write(store_icon())


if __name__ == "__main__":
    main()
