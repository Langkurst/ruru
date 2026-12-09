#!/usr/bin/env python3
"""The Ruru owl: one geometry, every vector output.

The design was made in AniCraft (the shapes, colours and draw order are the approved ones).
This file holds that geometry once, in a 400 x 400 cell with the owl centred at x = 200, and writes:

  art/ruru.svg                 the big owl (awake), gradients as SVG gradients
  art/ruru-small.svg           the small owl, for 40 px and under
  art/web/favicon.svg          a copy of the small owl
  site/img/favicon.svg         the same, where the website serves it
  site-src/pages/_owl.html     the animated owl for the website's home page (an inline SVG, see site/owl.js)
  app/android/.../ic_launcher_foreground.xml and ic_launcher_monochrome.xml
  art/owl/ruru-owl.anicraft    the editable AniCraft document, when AniCraft is installed (--anicraft)

Usage:  python art/owl/owl.py            write everything except the AniCraft document
        python art/owl/owl.py --anicraft also write art/owl/ruru-owl.anicraft through the AniCraft CLI
        python art/owl/owl.py --check    write nothing; exit 1 if a committed file is not what this gives

The small owl (drawn at 40 px or less) leaves out the crown speckles, chest chevrons, wing spots, the second glint
and the band highlight, and draws eye lines and brows 1.5 times as thick.
Raster icons (png, ico, icns, iOS, Windows setup picture, website pngs) are made from these SVGs by art/owl/icons.py.
"""
import json
import math
import os
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

MASK = "#62402A"
BROW = "#F4E4C6"
INK = "#24140B"
LINE_GOLD = "#EDB540"
EYE_R = 40            # iris radius
EYE_X = 46            # eye centre, from the owl's middle line
EYE_Y = 198


# ---------------------------------------------------------------- the geometry: a list of shapes

class Grad:
    """A gradient the way AniCraft sets it: centred on the shape's box (the box of its path points), moved, scaled."""

    def __init__(self, kind, stops, focal=None, **tf):
        self.kind, self.stops, self.focal, self.tf = kind, stops, focal, tf

    def key(self):
        return (self.kind, tuple(self.stops), self.focal, tuple(sorted((k, str(v)) for k, v in self.tf.items())))


def ell(cx, cy, w, h, fill, part, side=0):
    return {"k": "ell", "cx": cx, "cy": cy, "w": w, "h": h, "fill": fill, "part": part, "side": side}


def shape(d, fill, part, side=0, stroke=None):
    return {"k": "path", "d": d, "fill": fill, "part": part, "side": side, "stroke": stroke}


def rect(x, y, w, h, r, fill, part, side=0):
    return {"k": "rect", "x": x, "y": y, "w": w, "h": h, "r": r, "fill": fill, "part": part, "side": side}


def line(d, color, w, part, side=0):
    return {"k": "line", "d": d, "color": color, "w": w, "part": part, "side": side}


def shadow(cx, oy):
    return [ell(cx, oy + 366, 196, 20, "#0000004D", "shadow")]


def body(cx, oy):
    y = lambda v: oy + v
    g = Grad("radial", [(0, "#BC8150"), (0.55, "#8A5532"), (1, "#5E361D")], focal=-0.45, scale=1.25, move=[-26, -46])
    return [shape(f"M {cx},{y(94)} C {cx + 88},{y(94)} {cx + 122},{y(156)} {cx + 122},{y(232)} C {cx + 122},{y(306)} {cx + 80},{y(354)} {cx},{y(354)} "
                  f"C {cx - 80},{y(354)} {cx - 122},{y(306)} {cx - 122},{y(232)} C {cx - 122},{y(156)} {cx - 88},{y(94)} {cx},{y(94)} Z", g, "body")]


def speckles(cx, oy):
    return [ell(cx + dx, oy + dy, 2 * r, 2 * r, "#D7AE7E99", "speck")
            for dx, dy, r in ((-56, 128, 4), (-28, 112, 3.5), (0, 106, 3.5), (28, 112, 3.5), (56, 128, 4), (-82, 156, 3.5), (82, 156, 3.5))]


def chest(cx, oy):
    y = lambda v: oy + v
    g = Grad("linear", [(0, "#F5E3C0"), (1, "#DDBF90")], rotate=90)
    return [shape(f"M {cx},{y(240)} C {cx + 58},{y(240)} {cx + 82},{y(280)} {cx + 78},{y(312)} C {cx + 72},{y(344)} {cx + 40},{y(350)} {cx},{y(350)} "
                  f"C {cx - 40},{y(350)} {cx - 72},{y(344)} {cx - 78},{y(312)} C {cx - 82},{y(280)} {cx - 58},{y(240)} {cx},{y(240)} Z", g, "chest")]


def chevrons(cx, oy):
    out = []
    for yy, xs in ((280, (-22, 22)), (306, (-42, 0, 42))):
        for dx in xs:
            x0, y0 = cx + dx, oy + yy
            out.append(line(f"M {x0 - 7},{y0 - 3} L {x0},{y0 + 3} L {x0 + 7},{y0 - 3}", "#BE8B5A", 4, "chev"))
    return out


def wing(cx, oy, s):
    y = lambda v: oy + v
    g = Grad("linear", [(0, "#7A4A2A"), (1, "#4E2C17")], rotate=90)
    return [shape(f"M {cx + s * 116},{y(214)} C {cx + s * 140},{y(256)} {cx + s * 128},{y(312)} {cx + s * 92},{y(336)} "
                  f"C {cx + s * 104},{y(296)} {cx + s * 106},{y(254)} {cx + s * 116},{y(214)} Z", g, "wing", s)]


def wing_spots(cx, oy, s):
    return [ell(cx + s * dx, oy + dy, 7, 8, "#D8B588", "wspot", s) for dx, dy in ((120, 256), (116, 286))]


def toes(cx, oy, s):
    return [ell(cx + s * 32 + t, oy + 354, 14, 13, "#E8AE40", "toe", s) for t in (-10, 0, 10)]


def mask(cx, oy, s):
    return [ell(cx + s * EYE_X, oy + EYE_Y, 108, 104, MASK, "mask", s)]


def eye_open(cx, oy, s, gx=0, small=False):
    x, ey = cx + s * EYE_X, oy + EYE_Y
    g = Grad("radial", [(0, "#FFE98F"), (0.6, "#F6C03E"), (1, "#DC8E1E")], focal=-0.3)
    out = [ell(x, ey, 2 * EYE_R, 2 * EYE_R, g, "iris", s),
           ell(x + gx, ey + 3, 54, 54, "#17100B", "pupil", s),
           ell(x + gx - 10, ey - 9, 18, 18, "#FFFFFF", "glint", s)]
    if not small:
        out.append(ell(x + gx + 11, ey + 12, 7, 7, "#FFFFFFD0", "glint2", s))
    return out


def eye_lid(cx, oy, s, lid, small=False):
    """The lid: a lens in the mask colour over the top of the eye, its lower edge `lid` units above the eye's centre."""
    x, ey = cx + s * EYE_X, oy + EYE_Y
    cw = (EYE_R * EYE_R - lid * lid) ** 0.5 - 1
    return [shape(f"M {x - 44},{ey - lid} Q {x},{ey - lid + 6} {x + 44},{ey - lid} Q {x},{ey - 84} {x - 44},{ey - lid} Z", MASK, "lid", s),
            line(f"M {x - cw},{ey - lid + 1} Q {x},{ey - lid + 5} {x + cw},{ey - lid + 1}", INK, 6 if small else 4, "lidline", s)]


def eye_closed(cx, oy, s, small=False):
    x, ey = cx + s * EYE_X, oy + EYE_Y
    return [line(f"M {x - 26},{ey + 2} Q {x},{ey + 18} {x + 26},{ey + 2}", LINE_GOLD, 9 if small else 6, "closed", s)]


def eye_happy(cx, oy, s, small=False):
    x, ey = cx + s * EYE_X, oy + EYE_Y
    return [line(f"M {x - 25},{ey + 9} Q {x},{ey - 15} {x + 25},{ey + 9}", LINE_GOLD, 9 if small else 6, "happy", s)]


def brow(cx, oy, s, lift, small=False):
    b = oy + lift
    return [shape(f"M {cx + s * 100},{b + 158} Q {cx + s * 60},{b + 124} {cx + s * 10},{b + 150} Q {cx + s * 58},{b + 136} {cx + s * 100},{b + 158} Z",
                  BROW, "brow", s, stroke=(BROW, 3) if small else None)]


def bridge(cx, oy):
    y = lambda v: oy + v
    return [shape(f"M {cx - 7},{y(158)} Q {cx},{y(153)} {cx + 7},{y(158)} L {cx + 3},{y(206)} L {cx - 3},{y(206)} Z", BROW, "bridge")]


def beak(cx, oy):
    y = lambda v: oy + v
    g = Grad("linear", [(0, "#F4BE52"), (1, "#CC852C")], rotate=90)
    return [shape(f"M {cx - 9},{y(212)} Q {cx},{y(207)} {cx + 9},{y(212)} Q {cx + 5},{y(225)} {cx},{y(232)} Q {cx - 5},{y(225)} {cx - 9},{y(212)} Z", g, "beak")]


def blush(cx, oy, s, strong=False):
    return [ell(cx + s * 80, oy + 250, 30, 14, "#FF9A8A99" if strong else "#FF9A8A55", "blush", s)]


def band(cx, oy):
    y = lambda v: oy + v
    return [line(f"M {cx - 126},{y(214)} C {cx - 130},{y(52)} {cx + 130},{y(52)} {cx + 126},{y(214)}", "#26262A", 18, "band")]


def band_highlight(cx, oy):
    y = lambda v: oy + v
    return [line(f"M {cx - 112},{y(156)} C {cx - 104},{y(74)} {cx + 104},{y(74)} {cx + 112},{y(156)}", "#4A4A52", 3, "bandhl")]


def cup(cx, oy, s):
    x, y = cx + s * 128, lambda v: oy + v
    g = Grad("linear", [(0, "#3C3C43"), (1, "#18181B")], rotate=90)
    return [rect(x - 28, y(168), 56, 94, 28, g, "cup", s),
            rect(x - 18 + s * 3, y(180), 36, 70, 18, "#2F2F35", "cupin", s),
            ell(x + s * 6, y(215), 12, 12, "#F2B33D", "dot", s)]


# lid distances and brow lifts per mood (owl3.py): the aware right lid sits 24 units above the eye's centre
LIFT = {"awake": (-4, -4), "aware": (-14, 0), "quiet": (2, 2), "happy": (-8, -8)}


def owl(cx, oy, expr, small=False):
    """One owl in one expression: awake, aware, quiet or happy. Same shapes, same order as the approved design."""
    ops = shadow(cx, oy) + body(cx, oy)
    if not small:
        ops += speckles(cx, oy)
    ops += chest(cx, oy)
    if not small:
        ops += chevrons(cx, oy)
    for s in (-1, 1):
        ops += wing(cx, oy, s)
        if not small:
            ops += wing_spots(cx, oy, s)
    for s in (-1, 1):
        ops += toes(cx, oy, s)
    for s in (-1, 1):
        ops += mask(cx, oy, s)
    for s in (-1, 1):
        if expr in ("awake", "aware"):
            gx = 9 if expr == "aware" else 0
            ops += eye_open(cx, oy, s, gx, small)
            lid = 99 if (expr == "awake" or s == -1) else 24
            if lid < EYE_R:
                ops += eye_lid(cx, oy, s, lid, small)
        elif expr == "quiet":
            ops += eye_closed(cx, oy, s, small)
        else:
            ops += eye_happy(cx, oy, s, small)
    lift = LIFT[expr]
    for s, d in ((-1, lift[0]), (1, lift[1])):
        ops += brow(cx, oy, s, d, small)
    ops += bridge(cx, oy) + beak(cx, oy)
    for s in (-1, 1):
        ops += blush(cx, oy, s, expr == "happy")
    ops += band(cx, oy)
    if not small:
        ops += band_highlight(cx, oy)
    for s in (-1, 1):
        ops += cup(cx, oy, s)
    return ops


# ---------------------------------------------------------------- helpers shared by the writers

def num(n):
    s = f"{n:.3f}".rstrip("0").rstrip(".")
    return "0" if s in ("-0", "") else s


def split_alpha(c):
    """'#RRGGBB' or '#RRGGBBAA' -> ('#rrggbb', alpha 0..1)."""
    c = c.lstrip("#")
    return "#" + c[:6].lower(), (int(c[6:8], 16) / 255 if len(c) == 8 else 1.0)


def path_points(d):
    n = [float(v) for v in re.findall(r"-?\d+(?:\.\d+)?", d)]
    return list(zip(n[0::2], n[1::2]))


def bbox(op):
    """The box AniCraft centres a gradient on: ellipse and rect boxes, and the box of every point of a path (control points too)."""
    k = op["k"]
    if k == "ell":
        return op["cx"] - op["w"] / 2, op["cy"] - op["h"] / 2, op["cx"] + op["w"] / 2, op["cy"] + op["h"] / 2
    if k == "rect":
        return op["x"], op["y"], op["x"] + op["w"], op["y"] + op["h"]
    pts = path_points(op["d"])
    xs, ys = [p[0] for p in pts], [p[1] for p in pts]
    return min(xs), min(ys), max(xs), max(ys)


def grad_geometry(op):
    """The gradient in the shape's own coordinates, as AniCraft draws it (checked against its own SVG export)."""
    g = op["fill"]
    x0, y0, x1, y1 = bbox(op)
    w, h = x1 - x0, y1 - y0
    mx, my = g.tf.get("move", [0, 0])
    cx, cy = (x0 + x1) / 2 + mx, (y0 + y1) / 2 + my
    if g.kind == "radial":
        r = max(w, h) / 2 * g.tf.get("scale", 1)
        fx = cx + (g.focal or 0) * r
        return {"cx": cx, "cy": cy, "r": r, "fx": fx, "fy": cy}
    return {"x1": cx, "y1": cy - w / 2, "x2": cx, "y2": cy + w / 2}      # rotate=90: top to bottom, as long as the box is wide


class Defs:
    """Collects gradients once each, under short ids."""

    def __init__(self, prefix):
        self.prefix, self.items, self.ids = prefix, [], {}

    def add(self, op):
        g, geo = op["fill"], grad_geometry(op)
        key = (g.key(), tuple(sorted((k, round(v, 3)) for k, v in geo.items())))
        if key not in self.ids:
            i = f"{self.prefix}{len(self.ids)}"
            self.ids[key] = i
            stops = "".join(f'<stop offset="{num(o)}" stop-color="{split_alpha(c)[0]}"/>' for o, c in g.stops)
            a = " ".join(f'{k}="{num(v)}"' for k, v in geo.items())
            tag = "radialGradient" if g.kind == "radial" else "linearGradient"
            self.items.append(f'<{tag} id="{i}" gradientUnits="userSpaceOnUse" {a}>{stops}</{tag}>')
        return self.ids[key]


def paint_attr(fill, defs, op, name="fill"):
    if isinstance(fill, Grad):
        return f'{name}="url(#{defs.add(op)})"'
    c, a = split_alpha(fill)
    return f'{name}="{c}"' + (f' {name}-opacity="{num(a)}"' if a < 1 else "")


def svg_el(op, defs, cls=None):
    c = f' class="{cls}"' if cls else ""
    k = op["k"]
    if k == "ell":
        if op["w"] == op["h"]:
            geo = f'<circle{c} cx="{num(op["cx"])}" cy="{num(op["cy"])}" r="{num(op["w"] / 2)}" '
        else:
            geo = f'<ellipse{c} cx="{num(op["cx"])}" cy="{num(op["cy"])}" rx="{num(op["w"] / 2)}" ry="{num(op["h"] / 2)}" '
        return geo + paint_attr(op["fill"], defs, op) + "/>"
    if k == "rect":
        return (f'<rect{c} x="{num(op["x"])}" y="{num(op["y"])}" width="{num(op["w"])}" height="{num(op["h"])}" rx="{num(op["r"])}" '
                + paint_attr(op["fill"], defs, op) + "/>")
    if k == "path":
        extra = ""
        if op.get("stroke"):
            sc, sw = op["stroke"]
            extra = f' stroke="{sc.lower()}" stroke-width="{num(sw)}" stroke-linejoin="round"'
        return f'<path{c} d="{op["d"]}" ' + paint_attr(op["fill"], defs, op) + extra + "/>"
    col, a = split_alpha(op["color"])
    return f'<path{c} d="{op["d"]}" fill="none" stroke="{col}" stroke-width="{num(op["w"])}" stroke-linecap="round"/>'


def static_svg(expr, small):
    defs = Defs("g")
    els = [svg_el(op, defs) for op in owl(200, 0, expr, small)]
    title = "Ruru, small" if small else "Ruru"
    return ("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"30 60 340 340\" width=\"1024\" height=\"1024\">\n"
            f"  <!-- {title}: the owl with headphones. Written by art/owl/owl.py; edit that, not this file. -->\n"
            "  <defs>\n    " + "\n    ".join(defs.items) + "\n  </defs>\n  " + "\n  ".join(els) + "\n</svg>\n")


# ---------------------------------------------------------------- the website's animated owl

def web_markup():
    """The owl as one inline SVG with the moving parts in groups. Poses and motion are in site/styles.css, switching in site/owl.js.
    Every pose is drawn from the same shapes as the still owl; the classes only say what moves."""
    cx, oy = 200, 0
    defs = Defs("og")
    el = lambda op, cls=None: svg_el(op, defs, cls)
    out = []
    out += [el(op, "o-sh") for op in shadow(cx, oy)]
    out.append('<g class="o-bob"><g class="o-sway"><g class="o-br">')
    for op in body(cx, oy) + speckles(cx, oy) + chest(cx, oy) + chevrons(cx, oy):
        out.append(el(op))
    for s in (-1, 1):
        for op in wing(cx, oy, s) + wing_spots(cx, oy, s):
            out.append(el(op))
    for s in (-1, 1):
        for op in toes(cx, oy, s):
            out.append(el(op))
    for s in (-1, 1):
        for op in mask(cx, oy, s):
            out.append(el(op))
    clips = []
    for s in (-1, 1):
        side = "l" if s == -1 else "r"
        x, ey = cx + s * EYE_X, oy + EYE_Y
        clips.append(f'<clipPath id="oc{side}"><circle cx="{x}" cy="{ey}" r="{EYE_R + 0.5}"/></clipPath>')
        out.append('<g class="o-op">')
        iris, pupil, glint, glint2 = eye_open(cx, oy, s, 0, False)
        out.append(el(iris))
        out.append('<g class="o-gz">' + el(pupil) + el(glint) + el(glint2) + "</g>")
        out.append(f'<g clip-path="url(#oc{side})"><g class="o-ld o-ld-{side}">' + "".join(el(op) for op in eye_lid(cx, oy, s, 24, False)) + "</g></g>")
        out.append("</g>")
        out += [el(op, "o-cl") for op in eye_closed(cx, oy, s, False)]
    for s in (-1, 1):
        side = "l" if s == -1 else "r"
        out.append(f'<g class="o-bw o-bw-{side}"><g class="o-bi">' + "".join(el(op) for op in brow(cx, oy, s, 0, False)) + "</g></g>")
    for op in bridge(cx, oy) + beak(cx, oy):
        out.append(el(op))
    for s in (-1, 1):
        for op in blush(cx, oy, s):
            out.append(el(op))
    for op in band(cx, oy) + band_highlight(cx, oy):
        out.append(el(op))
    for s in (-1, 1):
        for op in cup(cx, oy, s):
            out.append(el(op, "o-dot") if op["part"] == "dot" else el(op))
    out.append("</g></g></g>")
    # the still pose a visitor gets without the script is the quiet one, which is also the demo's first mode
    return ('<svg class="owl" data-mode="awake" viewBox="0 0 400 400" width="300" height="300" aria-hidden="true" focusable="false">\n'
            "<defs>" + "".join(defs.items) + "".join(clips) + "</defs>\n" + "\n".join(out) + "\n</svg>\n")


# ---------------------------------------------------------------- Android vector drawables

ANDROID_FRAME = {"width": 64.0, "centre": (54.0, 54.0)}        # dp: the owl's width in the 108 viewport (the 72 dp safe circle is checked by icons.py)


def a_color(c):
    col, a = split_alpha(c)
    return "#%02X%s" % (round(a * 255), col[1:].upper())


def a_ellipse(cx, cy, rx, ry):
    return f"M{num(cx - rx)},{num(cy)} a{num(rx)},{num(ry)} 0 1,0 {num(2 * rx)},0 a{num(rx)},{num(ry)} 0 1,0 {num(-2 * rx)},0 Z"


def a_rrect(x, y, w, h, r):
    return (f"M{num(x + r)},{num(y)} H{num(x + w - r)} A{num(r)},{num(r)} 0 0,1 {num(x + w)},{num(y + r)} V{num(y + h - r)} "
            f"A{num(r)},{num(r)} 0 0,1 {num(x + w - r)},{num(y + h)} H{num(x + r)} A{num(r)},{num(r)} 0 0,1 {num(x)},{num(y + h - r)} "
            f"V{num(y + r)} A{num(r)},{num(r)} 0 0,1 {num(x + r)},{num(y)} Z")


def a_data(op):
    if op["k"] == "ell":
        return a_ellipse(op["cx"], op["cy"], op["w"] / 2, op["h"] / 2)
    if op["k"] == "rect":
        return a_rrect(op["x"], op["y"], op["w"], op["h"], op["r"])
    return re.sub(r"\s+", " ", op["d"].replace(",", ",")).strip()


def a_gradient(op):
    g, geo = op["fill"], grad_geometry(op)
    if g.kind == "radial":
        # Android's radial gradient has no focal point: centre it on the bright spot and reach the far side of the circle.
        r = geo["r"] + abs(geo["fx"] - geo["cx"])
        head = f'android:type="radial" android:centerX="{num(geo["fx"])}" android:centerY="{num(geo["fy"])}" android:gradientRadius="{num(r)}"'
    else:
        head = (f'android:type="linear" android:startX="{num(geo["x1"])}" android:startY="{num(geo["y1"])}" '
                f'android:endX="{num(geo["x2"])}" android:endY="{num(geo["y2"])}"')
    items = "".join(f'<item android:offset="{num(o)}" android:color="{a_color(c)}"/>' for o, c in g.stops)
    return f"<gradient {head}>{items}</gradient>"


def a_path(op, indent):
    pad = " " * indent
    k = op["k"]
    if k == "line":
        return (f'{pad}<path android:strokeColor="{a_color(op["color"])}" android:strokeWidth="{num(op["w"])}" android:strokeLineCap="round" '
                f'android:strokeLineJoin="round" android:pathData="{a_data(op)}"/>')
    extra = ""
    if op.get("stroke"):
        extra = f' android:strokeColor="{a_color(op["stroke"][0])}" android:strokeWidth="{num(op["stroke"][1])}" android:strokeLineJoin="round"'
    if isinstance(op["fill"], Grad):
        return (f'{pad}<path android:pathData="{a_data(op)}"{extra}>\n{pad}    <aapt:attr name="android:fillColor">{a_gradient(op)}</aapt:attr>\n{pad}</path>')
    return f'{pad}<path android:fillColor="{a_color(op["fill"])}" android:pathData="{a_data(op)}"{extra}/>'


def android_group():
    s = ANDROID_FRAME["width"] / 312.0                                  # the owl, cups to cups, is 312 units wide
    cy_owl = (83 + 376) / 2                                              # from the band's top to the shadow's foot
    tx, ty = ANDROID_FRAME["centre"][0] - 200 * s, ANDROID_FRAME["centre"][1] - cy_owl * s
    return s, tx, ty


def android_foreground():
    s, tx, ty = android_group()
    body_ops = owl(200, 0, "awake", small=False)
    lines = [a_path(op, 8) for op in body_ops]
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            "<!-- The Ruru owl (art/ruru.svg) inside the adaptive icon's 72dp safe circle: the whole owl, cups and feet included, is about "
            f"{num(ANDROID_FRAME['width'])} of the 108dp viewport wide, centred.\n     Written by art/owl/owl.py; edit that, not this file. -->\n"
            '<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt"\n'
            '    android:width="108dp" android:height="108dp"\n'
            '    android:viewportWidth="108" android:viewportHeight="108">\n'
            f'    <group android:scaleX="{num(s)}" android:scaleY="{num(s)}" android:translateX="{num(tx)}" android:translateY="{num(ty)}">\n'
            + "\n".join(lines) + "\n    </group>\n</vector>\n")


def android_monochrome():
    """One colour: the owl's silhouette (body, wings, feet, band, cups) with the eyes cut out and a dot in each, and the belly at
    two fifths of the strength so the owl keeps its shape in a themed icon."""
    s, tx, ty = android_group()
    ops = owl(200, 0, "awake", small=True)
    by = {}
    for op in ops:
        by.setdefault(op["part"], []).append(op)
    black, belly = "#FF000000", "#66000000"
    irises = [a_data(op) for op in by["iris"]]
    holes = " ".join([a_data(by["body"][0]), a_data(by["chest"][0])] + irises)      # the belly and the eyes are holes in the body
    parts = [f'        <path android:fillColor="{black}" android:fillType="evenOdd" android:pathData="{holes}"/>']
    for p in ("wing", "toe"):
        for op in by[p]:
            parts.append(f'        <path android:fillColor="{black}" android:pathData="{a_data(op)}"/>')
    parts.append(f'        <path android:fillColor="{black}" android:pathData="{a_data(by["pupil"][0])} {a_data(by["pupil"][1])}"/>')
    parts.append(f'        <path android:fillColor="{belly}" android:pathData="{a_data(by["chest"][0])}"/>')
    for p in ("band",):
        for op in by[p]:
            parts.append(f'        <path android:strokeColor="{black}" android:strokeWidth="{num(op["w"])}" android:strokeLineCap="round" '
                         f'android:strokeLineJoin="round" android:pathData="{a_data(op)}"/>')
    parts.append(f'        <path android:fillColor="{black}" android:pathData="' + " ".join(a_data(op) for op in by["cup"]) + '"/>')
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            "<!-- Themed-icon layer: a one-colour owl (art/ruru-small.svg's shapes), in the same place as the full-colour layer.\n"
            "     Written by art/owl/owl.py; edit that, not this file. -->\n"
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            '    android:width="108dp" android:height="108dp"\n'
            '    android:viewportWidth="108" android:viewportHeight="108">\n'
            f'    <group android:scaleX="{num(s)}" android:scaleY="{num(s)}" android:translateX="{num(tx)}" android:translateY="{num(ty)}">\n'
            + "\n".join(parts) + "\n    </group>\n</vector>\n")


# ---------------------------------------------------------------- the AniCraft script

NO = {"stroke": "none", "stroke_width": 0, "object": True}


def anicraft_steps(rows=((False, 0), (True, 400))):
    """The same shapes as AniCraft steps: four expressions side by side, the big owls on the first row, the small ones below."""
    S = []

    def fill(op):
        f = op["fill"]
        if isinstance(f, Grad):
            p = {"type": f.kind, "stops": [{"offset": o, "color": c} for o, c in f.stops], "selection": False}
            if f.focal is not None:
                p["focal"] = f.focal
            S.append({"cmd": "paint.set_fill", "params": p})
        else:
            S.append({"cmd": "paint.set_fill", "params": {"type": "solid", "color": f, "selection": False}})

    def after(op):
        if isinstance(op["fill"], Grad) and op["fill"].tf:
            S.append({"cmd": "paint.transform_fill", "params": dict(op["fill"].tf)})

    S.append({"cmd": "doc.set_stage", "params": {"background": "#141210"}})
    for small, oy in rows:
        for i, e in enumerate(("awake", "aware", "quiet", "happy")):
            for op in owl(200 + i * 400, oy, e, small):
                k = op["k"]
                if k == "line":
                    S.append({"cmd": "draw.path", "params": {"d": op["d"], "stroke": op["color"], "stroke_width": op["w"], "cap": "round", "object": True}})
                    continue
                fill(op)
                if k == "ell":
                    S.append({"cmd": "draw.ellipse", "params": {"x": op["cx"] - op["w"] / 2, "y": op["cy"] - op["h"] / 2, "w": op["w"], "h": op["h"], **NO}})
                elif k == "rect":
                    S.append({"cmd": "draw.rect", "params": {"x": op["x"], "y": op["y"], "w": op["w"], "h": op["h"], "radius": op["r"], **NO}})
                else:
                    p = {"d": op["d"], **NO}
                    if op.get("stroke"):
                        p.update({"stroke": op["stroke"][0], "stroke_width": op["stroke"][1]})
                    S.append({"cmd": "draw.path", "params": p})
                after(op)
    return S


def find_anicraft():
    for c in (os.environ.get("ANICRAFT_CLI"), r"C:\Program Files\ArtCraft\AniCraft\anicraft-cli.exe", shutil.which("anicraft-cli")):
        if c and Path(c).exists():
            return c
    return None


def write_anicraft(target):
    cli = find_anicraft()
    if not cli:
        print("AniCraft is not installed here: skipped", target)
        return
    with tempfile.TemporaryDirectory() as tmp:
        script = Path(tmp) / "ruru-owl.json"
        script.write_text(json.dumps(anicraft_steps(), indent=0), encoding="utf-8")
        doc = Path(tmp) / "ruru-owl.anicraft"
        subprocess.run([cli, "new", "--out", str(doc), "--width", "1600", "--height", "800"], check=True, capture_output=True)
        subprocess.run([cli, "run", "--save", str(doc), "--in-place", str(doc), str(script)], check=True, capture_output=True)
        shutil.copyfile(doc, target)
    print("wrote", target)


# ---------------------------------------------------------------- run

def outputs():
    big, small = static_svg("awake", False), static_svg("awake", True)
    return {
        ROOT / "art/ruru.svg": big,
        ROOT / "art/ruru-small.svg": small,
        ROOT / "art/web/favicon.svg": small,
        ROOT / "site/img/favicon.svg": small,
        ROOT / "site-src/pages/_owl.html": web_markup(),
        ROOT / "app/android/src/main/res/drawable/ic_launcher_foreground.xml": android_foreground(),
        ROOT / "app/android/src/main/res/drawable/ic_launcher_monochrome.xml": android_monochrome(),
    }


def main(argv):
    out = outputs()
    if "--check" in argv:
        bad = [str(p.relative_to(ROOT)) for p, t in out.items() if not p.exists() or p.read_text(encoding="utf-8").replace("\r\n", "\n") != t]
        if bad:
            print("not what owl.py gives (run: python art/owl/owl.py):\n  " + "\n  ".join(bad))
            return 1
        print("every vector file is what owl.py gives")
        return 0
    for p, t in out.items():
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(t, encoding="utf-8", newline="\n")
        print("wrote", p.relative_to(ROOT))
    if "--anicraft" in argv:
        write_anicraft(ROOT / "art/owl/ruru-owl.anicraft")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
