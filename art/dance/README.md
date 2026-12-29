# Ruru in 3D, for the app

Blender 5.3 as a Python module (`pip install bpy`) and Pillow. Run from this folder.

- `ruru.py` builds the owl, `moves.py` holds the eight dances and the still poses, `dance.py` draws them:
  `python dance.py <name> out/<name> 640 14` for a dance (48 frames), `python dance.py <idle|calm|aware> out/<name> 960 48 0` for a still.
- `night.py` (with `owl3d.py`) draws the room and the dial. The app uses the empty room at each noise level:
  `python night.py <0..10> rooms/r<level>.png 1920 40 0 --stage --novol --crop`. `--stage` leaves the owl out, `--novol` leaves the volume ring
  dark because the app draws it, `--crop` keeps the middle 80%.
- `app_pictures.py` turns the rooms and the three stills into the app's WebP files.
- `atlas.py` packs a dance into one sheet for a web page. The dances are not in the app yet.
