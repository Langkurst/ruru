# The Night watch pictures

The goose and its noise dial on the website, drawn in Blender 5.3 from Python (`pip install bpy pillow`). Everything is made here; no
bought or downloaded models.

- `../goose/goose.py`: the goose. It has its own licence (LICENSE-GOOSE.md).
- `scene3d.py`: materials and render settings.
- `night.py <level> <out.png> [width] [samples]`: the whole scene at one dial level.
- `enc.py`: turns `nf/l0.png` to `nf/l10.png` into the AVIF and WebP files in `site/img/night/`, and cuts `asleep` (everything quiet) from level 10. It
  skips pictures that already exist, so delete the ones you want remade.
- `card.html`: the 1200 x 630 picture shown when a link is shared. Open it at that size and save it as `site/img/night-card.jpg`.

The site's pictures were made at 1920 wide with 28 samples: `for n in 0..10: night.py n nf/ln.png 1920 28`. Each takes one to two minutes on a computer
with no graphics card.
