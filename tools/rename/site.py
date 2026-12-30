#!/usr/bin/env python3
"""Changes the name wherever a visitor reads it on the website. Safe to run again, for example after merging a branch that has the other name.
Kept on purpose: ruru-app.pages.dev, github.com/Langkurst/ruru, ruru:// links, .ruru-eq files, RURU-EQ1 codes and the font names.

Usage:  python tools/rename/site.py <old name> <new name> [--check], for example: python tools/rename/site.py Wubwob Ruru
Korean endings are right only between these two names: after another one, check ko.json by eye."""
import re, sys
from pathlib import Path

OLD, NEW = [a for a in sys.argv[1:] if a != "--check"]
ROOT = Path(__file__).resolve().parents[2]
KOREAN = {"로는": "으로는", "로": "으로", "가": "이", "는": "은", "를": "을", "와": "과"}
if OLD == "Wubwob": KOREAN = {b: a for a, b in KOREAN.items()}


def words(text, korean):
    if korean: text = re.sub(OLD + "(" + "|".join(KOREAN) + ")(?![가-힣])", lambda m: NEW + KOREAN[m[1]], text)
    # The font families "Ruru Gothic" and "Ruru Mono" keep their names.
    return re.sub(r"(?<![\w./\\-])" + OLD + r"(?!\w| Gothic| Mono)", NEW, text, flags=re.A)


files = [*ROOT.glob("site-src/i18n/*.json"), *ROOT.glob("site-src/pages/*.html"), *ROOT.glob("site/waitlist/*.html"), *ROOT.glob("site/waitlist/*.js"),
         *(ROOT / p for p in ("site-src/template.html", "site-src/test.mjs", "site/code-signing.html", "site/404.html", "site/admin/index.html", "library/src/api.mjs", "art/night/card.html"))]
left = []
for p in files:
    old = p.read_bytes().decode("utf-8"); new = words(old, p.name == "ko.json")
    if new == old: continue
    left.append(str(p.relative_to(ROOT)))
    if "--check" not in sys.argv: p.write_bytes(new.encode("utf-8"))
print(("still to rename: " if "--check" in sys.argv else "renamed in: ") + ", ".join(left) if left else "nothing left to rename")
sys.exit(1 if left and "--check" in sys.argv else 0)
