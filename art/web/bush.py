"""Draws the night bush behind and in front of the owl on the website's home page.

    python3 art/web/bush.py <folder>                 writes bush-back.svg and bush-front.svg
    node art/web/render.mjs <folder>                 renders them to PNG
    python3 art/web/bush.py --pack <folder> site/img   saves the AVIF and WebP files the page loads

Everything is made from
numbers here (ponga fronds, a low moon, a mossy branch), so there is no outside artwork in it.
The canvas is 860 x 760 page pixels: the lower left of the hero.
"""
import math
import random
import sys

W, H = 860, 760
LIGHT = (398, 338)  # the middle of the moon


def mix(a, b, t):
    t = max(0.0, min(1.0, t))
    pa = [int(a[i:i + 2], 16) for i in (1, 3, 5)]
    pb = [int(b[i:i + 2], 16) for i in (1, 3, 5)]
    return '#%02x%02x%02x' % tuple(round(x + (y - x) * t) for x, y in zip(pa, pb))


def bez(p0, p1, p2, t):
    u = 1 - t
    x = u * u * p0[0] + 2 * u * t * p1[0] + t * t * p2[0]
    y = u * u * p0[1] + 2 * u * t * p1[1] + t * t * p2[1]
    dx = 2 * u * (p1[0] - p0[0]) + 2 * t * (p2[0] - p1[0])
    dy = 2 * u * (p1[1] - p0[1]) + 2 * t * (p2[1] - p1[1])
    return x, y, math.atan2(dy, dx)


def blade(x, y, ang, length, width, droop):
    """One leaflet: a thin leaf with small teeth, bending a little towards the ground."""
    n = max(4, int(length / 9))
    up, down = [], []
    for i in range(n + 1):
        t = i / n
        a = ang + droop * t * t
        px = x + math.cos(a) * length * t
        py = y + math.sin(a) * length * t
        w = width * (1 - t) ** 0.7 * min(1, 0.45 + t * 5) * (1.0 if i % 2 else 0.62)
        nx, ny = -math.sin(a), math.cos(a)
        up.append((px + nx * w, py + ny * w))
        down.append((px - nx * w, py - ny * w))
    pts = up + down[::-1]
    return 'M' + 'L'.join('%.1f %.1f' % p for p in pts) + 'Z'


def frond(p0, p1, p2, size, base, lit, reach=330, n=30, seed=0):
    """A ponga frond along a curve. Leaflets near the light, on the side that faces it, take the lit colour."""
    rnd = random.Random(seed)
    out = []
    for i in range(2, n + 1):
        t = i / (n + 1)
        x, y, a = bez(p0, p1, p2, t)
        length = size * math.sin(math.pi * min(1, 0.16 + t * 0.84)) ** 0.75 * (1.08 - 0.45 * t)
        for side in (-1, 1):
            ang = a + side * (1.18 - 0.5 * t) + rnd.uniform(-0.05, 0.05)
            tipx, tipy = x + math.cos(ang) * length, y + math.sin(ang) * length
            d = math.hypot((x + tipx) / 2 - LIGHT[0], (y + tipy) / 2 - LIGHT[1])
            facing = max(0, math.cos(ang - math.atan2(LIGHT[1] - y, LIGHT[0] - x)))
            k = max(0, 1 - d / reach) * (0.35 + 0.65 * facing)
            out.append('<path d="%s" fill="%s"/>' % (blade(x, y, ang, length, 2.2 + size * 0.036, 0.35 * side * (1 if math.cos(a) > 0 else -1)), mix(base, lit, k)))
    pts = [bez(p0, p1, p2, i / 20)[:2] for i in range(21)]
    out.append('<path d="M%s" fill="none" stroke="%s" stroke-width="2.6" stroke-linecap="round"/>' % ('L'.join('%.1f %.1f' % p for p in pts), mix(base, lit, 0.18)))
    return ''.join(out)


def svg(body, defs=''):
    return '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %d %d" width="%d" height="%d"><defs>%s</defs>%s</svg>' % (W, H, W, H, defs, body)


def back():
    mx, my = LIGHT
    defs = (
        '<radialGradient id="moon" gradientUnits="userSpaceOnUse" cx="%d" cy="%d" r="300"><stop offset="0" stop-color="#FBE29A"/>'
        '<stop offset=".42" stop-color="#F0BE4C"/><stop offset=".78" stop-color="#DE8A2A"/><stop offset="1" stop-color="#C4591F"/></radialGradient>'
        '<radialGradient id="glow" gradientUnits="userSpaceOnUse" cx="%d" cy="%d" r="430"><stop offset="0" stop-color="#E8A33A" stop-opacity=".42"/>'
        '<stop offset=".5" stop-color="#B8651F" stop-opacity=".15"/><stop offset="1" stop-color="#7A3E12" stop-opacity="0"/></radialGradient>'
    ) % (mx + 40, my - 70, mx, my)
    o = ['<rect width="%d" height="%d" fill="url(#glow)"/>' % (W, H)]
    far, farlit = '#2b2819', '#c08a32'
    for k, (a, b, c, s) in enumerate([
        ((-60, 420), (60, 150), (250, 40), 120), ((-40, 640), (30, 330), (150, 170), 120),
        ((760, 760), (720, 500), (600, 330), 118), ((820, 740), (800, 560), (742, 430), 84), ((560, 780), (640, 560), (800, 500), 96),
    ]):
        o.append(frond(a, b, c, s, far, farlit, 420, 28, k))
    o.append('<circle cx="%d" cy="%d" r="276" fill="url(#moon)"/>' % (mx, my))
    # Three thin clouds across the moon, in the night's own colour.
    for cx, cy, rx, ry, op in ((250, 214, 150, 5, .30), (470, 246, 120, 4, .24), (520, 470, 130, 6, .28)):
        o.append('<ellipse cx="%d" cy="%d" rx="%d" ry="%d" fill="#6b3413" opacity="%s"/>' % (cx, cy, rx, ry, op))
    near, nearlit = '#15130b', '#b0641c'
    for k, (a, b, c, s) in enumerate([
        ((-70, 330), (90, 90), (330, 128), 104), ((-80, 560), (40, 330), (190, 250), 104),
        ((716, 730), (716, 420), (548, 216), 84), ((640, 770), (628, 560), (632, 440), 56),
    ]):
        o.append(frond(a, b, c, s, near, nearlit, 260, 30, 20 + k))
    return svg(''.join(o), defs)


def front():
    defs = (
        '<linearGradient id="wood" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#7a4a1d"/><stop offset=".16" stop-color="#4a2f17"/>'
        '<stop offset=".55" stop-color="#241a0f"/><stop offset="1" stop-color="#100d08"/></linearGradient>'
    )
    o = ['<path d="M-20 640C90 622 190 634 300 628S520 612 640 630C720 640 790 626 862 596L864 606C800 646 730 664 640 670C520 678 420 668 300 676S80 684 -20 700Z" fill="url(#wood)"/>']
    o.append('<path d="M652 634C690 648 742 664 790 700L782 706C738 680 690 668 640 664Z" fill="url(#wood)"/>')
    rnd = random.Random(7)
    # Moss along the top of the branch: short tufts, brighter under the light.
    x = -10
    while x < 690:
        y = 636 + 6 * math.sin(x / 90) - (6 if 420 < x < 600 else 0)
        k = max(0, 1 - abs(x - LIGHT[0]) / 330)
        h = rnd.uniform(5, 13)
        o.append('<path d="M%.1f %.1fq%.1f %.1f %.1f %.1fq%.1f %.1f %.1f %.1fZ" fill="%s"/>' % (x, y + 4, 2, -h, 5, -h - 2, 2, h, 5, h + 2, mix('#2a2a14', '#a8882e', k * rnd.uniform(.4, 1))))
        x += rnd.uniform(4, 8)
    base, lit = '#100f0a', '#8a6420'
    for k, (a, b, c, s) in enumerate([
        ((-60, 800), (70, 640), (230, 660), 104), ((-90, 720), (10, 560), (96, 520), 92), ((400, 830), (480, 700), (610, 706), 84), ((250, 830), (330, 720), (470, 728), 74),
    ]):
        o.append(frond(a, b, c, s, base, lit, 460, 26, 40 + k))
    return svg(''.join(o), defs)


def pack(src, out):
    """PNG (from render.mjs) to the two sizes the page uses: AVIF, and one WebP for browsers without it."""
    from PIL import Image
    for name in ('back', 'front'):
        full = Image.open('%s/bush-%s.png' % (src, name)).convert('RGBA')
        for width in (860, 1720):
            im = full if width == full.width else full.resize((width, round(full.height * width / full.width)), Image.LANCZOS)
            im.save('%s/bush-%s-%d.avif' % (out, name, width), quality=52, speed=4)
            if width == 860:
                im.save('%s/bush-%s-%d.webp' % (out, name, width), quality=70, method=6)


if __name__ == '__main__':
    if sys.argv[1] == '--pack':
        pack(sys.argv[2], sys.argv[3])
    else:
        for name, make in (('back', back), ('front', front)):
            with open('%s/bush-%s.svg' % (sys.argv[1], name), 'w', encoding='utf-8', newline='\n') as f:
                f.write(make())
