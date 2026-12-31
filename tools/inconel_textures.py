#!/usr/bin/env python3
"""The textures of inconel and of the metals it's made of, nickel and chromium: ingots, nuggets, the sheet, blocks, the casing
(one block's, and the sheet of 8 x 8 Create joins casings' faces with: AllCTTypes.OMNIDIRECTIONAL), nickel's ore (the metal
alone, over the game's own stone) and what's dug or crushed. All drawn here, in Create's manner: a dark rim, a lit upper left,
shadows of another hue. Run from the repository root to regenerate; needs Pillow."""
import random
from PIL import Image

OUT = "src/main/resources/assets/astronautics/textures"


def ramp(text):
    return [tuple(bytes.fromhex(c)) for c in text.split()]


# Darkest to lightest, a to i in the drawings below.
INCONEL = ramp("241f42 413a6b 56528a 7a749e a79ca8 c9bcb2 e2d5c0 f3e9d0 fffcf0")  # silver and straw, as after heat; shadows violet
NICKEL = ramp("3b392d 555343 707054 8d8a62 aaa471 c4c091 dedaa9 eeefc8 fbfce9")  # as Create's crushed nickel
CHROMIUM = ramp("1f2f45 33496a 4b6788 6f8ea8 94b1c4 b5cddb d3e6ee eaf6fa ffffff")
DARK = ramp("14151b 1b1d25 232630 2a2e39 323743 3b414d 474e5a 5a616c 737a84")  # the casing's plates

INGOT = """
................
................
................
..........bbb...
.......bbbghgb..
....bbbghhhggfa.
.bbbghhhhgggfeda
.bghhhgggggfddca
.bhihggggfddcdca
.bfhiggfdccccdca
.bffhhddcccdccca
.bfeghccccdccaa.
.abffgccdccaa...
..aaegcdcaa.....
....aaaaa.......
................"""
NUGGET = """
................
................
................
................
......bbb.......
.....bghgbb.....
....bghhggfa....
....bhihggea....
....bfhigfda....
.....bfgfdca....
......adcaa.....
.......aa.......
................
................
................
................"""
SHEET = """
................
................
................
................
.........bbb....
......bbbghga...
...bbbghhgggga..
.bbghhhgggghgga.
.ahhhggghhggggfa
..aihhhhgggggfda
...aihhgggfddaa.
....aihgfddaa...
.....aeddaa.....
......aaa.......
................
................"""
RAW = """
................
................
.....bbbb.......
...bbghhgbb.....
..bghihggfeba...
..bhihgfeghgfa..
.bghhgfdehihgea.
.bggfeccfhhgfda.
.bfedcbdgggfeca.
.adefdcceffedca.
..aghgecbccdca..
..afhgfdcbcaa...
...aeffdcaa.....
....aaaaa.......
................
................"""
CRUSHED = """
................
................
................
................
......bbb.......
..bbbbhhgbbb....
.bghbfhggbhgb...
.bhgfbegfbgfda..
.abfbbbbaabfaab.
.bbabghgfabbbhgb
bhhgbhihgeaghhfa
bhigfaggfcahggea
.agfcaaccaaefca.
..aaa..aa..aaa..
................
................"""
# Ore: the metal's lumps alone, their dark edges on the stone.
ORE = """
................
...ab...........
..bghb....abb...
..aefca..bghgb..
...aca...bhgfca.
..........aefca.
.....ab....aca..
....bghb........
...bhigfa....ab.
...aggfca...bgb.
....aecca...aeca
......aa.....aa.
.bb.....abb.....
bghb....bhgb....
aefca...aefca...
.aca.....aca...."""


def sprite(drawing, colours):
    img = Image.new("RGBA", (16, 16))
    for y, row in enumerate(drawing.strip("\n").split("\n")):
        assert len(row) == 16, (y, row)
        for x, c in enumerate(row):
            if c != ".":
                img.putpixel((x, y), colours["abcdefghi".index(c)] + (255,))
    return img


def shade(colours, v):
    v = max(0.0, min(8.0, round(v * 3) / 3))
    i = min(7, int(v))
    return tuple(round(a + (b - a) * (v - i)) for a, b in zip(colours[i], colours[i + 1])) + (255,)


def rough(seed, spread):
    r = random.Random(seed)
    return [[r.uniform(-spread, spread) for _ in range(16)] for _ in range(16)]


ROUGH = rough(5, 0.45)


def frame(depth, lit, corner, x, y):
    """How light the frame is, [depth] in from its edge (0 its rim, 1 its bevel); [lit] up or left."""
    if depth == 0:
        return (1.8 if lit else 0.85) if not corner else (0.3 if not lit else 1.2)
    return (7 if lit else 5.05) + ROUGH[y][x]


def plate(colours, inside):
    """A block of metal: a frame, and [inside] it (x, y to how light)."""
    img = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            depth = min(x, y, 15 - x, 15 - y)
            if depth < 2:
                lit = min(x, y) == depth and not (depth in (15 - x, 15 - y))
                v = frame(depth, lit, depth == 0 and x in (0, 15) and y in (0, 15) and not lit, x, y)
                if (x, y) == (0, 0):
                    v = 1.8
                if (x, y) == (1, 1):
                    v = 8
            else:
                v = inside(x, y) - (0.6 if x == 2 or y == 2 else 0) + (0.3 if x == 13 or y == 13 else 0)
            img.putpixel((x, y), shade(colours, v))
    return img


def rolled():
    """Inconel's: rolled plate, long streaks, a slanting sheen over them."""
    r = random.Random(5)
    streak = [[0.0] * 16 for _ in range(16)]
    for y in range(16):
        x = 2
        while x < 16:
            n, d = r.choice((2, 3, 4, 5)), r.choice((-0.35, -0.1, 0, 0.2))
            for k in range(x, min(16, x + n)):
                streak[y][k] = d
            x += n
    return lambda x, y: 4.9 + (0.75 if (x + 2 * y) % 22 < 5 else 0.35 if (x + 2 * y) % 22 < 8 else 0) + streak[y][x]


def barred(x, y):
    """Nickel's: cast bars side by side."""
    return (5.6, 5.0, 4.4, 3.4)[(y - 2) % 4] + ROUGH[y][x // 2] * 0.7


def mirrored(x, y):
    """Chromium's: polished, sharp bands of light across it."""
    return {0: 6.8, 1: 6.4, 2: 6.4, 5: 5.9}.get((x + y) % 12, 4.4 + 0.12 * (y % 6))


def lumps(x, y):
    """Raw nickel's: lumps packed together."""
    cx, cy = (x + (2 if (y // 4) % 2 else 0)) % 4, y % 4
    return (6.2 if cx + cy < 2 else 2.0 if cx == 3 or cy == 3 else 4.6) + ROUGH[y][x]


SIDES = ("up", "down", "left", "right")
CORNERS = (("up", "left"), ("up", "right"), ("down", "left"), ("down", "right"))


def casing(joined=frozenset()):
    """
    The casing: dark plate framed in inconel, a gusset at each of its corners; no frame on the sides [joined] to more of
    it, but its corner where the block across that corner (a pair of sides) isn't.
    """
    img = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            to = {"up": y, "down": 15 - y, "left": x, "right": 15 - x}
            edges = [(to[s], s in ("up", "left")) for s in SIDES if s not in joined]
            edges += [(max(to[a], to[b]), a == "up" and b == "left") for a, b in CORNERS if a in joined and b in joined and (a, b) not in joined]
            depth = min((d for d, _ in edges), default=9)
            lit = all(l for d, l in edges if d == depth)
            gusset = None
            for a, b in CORNERS:
                if a not in joined and b not in joined:
                    gusset = {(2, 2): 5.2, (2, 3): 4.6, (3, 2): 4.6, (2, 4): 2.6, (4, 2): 2.6, (3, 3): 2.6}.get((to[a], to[b]), gusset)
            if depth < 2:
                img.putpixel((x, y), shade(INCONEL, 0.3 if depth == 0 and not lit and sum(d == 0 for d, _ in edges) > 1 else frame(depth, lit, False, x, y)))
            elif gusset is not None:
                img.putpixel((x, y), shade(INCONEL, gusset))
            else:
                v = 3.4 + (0.7 if (x + 2 * y) % 16 in (9, 10, 11, 12) else 0) + ROUGH[y][x] * 0.6
                if depth == 2:
                    v = 0.6 if lit else 2.0
                elif depth == 3 and lit:
                    v = 5.2 + ROUGH[y][x] * 0.6
                img.putpixel((x, y), shade(DARK, v))
    return img


def tile(joined):
    """Where Create looks for the face [joined] so (AllCTTypes.OMNIDIRECTIONAL): its column and row."""
    up, down, left, right = (s in joined for s in SIDES)
    tl, tr, bl, br = (c in joined for c in CORNERS)
    x, y = up + 2 * down, left + 2 * right
    borders = 4 - (up + down + left + right)
    if borders == 0:
        x, y = x + tr + 2 * tl, y + 2 * br + bl
    if borders == 1:
        if not right and (tl or bl):
            x, y = -1 + bl + 2 * tl, 4
        if not left and (tr or br):
            x, y = -1 + br + 2 * tr, 5
        if not down and (tl or tr):
            x, y = -1 + tl + 2 * tr, 6
        if not up and (bl or br):
            x, y = -1 + bl + 2 * br, 7
    if borders == 2 and (tl or tr or bl or br):
        x += 3
    return x, y


def connected():
    sheet = Image.new("RGBA", (128, 128))
    for bits in range(256):
        joined = {k for i, k in enumerate(SIDES + CORNERS) if bits >> i & 1}
        if any(c in joined and not (c[0] in joined and c[1] in joined) for c in CORNERS):
            continue
        x, y = tile(joined)
        sheet.paste(casing(frozenset(joined)), (x * 16, y * 16))
    return sheet


def main():
    for name, colours in (("inconel", INCONEL), ("nickel", NICKEL), ("chromium", CHROMIUM)):
        sprite(INGOT, colours).save(f"{OUT}/item/{name}_ingot.png")
        sprite(NUGGET, colours).save(f"{OUT}/item/{name}_nugget.png")
    sprite(SHEET, INCONEL).save(f"{OUT}/item/inconel_sheet.png")
    sprite(RAW, NICKEL).save(f"{OUT}/item/raw_nickel.png")
    sprite(CRUSHED, CHROMIUM).save(f"{OUT}/item/crushed_raw_chromium.png")
    sprite(ORE, NICKEL).save(f"{OUT}/block/nickel_ore.png")
    plate(INCONEL, rolled()).save(f"{OUT}/block/inconel_block.png")
    plate(NICKEL, barred).save(f"{OUT}/block/nickel_block.png")
    plate(CHROMIUM, mirrored).save(f"{OUT}/block/chromium_block.png")
    plate(NICKEL, lumps).save(f"{OUT}/block/raw_nickel_block.png")
    casing().save(f"{OUT}/block/inconel_casing.png")
    connected().save(f"{OUT}/block/inconel_casing_connected.png")


if __name__ == "__main__":
    main()
