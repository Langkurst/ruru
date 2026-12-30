#!/usr/bin/env python3
"""The still pictures of the goose on the dial (l0 to l10), made from the empty room (r0 to r10) and the first frame of the film.
They show before the film has loaded, and to people who turned motion off. Run after film.sh:  python3 site-src/stills.py disco-1
Also:  stills.py --asleep <png>  and  stills.py --icons <png>, from the two still pictures that come with the film."""
import sys
from pathlib import Path
from PIL import Image, ImageChops

NIGHT = Path(__file__).resolve().parents[1] / "site/img/night"


def asleep(png):
    """The picture beside "Why I made Ruru": the goose asleep on the quietest dial. The PNG is see-through and framed like the film."""
    room = Image.open(NIGHT / "r10.webp").convert("RGBA"); goose = Image.open(png).convert("RGBA")
    high = round(room.height * .5207); wide = round(high * goose.width / goose.height)
    room.alpha_composite(goose.resize((wide, high), Image.LANCZOS), (round((room.width - wide) / 2), round(room.height * .174)))
    cut = room.convert("RGB").crop((560, 30, 1360, 830)).resize((1000, 1000), Image.LANCZOS).crop((0, 70, 1000, 930))
    cut.save(NIGHT / "asleep.avif", quality=58, speed=3); cut.save(NIGHT / "asleep.webp", quality=78, method=6)


def icons(png):
    """The small head in the menu, the browser tab and on a phone's home screen, from the see-through head and neck picture."""
    head = Image.open(png).convert("RGBA"); box = head.getbbox(); side = box[2] - box[0]
    head = head.crop((box[0], max(0, box[1] - 12), box[2], max(0, box[1] - 12) + side))
    fade = Image.new("L", head.size, 255); edge = side // 7  # the neck fades out instead of ending in a straight cut
    for y in range(edge): fade.paste(round(255 * y / edge), (0, side - 1 - y, side, side - y))
    head.putalpha(ImageChops.multiply(head.getchannel("A"), fade))
    for n in (64, 180):
        head.resize((n, n), Image.LANCZOS).save(NIGHT.parent / f"owl-{n}.png", optimize=True)

if sys.argv[1] in ("--asleep", "--icons"):
    (asleep if sys.argv[1] == "--asleep" else icons)(sys.argv[2]); print("made", sys.argv[1][2:]); sys.exit()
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
