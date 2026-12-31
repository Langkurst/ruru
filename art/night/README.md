# The Night watch pictures

The goose and its noise dial on the website, drawn in Blender 5.3 from Python (`pip install bpy pillow`). Everything is made here; no
bought or downloaded models.

- `../goose/goose.py`: the goose. It has its own licence (LICENSE-GOOSE.md).
- `scene3d.py`: materials and render settings.
- `night.py <level> <out.png> [width] [samples]`: the whole scene at one dial level.
- `night.py ... --room`: the same scene without the goose. `site/goose.js` draws the goose live on top of it, with the app's model and dances.
- `enc.py`: turns `nf/l0.png` to `nf/l10.png` (with the goose) and `nf/r0.png` to `nf/r10.png` (without it) into the AVIF and WebP files in `site/img/night/`, and cuts `asleep` (everything quiet) from level 10. It
  skips pictures that already exist, so delete the ones you want remade.
- `card.html`: the 1200 x 630 picture shown when a link is shared. Open it at that size and save it as `site/img/night-card.jpg`.

The site's pictures were made at 1920 wide with 28 samples: `for n in 0..10: night.py n nf/ln.png 1920 28`, and `nf/rn.png` with `--room`. Each takes one to two minutes on a computer
with no graphics card.

`site/img/night/goose.bin` and `goose.webp` are copies of the app's (`composeResources/files/night/`), made by `art/goose/export.py` on the app's branch. A dance
changed in the app (`GooseDances.kt`) has to be changed in `site/goose.js` as well.
