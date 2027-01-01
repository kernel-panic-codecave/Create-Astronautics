#!/usr/bin/env python3
"""The guideway tracks' and maglev bogey's textures: the skins their parts are made of (client/maglev/PartQuads.kt: PartSkin; inconel's is
inconel_block, by inconel_textures.py), the faces of the bogey's top, the tracks' items. Run from the repository root (overwrites the files)."""
import random
from PIL import Image

OUT = "src/main/resources/assets/astronautics/textures"
RIM, EDGE, LIGHT, INCONEL = (65, 58, 107), (122, 116, 158), (243, 233, 208), (201, 188, 178)  # (inconel_textures.py's ramp)
STEEL, DARK, COPPER = (222, 208, 190), (46, 50, 62), (214, 132, 88)
RED, BLUE, VIOLET, TEAL = (190, 58, 56), (60, 98, 190), (158, 84, 236), (58, 196, 186)


def clamp(c):
    return tuple(max(0, min(255, round(v))) for v in c) + (255,)


def noisy(colour, spread, seed):
    """A plain surface, each pixel a little lighter or darker."""
    r = random.Random(seed)
    img = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            d = r.uniform(-spread, spread)
            img.putpixel((x, y), clamp(c + d for c in colour))
    return img


def wound(across, seed=4):
    """Copper windings: a strand every other pixel, along the track or across it."""
    img = noisy(COPPER, 6, seed)
    for y in range(16):
        for x in range(16):
            if (y if across else x) % 2 == 0:
                img.putpixel((x, y), clamp(c * 0.72 for c in img.getpixel((x, y))[:3]))
    return img


def aresite():
    """Cut aresite: dark blue crystal, facets slanting across it, a violet glint on their edges."""
    r = random.Random(11)
    tones = [(44, 58, 104), (58, 80, 140), (74, 104, 170), (92, 132, 204)]
    img = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            band = (x + y // 2 + (3 if (y // 5) % 2 else 0)) % 8
            c = tones[0] if band < 3 else tones[1] if band < 5 else tones[2] if band < 7 else tones[3]
            if band == 0 and y % 5 < 2:
                c = (104, 70, 150)
            img.putpixel((x, y), clamp(v + r.uniform(-5, 5) for v in c))
    return img


def framed(inside, height=16):
    """A face framed in inconel, [inside] it (x, y to a colour)."""
    img = Image.new("RGBA", (16, 16))
    for y in range(height):
        for x in range(16):
            depth = min(x, y, 15 - x, height - 1 - y)
            lit = min(x, y) == depth
            c = RIM if depth == 0 else (LIGHT if lit else INCONEL) if depth == 1 else inside(x, y)
            img.putpixel((x, y), clamp(c))
    return img


SLIME = """
kkgkkkGGgkkk
gGGkggGLGkGg
kgGLGGGGGgGG
kkgGGGGLGGgk
gkkgGLGGgkkg
"""


def bogey():
    """The top's faces: slime in the window at each end (as Create's bogeys have), plate down its sides, a deck on it."""
    rows = SLIME.split()
    colours = {"k": (38, 46, 48), "g": (56, 112, 52), "G": (92, 164, 78), "L": (158, 226, 140)}
    r = random.Random(3)
    grain = [[r.uniform(-4, 4) for _ in range(16)] for _ in range(16)]
    plate = lambda x, y: tuple(c + grain[y][x] for c in DARK)
    side = lambda x, y: INCONEL if (x, y) in ((3, 3), (12, 3), (3, 5), (12, 5)) else plate(x, y)
    deck = lambda x, y: tuple(c * (0.7 if x % 4 == 1 else 1.25) + grain[y][x] for c in DARK) if (x, y) not in ((3, 3), (12, 3), (3, 12), (12, 12)) else INCONEL
    return {"slime": framed(lambda x, y: colours[rows[y - 2][x - 2]], 9), "side": framed(side, 9), "deck": framed(deck)}


def item(core, one, other):
    """A stretch of track from above: ties, a rail and its cells either side, [core] down the middle."""
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    for y in range(16):
        if y % 4 in (1, 2):
            for x in range(3, 13):
                img.putpixel((x, y), clamp(c * (1.25 if y % 4 == 1 else 0.9) for c in DARK))
        cell = one if (y // 4) % 2 == 0 else other
        for x, c in ((0, RIM), (1, LIGHT), (2, INCONEL), (13, LIGHT), (14, INCONEL), (15, RIM)):
            img.putpixel((x, y), clamp(EDGE if y % 8 == 7 and c != RIM else c))
        for x in (3, 12):
            img.putpixel((x, y), clamp(cell if y % 4 in (1, 2) else (v * 0.7 for v in cell)))
        for x, c in ((7, core[0]), (8, core[1])):
            img.putpixel((x, y), clamp(c if y % 4 or core[0] is LIGHT else (v * 0.7 for v in c)))
    return img


def main():
    import os
    os.makedirs(f"{OUT}/block/track", exist_ok=True)
    skins = {"steel": noisy(STEEL, 9, 2), "dark": noisy(DARK, 5, 3), "copper": wound(False), "copper_across": wound(True), "red": noisy(RED, 8, 5),
             "blue": noisy(BLUE, 8, 6), "violet": noisy(VIOLET, 12, 7), "teal": noisy(TEAL, 12, 8), "aresite": aresite()}
    skins.update({f"bogey_{name}": img for name, img in bogey().items()})
    for name, img in skins.items():
        img.save(f"{OUT}/block/track/{name}.png")
    item((LIGHT, INCONEL), RED, BLUE).save(f"{OUT}/item/maglev_track.png")
    item((VIOLET, VIOLET), VIOLET, TEAL).save(f"{OUT}/item/krasnikov_track.png")


if __name__ == "__main__":
    main()
