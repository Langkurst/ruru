"""Makes Ruru's accent fonts from the upstream files (both SIL OFL 1.1).

  python -I tools/fonts/subset-accent-fonts.py <MonaspaceNeonFrozen-Regular.ttf> <EBGaramond-Regular.ttf>

Writes the app's Ruru Mono TTF (composeResources/font) and the site's WOFF2s (site/fonts). EB Garamond is for
the site only: the app draws no serif, so no Garamond TTF is written into the app. Keeps Latin-1, Latin
Extended-A (the European languages Ruru ships), common punctuation, arrows and the dots used in status
lines; Japanese, Chinese and Korean fall back to the system font as body text already does.
Monaspace has the Reserved Font Name "Monaspace", so the cut-down copy is renamed "Ruru Mono" (OFL
section 3). EB Garamond has no reserved name and keeps its own.
"""
import os, sys
from fontTools import subset
from fontTools.ttLib import TTFont

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
UNICODES = "U+0020-007E,U+00A0-00FF,U+0100-017F,U+2010-2027,U+2030-203A,U+2190-2193,U+2212,U+2022,U+25CF,U+25CB,U+2713"

def rename(font, family):
    for rec in font["name"].names:
        if rec.nameID in (1, 16):
            rec.string = family
        elif rec.nameID in (4,):
            rec.string = family + " Regular"
        elif rec.nameID == 6:
            rec.string = family.replace(" ", "") + "-Regular"
        elif rec.nameID in (3,):
            rec.string = family + " Regular; subset for Ruru"
    if "DSIG" in font:
        del font["DSIG"]

def make(src, family_rename, app_name, site_name):
    opts = subset.Options()
    opts.layout_features = ["kern", "liga", "calt", "tnum", "lnum", "case"]
    opts.name_IDs = ["*"]
    opts.notdef_outline = True
    font = TTFont(src)
    s = subset.Subsetter(opts)
    s.populate(unicodes=subset.parse_unicodes(UNICODES))
    s.subset(font)
    if family_rename:
        rename(font, family_rename)
    app = None
    if app_name:
        app = os.path.join(ROOT, "app/shared/src/commonMain/composeResources/font", app_name)
        font.flavor = None
        font.save(app)
    font.flavor = "woff2"
    site = os.path.join(ROOT, "site/fonts", site_name)
    font.save(site)
    print(app_name, os.path.getsize(app) if app else "not written", site_name, os.path.getsize(site))

make(sys.argv[1], "Ruru Mono", "rurumono_regular.ttf", "RuruMono-Regular.woff2")
make(sys.argv[2], None, None, "EBGaramond-Regular.woff2")
