#!/usr/bin/env python3
"""The still pictures of the goose on the dial (l0 to l10), made from the empty room (r0 to r10) and the first frame of the film.
They show before the film has loaded, and to people who turned motion off. Run after film.sh:  python3 site-src/stills.py disco-1"""
import sys
from pathlib import Path
from PIL import Image, ImageChops

NIGHT = Path(__file__).resolve().parents[1] / "site/img/night"
two = Image.open(NIGHT / f"{sys.argv[1]}.webp").convert("RGB")
w, h = two.width, two.height // 2
light, solid = two.crop((0, 0, w, h)), two.crop((0, h, w, 2 * h)).convert("L")
for n in range(11):
    # The same place, size and brightness as the canvas has in night.css and film.js.
    for kind, qa, qw in (("", 62, 82), ("-m", 60, 80)):
        room = Image.open(NIGHT / f"r{n}{kind}.webp").convert("RGB")
        high = round(room.height * .5207); wide = round(high * w / h); at = (round((room.width - wide) / 2), round(room.height * .174))
        goose = light.resize((wide, high), Image.LANCZOS).point(lambda v: round(v * (.8 + .02 * n)))
        hole = solid.resize((wide, high), Image.LANCZOS)
        behind = room.crop((*at, at[0] + wide, at[1] + high))
        lit = Image.composite(Image.new("RGB", behind.size), behind, hole)  # the room, darkened where the goose stands
        room.paste(ImageChops.add(lit, goose), at)
        room.save(NIGHT / f"l{n}{kind}.avif", quality=qa, speed=3); room.save(NIGHT / f"l{n}{kind}.webp", quality=qw, method=6)
print("made l0 to l10 for both sizes")
