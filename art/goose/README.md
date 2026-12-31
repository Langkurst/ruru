# The goose

Blender 5.3 as a Python module (`pip install bpy scikit-image pillow`). Run from this folder. The artwork is under LICENSE-GOOSE.md.

- `goose.py` is its shape, `gdance.py` its first dance, `shoot.py` the clay, the room and the camera, `sdf.py` the shapes they are built from
  (`owls.py` holds the shared ones). `python gdance.py test` draws key poses, `python gdance.py render 0 999 out` every frame of the clip.
- `python export.py` writes `goose.bin` (the light mesh with its soft shade) and the two light balls, and `atlas.py` packs the balls into one picture.
  The app no longer loads these. It now draws Gorbert, the black and white goose, from `gorbert-disco.look`, `gorbert.webp` and the `.dance` files in
  `app/shared/src/commonMain/composeResources/files/night/`, which are made outside this repository and read by `Gorbert.kt`.
- The icons (`icons.py`) are still drawn from this first goose.
- `outfits.py` draws the sample picture of four outfits. None of them is in the app.

The rule: whatever the body does, the head stays where it is and the face never changes.
