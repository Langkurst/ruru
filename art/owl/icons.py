#!/usr/bin/env python3
"""Every raster the Ruru owl needs, made from art/ruru.svg and art/ruru-small.svg (which art/owl/owl.py writes).

  art/ruru.png                                   512, transparent (the Linux icon)
  art/ruru.ico                                   16 20 24 32 40 48 64 128 256 (40 and under from the small owl)
  art/ruru.icns                                  16 32 64 128 256 512 1024 (32 and under from the small owl)
  iosApp/Ruru/Assets.xcassets/AppIcon.appiconset/ruru-1024.png   opaque 1024, night background
  packaging/windows/owl.bmp                      264 x 264 on the setup's night background
  art/web/owl-64.png (small owl), owl-180.png    and the same two in site/img/ (the build does not copy them)

Needs Pillow and Microsoft Edge (rendered headless, no window). Usage:  python art/owl/icons.py [--check-android]
Framing (kept from the owl before): the owl is 80 percent of the picture's width on transparent icons, 88 to 90 percent at 40 px and
under so it stays readable, 66 percent on the iOS icon (iOS rounds the corners itself), 79 percent on the setup picture, and
62 of the 108 dp on Android, which stays inside the 72 dp safe circle (checked here).
"""
import io
import shutil
import struct
import subprocess
import sys
import tempfile
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
NIGHT = (11, 12, 10)
RENDER = 2048


def edge():
    for c in (r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe", r"C:\Program Files\Microsoft\Edge\Application\msedge.exe",
              shutil.which("msedge"), shutil.which("microsoft-edge"), shutil.which("chromium"), shutil.which("google-chrome")):
        if c and Path(c).exists():
            return c
    sys.exit("icons.py needs Microsoft Edge (or Chromium) to render the SVG")


def render(svg, size=RENDER):
    """The SVG as a transparent RGBA picture, size x size."""
    with tempfile.TemporaryDirectory() as tmp:
        src = Path(tmp) / "in.svg"
        src.write_text(svg.read_text(encoding="utf-8").replace('width="1024" height="1024"', f'width="{size}" height="{size}"'), encoding="utf-8")
        out = Path(tmp) / "out.png"
        subprocess.run([edge(), "--headless=new", "--disable-gpu", f"--user-data-dir={Path(tmp) / 'profile'}", "--default-background-color=00000000",
                        f"--window-size={size},{size}", f"--screenshot={out}", src.as_uri()], check=True, capture_output=True, timeout=120)
        return Image.open(out).convert("RGBA")


def tight(im):
    """Cut a render to the owl itself (shadow included). The owl's width is always cup to cup, so scaling by the cut's width is stable."""
    box = im.getchannel("A").point(lambda v: 255 if v > 8 else 0).getbbox()
    return im.crop(box)


def place(owl, size, fraction, bg=None):
    """The owl scaled to `fraction` of `size` wide and centred on a size x size picture (transparent, or on `bg`)."""
    w = round(size * fraction)
    h = round(owl.height * w / owl.width)
    img = Image.new("RGBA", (size, size), (*bg, 255) if bg else (0, 0, 0, 0))
    scaled = owl.resize((w, h), Image.LANCZOS)
    img.alpha_composite(scaled, ((size - w) // 2, (size - h) // 2))
    return img


def make():
    big, small = tight(render(ROOT / "art/ruru.svg")), tight(render(ROOT / "art/ruru-small.svg"))

    def tr(size):
        """The transparent icon at one size: the small owl up to 40 px, the big one above."""
        if size <= 40:
            return place(small, size, 0.90 if size <= 32 else 0.84)
        return place(big, size, 0.80)

    ico_sizes = (16, 20, 24, 32, 40, 48, 64, 128, 256)
    pics = {s: tr(s) for s in ico_sizes}
    ico = ROOT / "art/ruru.ico"
    write_ico(ico, pics)
    place(big, 512, 0.80).save(ROOT / "art/ruru.png", optimize=True)
    write_icns(ROOT / "art/ruru.icns", {s: tr(s) for s in (16, 32, 64, 128, 256, 512, 1024)})
    ios = ROOT / "iosApp/Ruru/Assets.xcassets/AppIcon.appiconset/ruru-1024.png"
    place(big, 1024, 0.66, NIGHT).convert("RGB").save(ios, optimize=True)
    place(big, 264, 0.79, NIGHT).convert("RGB").save(ROOT / "packaging/windows/owl.bmp", format="BMP")
    for d in (ROOT / "art/web", ROOT / "site/img"):
        d.mkdir(parents=True, exist_ok=True)
        place(small, 64, 0.90).save(d / "owl-64.png", optimize=True)
        place(big, 180, 0.80).save(d / "owl-180.png", optimize=True)
    print("wrote art/ruru.png .ico .icns, the iOS icon, the setup picture, and owl-64 / owl-180 in art/web and site/img")


def png_bytes(im):
    b = io.BytesIO()
    im.save(b, "PNG", optimize=True)
    return b.getvalue()


def write_ico(path, pics):
    """An ICO with a PNG inside each entry (the same on every size, so a small icon is never scaled down from a big one)."""
    sizes = sorted(pics)
    data = [png_bytes(pics[s]) for s in sizes]
    head = struct.pack("<HHH", 0, 1, len(sizes))
    off = 6 + 16 * len(sizes)
    entries = b""
    for s, d in zip(sizes, data):
        entries += struct.pack("<BBBBHHII", 0 if s >= 256 else s, 0 if s >= 256 else s, 0, 0, 1, 32, len(d), off)
        off += len(d)
    path.write_bytes(head + entries + b"".join(data))


# ICNS PNG entries by pixel size: macOS reads each type for the size it names (icp4/5/6 are the old 16, 32, 64 pixel types)
ICNS_TYPES = {16: ("icp4",), 32: ("icp5", "ic11"), 64: ("icp6", "ic12"), 128: ("ic07",), 256: ("ic08", "ic13"), 512: ("ic09", "ic14"), 1024: ("ic10",)}


def write_icns(path, pics):
    body = b""
    for s in sorted(pics):
        d = png_bytes(pics[s])
        for t in ICNS_TYPES[s]:
            body += t.encode("ascii") + struct.pack(">I", len(d) + 8) + d
    path.write_bytes(b"icns" + struct.pack(">I", len(body) + 8) + body)


def check_android():
    """Everything of the owl must sit inside the adaptive icon's 72 dp safe circle (108 dp viewport, 54 dp from the middle to the edge of it)."""
    sys.path.insert(0, str(Path(__file__).parent))
    import owl as o
    big = render(ROOT / "art/ruru.svg", 1020)           # the SVG's own crop: 340 units across
    px_per_unit = 1020 / 340
    s = o.ANDROID_FRAME["width"] / 312.0                # dp per unit
    cy_owl = (83 + 376) / 2
    worst = 0.0
    a = big.getchannel("A")
    w, h = big.size
    px = a.load()
    for y in range(0, h, 2):
        for x in range(0, w, 2):
            if px[x, y] > 8:
                ux, uy = 30 + x / px_per_unit, 60 + y / px_per_unit            # back to the 400 cell
                dx, dy = (ux - 200) * s, (uy - cy_owl) * s
                worst = max(worst, (dx * dx + dy * dy) ** 0.5)
    print(f"Android: the farthest owl pixel is {worst:.1f} dp from the middle (safe circle radius 36 dp)")
    return worst <= 36.0


if __name__ == "__main__":
    if "--check-android" in sys.argv:
        sys.exit(0 if check_android() else 1)
    make()
