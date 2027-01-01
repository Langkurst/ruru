"""Makes the app's fonts from the upstream files.

  python -I tools/fonts/make-app-fonts.py <texgyreadventor-regular.otf> <Figtree[wght].ttf>

Writes composeResources/font/rurugothic_regular.otf (TeX Gyre Adventor by GUST, cut down; its licence asks for another name on a changed
copy, so it is Ruru Gothic) and figtree_regular/medium/semibold.ttf (fixed weights of Figtree, SIL OFL 1.1, no reserved name). Keeps
Latin-1, Latin Extended-A, common punctuation and arrows; Japanese, Chinese and Korean fall back to the system font.
"""
import os, sys
from fontTools import subset
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

OUT = os.path.join(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))), "app/shared/src/commonMain/composeResources/font")
UNICODES = "U+0020-007E,U+00A0-00FF,U+0100-017F,U+2010-2027,U+2030-203A,U+2190-2193,U+2212,U+2022,U+25CF,U+25CB,U+2713"

def cut(font, name):
    opts = subset.Options()
    opts.layout_features = ["kern", "liga", "tnum", "lnum", "case", "ccmp", "locl", "mark", "mkmk"]
    opts.name_IDs = ["*"]
    opts.notdef_outline = True
    s = subset.Subsetter(opts)
    s.populate(unicodes=subset.parse_unicodes(UNICODES))
    s.subset(font)
    path = os.path.join(OUT, name)
    font.save(path)
    print(name, os.path.getsize(path))

gothic = TTFont(sys.argv[1])
for rec in gothic["name"].names:
    if rec.nameID in (1, 16): rec.string = "Ruru Gothic"
    elif rec.nameID == 3: rec.string = "Ruru Gothic Regular; cut down from TeX Gyre Adventor"
    elif rec.nameID == 4: rec.string = "Ruru Gothic Regular"
    elif rec.nameID == 6: rec.string = "RuruGothic-Regular"
if "CFF " in gothic:
    cff = gothic["CFF "].cff
    cff.fontNames = ["RuruGothic-Regular"]
    top = cff.topDictIndex[0]
    top.FullName, top.FamilyName = "Ruru Gothic Regular", "Ruru Gothic"
cut(gothic, "rurugothic_regular.otf")
for name, weight in (("regular", 400), ("medium", 500), ("semibold", 600)):
    cut(instancer.instantiateVariableFont(TTFont(sys.argv[2]), {"wght": weight}, updateFontNames=True), f"figtree_{name}.ttf")
