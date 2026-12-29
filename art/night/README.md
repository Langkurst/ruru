# The Night watch pictures

The owl and its noise dial on the website, drawn in Blender 5.3 from Python (`pip install bpy pillow`). Everything is made here; no
bought or downloaded models.

- `owl3d.py`: the owl, its materials and the render settings.
- `night.py <level> <out.png> [width] [samples] [eyelids 0 to 1] [--eyes]`: the whole scene at one dial level. `--eyes` draws only the
  part around the eyes, for a blink.
- `enc.py`: turns `nf/l0.png` to `nf/l10.png` (levels) and `nf/b0.png` to `nf/b9.png` (eyes shut) into the AVIF and WebP files in
  `site/img/night/`. It skips pictures that already exist, so delete the ones you want remade.
- `card.html`: the 1200 x 630 picture shown when a link is shared. Open it at that size and save it as `site/img/night-card.jpg`.

The site's pictures were made at 1920 wide with 28 samples: `for n in 0..10: night.py n nf/ln.png 1920 28`, then
`for n in 0..9: night.py n nf/bn.png 1920 28 1 --eyes`. Each level takes about a minute and a half on a computer with no graphics card.
