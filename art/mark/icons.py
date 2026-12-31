#!/usr/bin/env python3
"""The app's mark, a noise dial, as its icons: the same shapes as ui/AppMark.kt, in a 400 x 400 cell.

  art/ruru.svg                                  the mark
  art/ruru.png .ico .icns                       Linux, Windows, macOS
  art/web/mark-64.png, mark-180.png             the website's
  iosApp/.../ruru-1024.png                      opaque and square: iOS rounds the corners itself
  packaging/windows/mark.bmp                    264 x 264 on the setup's background
  app/android/.../ic_launcher_foreground.xml    and _monochrome.xml, inside the 72 dp safe circle

The files keep the name "ruru" because installed copies and the build look for it. Needs Pillow and Chromium or Edge. Usage:  python art/mark/icons.py
        python art/mark/icons.py --check    write nothing; exit 1 if the SVG or an Android vector is not what this gives
"""
import glob, io, math, os, shutil, struct, subprocess, sys, tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SETUP = (11, 12, 10)
# The dial runs 270 degrees clockwise from the lower left, as in the app, and stands at 7 of 10.
START, SWEEP, LEVEL = 135, 270, 0.7
RING, WIDTH, BEAD, Y = 112, 54, 42, 216
TRACK = "#5A4239"
BACK = ((0, "#4A1D10"), (1, "#120D0B"))
EMBER = ((0, "#FF7A4A"), (1, "#F03A12"))


def at(turn):
    a = math.radians(START + SWEEP * turn)
    return 200 + RING * math.cos(a), Y + RING * math.sin(a)


def arc(end):
    (x, y), (u, v) = at(0), at(end)
    return f"M{x:.2f},{y:.2f} A{RING},{RING} 0 {int(SWEEP * end > 180)} 1 {u:.2f},{v:.2f}"


def stops(s):
    return "".join(f'<stop offset="{o}" stop-color="{c}"/>' for o, c in s)


def svg(round=True, size=1024):
    x, y = at(LEVEL)
    line = f'fill="none" stroke-width="{WIDTH}" stroke-linecap="round"'
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{size}" height="{size}" viewBox="0 0 400 400">\n'
            "  <!-- The app's mark. Written by art/mark/icons.py; edit that, not this file. -->\n"
            f'  <defs><radialGradient id="d" gradientUnits="userSpaceOnUse" cx="200" cy="400" r="330">{stops(BACK)}</radialGradient>'
            f'<linearGradient id="e" gradientUnits="userSpaceOnUse" x1="60" y1="60" x2="300" y2="340">{stops(EMBER)}</linearGradient></defs>\n'
            f'  <rect width="400" height="400"{" rx=" + chr(34) + "88" + chr(34) if round else ""} fill="url(#d)"/>\n'
            f'  <path d="{arc(1)}" stroke="{TRACK}" {line}/>\n  <path d="{arc(LEVEL)}" stroke="url(#e)" {line}/>\n'
            f'  <circle cx="{x:.2f}" cy="{y:.2f}" r="{BEAD}" fill="#fff"/>\n</svg>\n')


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
    """The dial at 0.2 dp a unit with its middle on the icon's middle, so the ring and the bead sit inside the safe circle."""
    x, y = at(LEVEL)
    line = f'android:strokeWidth="{WIDTH}" android:strokeLineCap="round"'
    dot = f"M{x - BEAD:.2f},{y:.2f} a{BEAD},{BEAD} 0 1,0 {2 * BEAD},0 a{BEAD},{BEAD} 0 1,0 {-2 * BEAD},0 Z"
    if mono:
        lit, track, bead = 'android:strokeColor="#FF000000"/>', "#4D000000", "#FF000000"
    else:
        items = "".join(f'<item android:offset="{o}" android:color="#FF{c[1:]}"/>' for o, c in EMBER)
        lit = ('>\n            <aapt:attr name="android:strokeColor"><gradient android:type="linear" android:startX="60" android:startY="60" '
               f'android:endX="300" android:endY="340">{items}</gradient></aapt:attr>\n        </path>')
        track, bead = "#FF" + TRACK[1:], "#FFFFFFFF"
    return ('<?xml version="1.0" encoding="utf-8"?>\n<!-- The app\'s mark. Written by art/mark/icons.py; edit that, not this file. -->\n'
            '<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt"\n'
            '    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">\n'
            f'    <group android:scaleX="0.2" android:scaleY="0.2" android:translateX="14" android:translateY="{54 - (Y - 10) * .2:.1f}">\n'
            f'        <path {line} android:strokeColor="{track}" android:pathData="{arc(1)}"/>\n'
            f'        <path {line} android:pathData="{arc(LEVEL)}" {lit}\n'
            f'        <path android:fillColor="{bead}" android:pathData="{dot}"/>\n'
            "    </group>\n</vector>\n")


def vectors():
    res = "app/android/src/main/res/drawable/ic_launcher_"
    return {"art/ruru.svg": svg(), res + "foreground.xml": android(False), res + "monochrome.xml": android(True)}


def check():
    bad = [f for f, text in vectors().items() if (ROOT / f).read_text(encoding="utf-8") != text]
    if bad: sys.exit("not what icons.py gives (run: python art/mark/icons.py): " + ", ".join(bad))


def main():
    for f, text in vectors().items(): (ROOT / f).write_text(text, encoding="utf-8", newline="\n")
    big = render(svg())
    def px(s): return big.resize((s, s), Image.LANCZOS)
    px(512).save(ROOT / "art/ruru.png", optimize=True)
    write_ico(ROOT / "art/ruru.ico", {s: px(s) for s in (16, 20, 24, 32, 40, 48, 64, 128, 256)})
    write_icns(ROOT / "art/ruru.icns", {s: px(s) for s in ICNS})
    square = render(svg(round=False)).convert("RGB")
    square.save(ROOT / "iosApp/Ruru/Assets.xcassets/AppIcon.appiconset/ruru-1024.png", optimize=True)
    px(64).save(ROOT / "art/web/mark-64.png", optimize=True)
    square.resize((180, 180), Image.LANCZOS).save(ROOT / "art/web/mark-180.png", optimize=True)
    setup = Image.new("RGBA", (264, 264), (*SETUP, 255)); setup.alpha_composite(px(200), (32, 32))
    setup.convert("RGB").save(ROOT / "packaging/windows/mark.bmp", format="BMP")


if "--check" in sys.argv:
    check()
else:
    from PIL import Image
    main()
