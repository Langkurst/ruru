#!/usr/bin/env python3
"""Gorbert's portrait as the app's icons: the same shapes as ui/OwlMark.kt, in a 400 x 400 cell.

  art/ruru.svg, art/ruru-small.svg              the portrait, and the one for 40 px and under (a larger face)
  art/ruru.png .ico .icns                       Linux, Windows, macOS
  iosApp/.../ruru-1024.png                      opaque, no disc: iOS rounds the corners itself
  packaging/windows/goose.bmp                   264 x 264 on the setup's background
  app/android/.../ic_launcher_foreground.xml    and _monochrome.xml, inside the 72 dp safe circle

The files keep the name "ruru" because installed copies and the build look for it. Needs Pillow and Chromium or Edge. Usage:  python art/goose/icons.py
"""
import glob, io, os, shutil, struct, subprocess, sys, tempfile
from pathlib import Path
from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
SETUP = (11, 12, 10)
NECK = "M118,170 C118,108 152,76 200,76 C248,76 282,108 282,170 C282,250 284,300 312,420 L325,480 L75,480 L88,420 C116,300 118,250 118,170 Z"
BEAK = "M200,156 C227,156 245,176 243,200 C241,228 220,270 200,270 C180,270 159,228 157,200 C155,176 173,156 200,156 Z"
BAND = "M99,165 C99,106 144,58 200,58 C256,58 301,106 301,165"
# His white face on the black neck: a ragged edge under the black cap and feather tips below the bill. Drawn inside the neck's own outline.
FACE = ("M100,104 L135,100 L150,108 L170,101 L186,110 L200,103 L214,110 L230,101 L250,108 L265,100 L300,104 L300,278 "
        "L282,292 L262,276 L244,296 L222,280 L200,300 L178,280 L156,296 L138,276 L118,292 L100,278 Z")
FEATHER = ((0, "#2C2624"), (.22, "#3D3532"), (.55, "#241F1D"), (.84, "#151110"), (1, "#0C0908"))
CLAY = ((0, "#E9E2D6"), (.22, "#FDF8EC"), (.55, "#E9E2D6"), (.84, "#B98A70"), (1, "#6B4434"))
PHONES = ((0, "#FD4A22"), (1, "#B52A0E"))
BILL = ((0, "#F6A765"), (.5, "#F29550"), (1, "#C4622C"))
DISC = ((0, "#5A2414"), (1, "#17110E"))


def stops(s):
    return "".join(f'<stop offset="{o}" stop-color="{c}"/>' for o, c in s)


def svg(small=False, disc=True, size=1024):
    r = 15.5 if small else 13
    eyes = "".join(f'<circle cx="{x}" cy="140" r="{r}" fill="#0E0B0A"/><circle cx="{x - r * .32:.2f}" cy="{140 - r * .36:.2f}" r="{r * .3:.2f}" fill="#fff"/>' for x in (174, 226))
    cups = "".join(f'<rect x="{x}" y="126" width="40" height="100" rx="18" fill="url(#p)"/>' for x in (79, 281))
    head = (f'<path d="{BAND}" fill="none" stroke="#FD4A22" stroke-width="20"/><path d="{NECK}" fill="url(#f)"/><path d="{FACE}" fill="url(#n)" clip-path="url(#k)"/>{cups}{eyes}<path d="{BEAK}" fill="url(#b)"/>'
            + ("" if small else '<ellipse cx="185" cy="186" rx="9" ry="12" fill="#fff" fill-opacity=".33"/>'))
    if small: head = f'<g transform="translate(200 210) scale(1.16) translate(-200 -210)">{head}</g>'
    back = '<circle cx="200" cy="200" r="196" fill="url(#d)"/>' if disc else '<rect width="400" height="400" fill="url(#d)"/>'
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{size}" height="{size}" viewBox="0 0 400 400">\n'
            "  <!-- The goose's portrait. Written by art/goose/icons.py; edit that, not this file. -->\n"
            f'  <defs><radialGradient id="d" gradientUnits="userSpaceOnUse" cx="200" cy="330" r="300">{stops(DISC)}</radialGradient>'
            f'<linearGradient id="n" gradientUnits="userSpaceOnUse" x1="108" y1="0" x2="296" y2="26">{stops(CLAY)}</linearGradient>'
            f'<linearGradient id="f" gradientUnits="userSpaceOnUse" x1="108" y1="0" x2="296" y2="26">{stops(FEATHER)}</linearGradient>'
            f'<clipPath id="k"><path d="{NECK}"/></clipPath>'
            f'<linearGradient id="p" gradientUnits="userSpaceOnUse" x1="0" y1="130" x2="0" y2="226">{stops(PHONES)}</linearGradient>'
            f'<linearGradient id="b" gradientUnits="userSpaceOnUse" x1="170" y1="170" x2="238" y2="250">{stops(BILL)}</linearGradient>'
            '<clipPath id="c"><circle cx="200" cy="200" r="196"/></clipPath></defs>\n'
            f'  {back}<g{" clip-path=" + chr(34) + "url(#c)" + chr(34) if disc else ""}>{head}</g>\n</svg>\n')


def browser():
    for c in [r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe", r"C:\Program Files\Microsoft\Edge\Application\msedge.exe",
              *(shutil.which(n) or "" for n in ("msedge", "chromium", "google-chrome")), *glob.glob("/opt/pw-browsers/chromium-*/chrome-linux*/chrome")]:
        if c and Path(c).exists(): return c
    sys.exit("icons.py needs Edge or Chromium to draw the SVG")


def render(text, size=1024):
    with tempfile.TemporaryDirectory() as tmp:
        src, out = Path(tmp) / "in.html", Path(tmp) / "out.png"
        src.write_text(f"<style>body{{margin:0}}svg{{display:block}}</style>{text}", encoding="utf-8")
        subprocess.run([browser(), "--headless=new", "--no-sandbox", "--disable-gpu", f"--user-data-dir={tmp}/p", "--default-background-color=00000000",
                        f"--window-size={size},{size + 200}", f"--screenshot={out}", src.as_uri()], check=True, capture_output=True, timeout=120)
        return Image.open(out).convert("RGBA").crop((0, 0, size, size))


def png(im):
    b = io.BytesIO(); im.save(b, "PNG", optimize=True); return b.getvalue()


def write_ico(path, pics):
    """A PNG inside each entry, so a small icon is never scaled down from a big one."""
    sizes = sorted(pics); data = [png(pics[s]) for s in sizes]; off = 6 + 16 * len(sizes); entries = b""
    for s, d in zip(sizes, data):
        entries += struct.pack("<BBBBHHII", s % 256, s % 256, 0, 0, 1, 32, len(d), off); off += len(d)
    path.write_bytes(struct.pack("<HHH", 0, 1, len(sizes)) + entries + b"".join(data))


# ICNS entries by pixel size: macOS reads each type for the size it names.
ICNS = {16: ("icp4",), 32: ("icp5", "ic11"), 64: ("icp6", "ic12"), 128: ("ic07",), 256: ("ic08", "ic13"), 512: ("ic09", "ic14"), 1024: ("ic10",)}


def write_icns(path, pics):
    body = b""
    for s in sorted(pics):
        d = png(pics[s])
        for t in ICNS[s]: body += t.encode() + struct.pack(">I", len(d) + 8) + d
    path.write_bytes(b"icns" + struct.pack(">I", len(body) + 8) + body)


def android(mono):
    """The head at 0.22 dp a unit, its middle on the icon's middle: cups and band sit inside the safe circle, and the neck runs off the bottom."""
    def grad(s, x1, y1, x2, y2):
        items = "".join(f'<item android:offset="{o}" android:color="#FF{c[1:]}"/>' for o, c in s)
        return (f'\n            <aapt:attr name="android:fillColor"><gradient android:type="linear" android:startX="{x1}" android:startY="{y1}" '
                f'android:endX="{x2}" android:endY="{y2}">{items}</gradient></aapt:attr>\n        ')
    def path(d, fill=None, g=None, extra=""):
        a = f'android:fillColor="{fill}" ' if fill else ""
        return f'        <path {a}{extra}android:pathData="{d}"' + (f'>{grad(*g)}</path>' if g else "/>")
    dot = lambda x, y, r: f"M{x - r},{y} a{r},{r} 0 1,0 {2 * r},0 a{r},{r} 0 1,0 {-2 * r},0 Z"
    cup = lambda x: f"M{x + 18},126 h4 a18,18 0 0,1 18,18 v64 a18,18 0 0,1 -18,18 h-4 a18,18 0 0,1 -18,-18 v-64 a18,18 0 0,1 18,-18 Z"
    band = f'        <path android:strokeColor="{"#FF000000" if mono else "#FFFD4A22"}" android:strokeWidth="20" android:pathData="{BAND}"/>'
    if mono:
        parts = [band, path(f"{NECK} {dot(174, 140, 14)} {dot(226, 140, 14)} {BEAK}", "#FF000000", extra='android:fillType="evenOdd" '), path(BEAK, "#73000000"), path(cup(79), "#FF000000"), path(cup(281), "#FF000000")]
    else:
        parts = [band, path(NECK, g=(FEATHER, 108, 0, 296, 26)), f'        <group>\n        <clip-path android:pathData="{NECK}"/>\n{path(FACE, g=(CLAY, 108, 0, 296, 26))}\n        </group>', *(path(cup(x), g=(PHONES, 0, 130, 0, 226)) for x in (79, 281)),
                 *(path(dot(x, 140, 14), "#FF0E0B0A") for x in (174, 226)), *(path(dot(x - 4.5, 135, 4.2), "#FFFFFFFF") for x in (174, 226)), path(BEAK, g=(BILL, 170, 170, 238, 250))]
    return ('<?xml version="1.0" encoding="utf-8"?>\n<!-- The goose\'s portrait. Written by art/goose/icons.py; edit that, not this file. -->\n'
            '<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt"\n'
            '    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">\n'
            '    <group android:scaleX="0.22" android:scaleY="0.22" android:translateX="10" android:translateY="15.5">\n' + "\n".join(parts) + "\n    </group>\n</vector>\n")


def main():
    (ROOT / "art/ruru.svg").write_text(svg(), encoding="utf-8", newline="\n")
    (ROOT / "art/ruru-small.svg").write_text(svg(small=True), encoding="utf-8", newline="\n")
    res = ROOT / "app/android/src/main/res/drawable"
    (res / "ic_launcher_foreground.xml").write_text(android(False), encoding="utf-8", newline="\n")
    (res / "ic_launcher_monochrome.xml").write_text(android(True), encoding="utf-8", newline="\n")
    big, small = render(svg()), render(svg(small=True))
    def at(s): return (small if s <= 40 else big).resize((s, s), Image.LANCZOS)
    at(512).save(ROOT / "art/ruru.png", optimize=True)
    write_ico(ROOT / "art/ruru.ico", {s: at(s) for s in (16, 20, 24, 32, 40, 48, 64, 128, 256)})
    write_icns(ROOT / "art/ruru.icns", {s: at(s) if s < 1024 else big for s in ICNS})
    render(svg(disc=False)).convert("RGB").save(ROOT / "iosApp/Ruru/Assets.xcassets/AppIcon.appiconset/ruru-1024.png", optimize=True)
    setup = Image.new("RGBA", (264, 264), (*SETUP, 255)); setup.alpha_composite(big.resize((224, 224), Image.LANCZOS), (20, 20))
    setup.convert("RGB").save(ROOT / "packaging/windows/goose.bmp", format="BMP")


main()
