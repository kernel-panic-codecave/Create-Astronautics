#!/usr/bin/env python3
"""The flight parts' metal texture (textures/block/flight_metal.png): a 16x16 brushed plate, a dark seam round its
edge, a rivet in from each corner; near white, so each part's colour tints it (FlightLooks). One tiles each block face
of a part (FlightMeshes cuts its faces on the block grid). Run from the repository root to regenerate."""
import random
from PIL import Image

random.seed(7)
SIZE = 16
img = Image.new("RGBA", (SIZE, SIZE))
for y in range(SIZE):
    row = 0.9 + random.uniform(-0.04, 0.04)  # brushed: each row its own shade
    for x in range(SIZE):
        v = row + random.uniform(-0.025, 0.025)
        if x == 0 or y == 0 or x == SIZE - 1 or y == SIZE - 1:
            v *= 0.62  # seam
        img.putpixel((x, y), (int(255 * v), int(255 * v), int(255 * v * 1.02 if v < 0.98 else 255), 255))
for cx, cy in ((2, 2), (13, 2), (2, 13), (13, 13)):
    img.putpixel((cx, cy), (250, 250, 252, 255))  # rivet
    img.putpixel((cx + 1, cy + 1), (150, 150, 155, 255))  # its shadow
img.save("src/main/resources/assets/create_astronautics/textures/block/flight_metal.png")
print("written")
