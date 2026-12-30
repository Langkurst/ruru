"""Packs the two light balls (clay.png, bead.png from export.py) into the app's goose.webp: two 128 px tiles with a 2 px edge, as GooseModel.kt reads them."""
import os, sys
import numpy as np
from PIL import Image
N, P = 128, 2
here = os.path.dirname(os.path.abspath(__file__))
out = np.zeros((N + 2 * P, 2 * (N + 2 * P), 3), np.uint8)
for k, name in enumerate(("clay", "bead")):
    im = np.array(Image.open(f"{here}/{name}.png").convert("RGB").resize((512, 512), Image.LANCZOS)).astype(float)
    for j in range(N + 2 * P):
        for i in range(N + 2 * P):
            x, y = (i + .5 - P) / N * 2 - 1, (j + .5 - P) / N * 2 - 1
            m = min(1, .965 / max(np.hypot(x, y), 1e-6))  # past the ball's edge, its last colour goes on
            a, b = int(np.clip((y * m + 1) / 2 * 512, 0, 511)), int(np.clip((x * m + 1) / 2 * 512, 0, 511))
            out[j, i + k * (N + 2 * P)] = im[max(0, a - 2):a + 3, max(0, b - 2):b + 3].mean((0, 1)) if m == 1 else im[a, b]
Image.fromarray(out).save(sys.argv[1], lossless=True)
