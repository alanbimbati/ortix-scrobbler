"""Draws the small icons of Ortix Scrobbler (notifications, tray, TV banner) and exports the launcher icon.
Needs inkscape and ImageMagick. Run from the repo root."""
import math
import pathlib
import re
import subprocess
import tempfile

ANDROID = pathlib.Path("composeApp/src/androidMain/res/drawable")
DESKTOP = pathlib.Path("desktopApp/app-icons")
MINT, GREEN, DARK = "#A3EC82", "#3E9A2E", "#18181B"


def f(x):
    return f"{x:.2f}".rstrip("0").rstrip(".")


def mark(cx=54.0, cy=54.0, s=1.0):
    """Headphones with three rising bars -> [(path, stroke width or 0 for a filled path)]"""
    def x(v): return f(cx + s * v)
    def y(v): return f(cy + s * v)
    out = [(f"M{x(-41)},{y(16)}V{y(2)}A{f(41*s)},{f(41*s)} 0,0 1,{x(41)} {y(2)}V{y(16)}", 8 * s)]
    for v in (-38, 38):
        out.append((f"M{x(v)},{y(17)}V{y(35)}", 17 * s))
    for v, top in ((-15, 25), (0, 10), (15, -5)):
        out.append((f"M{x(v)},{y(top)}V{y(38)}", 9 * s))
    return out


def vd(shapes, color, indent=8):
    pad = " " * indent
    res = ""
    for d, width in shapes:
        res += f'{pad}<path\n{pad}    android:pathData="{d}"\n'
        if width:
            res += (f'{pad}    android:strokeColor="{color}"\n{pad}    android:strokeWidth="{f(width)}"\n'
                    f'{pad}    android:strokeLineCap="round" />\n')
        else:
            res += f'{pad}    android:fillColor="{color}" />\n'
    return res


def svg(shapes, color="currentColor"):
    return "".join(
        f'<path d="{d}" ' + (f'fill="none" stroke="{color}" stroke-width="{f(width)}" stroke-linecap="round"/>'
                             if width else f'fill="{color}"/>') for d, width in shapes)


NS = 'xmlns:android="http://schemas.android.com/apk/res/android"'


# The launcher icon, the splash screen and the collage mark are the shared Ortix drawings: sources in svg/ortix,
# vector drawables in composeApp (vd_launcher_*). Here only the plain backgrounds of the old launchers and of the TV banner.
for name, shape in (("shape_launcher_bg", "rectangle"), ("shape_launcher_bg_round", "oval")):
    (ANDROID / f"{name}.xml").write_text(f'''<?xml version="1.0" encoding="utf-8"?>
<shape {NS}
    android:shape="{shape}">
    <solid android:color="{DARK}" />
</shape>
''')

# status bar and tray: the mark, smaller and to the left when there is a badge
DOT = ("M88,48a7,7 0,1 1,14 0a7,7 0,1 1,-14 0z", 0)
BANG = [("M97,30L97,58", 11), ("M90.5,77a6.5,6.5 0,1 1,13 0a6.5,6.5 0,1 1,-13 0z", 0)]
small = mark(44, 54, 0.86)
badges = {"vd_noti": mark(54, 54, 1), "vd_noti_persistent": small + [DOT], "vd_noti_err": small + BANG}
for name, shapes in badges.items():
    (ANDROID / f"{name}.xml").write_text(f'''<vector {NS}
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
{vd(shapes, "#FF000000", 4)}</vector>
''')

states = {"idle": badges["vd_noti_persistent"], "scrobbling": badges["vd_noti"], "error": badges["vd_noti_err"]}
for state, shapes in states.items():
    (DESKTOP / f"linux/hicolor/symbolic/apps/ortix-scrobbler-{state}-symbolic.svg").write_text(
        f'''<svg xmlns="http://www.w3.org/2000/svg" width="24" height="24" viewBox="0 0 108 108">
    <defs>
        <style type="text/css" id="current-color-scheme">
            .ColorScheme-Text {{ color:{GREEN}; }}
        </style>
    </defs>
    <g class="ColorScheme-Text">{svg(shapes)}</g>
</svg>
''')

full = pathlib.Path("svg/ortix/icona.svg").read_text()
pathlib.Path("composeApp/src/jvmMain/composeResources/drawable/ic_launcher_with_bg.svg").write_text(full)

with tempfile.TemporaryDirectory() as tmp:
    tmp = pathlib.Path(tmp)

    def png(content, size, out, *args):
        src = tmp / "in.svg"
        src.write_text(content)
        subprocess.run(["inkscape", src, "-w", str(size), "-h", str(size), "-o", out, *args],
                       check=True, capture_output=True)

    def ico(content, sizes, out):
        files = []
        for size in sizes:
            files.append(tmp / f"{size}.png")
            png(content, size, files[-1])
        subprocess.run(["convert", *files, out], check=True)

    ico(full, (16, 32, 64, 128, 256), DESKTOP / "windows/ortix-scrobbler.ico")
    for state, shapes in states.items():
        for color in ("black", "white"):
            ico(f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108">{svg(shapes, color)}</svg>',
                (16, 24, 32, 48), DESKTOP / f"windows/ortix-scrobbler-{state}-{color}.ico")

    pathlib.Path("zapstore").mkdir(exist_ok=True)
    for out in ("zapstore/icon-512.png", "fastlane/metadata/android/en-US/images/icon.png"):
        png(full, 512, out)

    # TV banner
    src, out = tmp / "text.svg", tmp / "path.svg"
    src.write_text('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 320 180"><text x="160" y="152" '
                   'text-anchor="middle" font-family="sans-serif" font-weight="bold" font-size="30">'
                   'Ortix Scrobbler</text></svg>')
    subprocess.run(["inkscape", src, "--export-text-to-path", "--export-plain-svg", "-o", out],
                   check=True, capture_output=True)
    text = [(d, 0) for d in re.findall(r'\sd="([^"]+)"', out.read_text())]
    assert text
    (ANDROID / "vd_banner_fg.xml").write_text(f'''<vector {NS}
    android:width="640dp"
    android:height="360dp"
    android:viewportWidth="320"
    android:viewportHeight="180">
    <group
        android:name="group"
        android:pivotX="160"
        android:pivotY="90"
        android:scaleX="0.6"
        android:scaleY="0.6">
{vd(mark(160, 66) + text, MINT)}    </group>
</vector>
''')
