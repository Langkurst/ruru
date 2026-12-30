# The goose

Blender 5.3 as a Python module (`pip install bpy scikit-image pillow`). Run from this folder. The artwork is under LICENSE-GOOSE.md.

- `goose.py` is its shape, `gdance.py` its first dance, `shoot.py` the clay, the room and the camera, `sdf.py` the shapes they are built from
  (`owls.py` holds the shared ones). `python gdance.py test` draws key poses, `python gdance.py render 0 999 out` every frame of the clip.
- `python export.py` writes `goose.bin` (the light mesh with its soft shade) and the two light balls. `python export.py mesh` leaves the balls alone.
  Copy `goose.bin` to `app/shared/src/commonMain/composeResources/files/night/`, and run `python atlas.py <that folder>/goose.webp` for the balls.
- The app bends the mesh itself: `GooseModel.kt` has the same bends as `gdance.py`, and `GooseDances.kt` holds the dances.

- `outfits.py` draws the sample picture of four outfits. None of them is in the app.

The rule: whatever the body does, the head stays where it is and the face never changes.
