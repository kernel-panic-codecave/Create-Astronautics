#!/usr/bin/env python3
"""The beads' textures, of degenerate matter and of exotic: held in a clamp, over and under, that shining, this dark with light bent round it. A quarter's
drawn, and turned over for the rest; what's under in shadow.
Run from the repository root to regenerate; needs Pillow."""
from PIL import Image

LOOKS = dict(zip(".abcdefgh", [None, "1d2030", "3d4566", "6f7fa8", "a9bfd8", "2f8fe0", "7fd0ff", "d4f3ff", "ffffff"]))
QUARTER = ["....aaaa", "...acccc", "..accbbb", ".accbaaa", ".acba.ee", ".acbaeef", ".acbaefg", ".aaaefgh"]

# (The bead alone: the clamp's the same.)
EXOTIC = dict(LOOKS, e="8a35d8", f="f0c8ff", g="5a1fa8", h="0b0418")

for name, looks in (("degenerate_matter", LOOKS), ("exotic_matter", EXOTIC)):
    image = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            look = QUARTER[min(y, 15 - y)][min(x, 15 - x)]
            if look == "." or (min(x, 15 - x) < 4 and 6 <= y <= 9): continue
            colour = tuple(bytes.fromhex(looks[look]))
            if y >= 8 and look in "bcd": colour = tuple(int(c * .78) for c in colour)
            image.putpixel((x, y), (*colour, 255))
    image.save(f"src/main/resources/assets/astronautics/textures/item/{name}.png")
