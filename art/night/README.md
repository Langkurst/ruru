# The Night watch pictures

The noise dial on the website, drawn in Blender 5.3 from Python (`pip install bpy pillow`). Everything is made here; no bought or
downloaded models.

- `scene3d.py`: materials and render settings.
- `night.py <level> <out.png> [width] [samples]`: the whole scene at one dial level.
- `enc.py`: turns `nf/r0.png` to `nf/r10.png` into the AVIF and WebP files in `site/img/night/`. It skips pictures that already
  exist, so delete the ones you want remade.
- `card.html`: the 1200 x 630 picture shown when a link is shared. Open it at that size and save it as `site/img/release-card.jpg`.
  Pictures are kept by browsers for 30 days, so a changed card needs a new file name.

The site's pictures were made at 1920 wide with 28 samples: `for n in 0..10: night.py n nf/rn.png 1920 28`. Each takes one to two
minutes on a computer with no graphics card.

The pictures of the app in `site/img/app/` are the app itself in demo mode: `gradlew :app:desktop:snapshot -Pdemo` (see docs/DESIGN.md).
