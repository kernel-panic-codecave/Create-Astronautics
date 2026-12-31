#!/usr/bin/env python3
"""The antigravity drives' models (client/flight/AntigravityLook), as drive_obj.py makes the drives': one OBJ a part, `flare/obj/<model>/<part>`.

A wheel of end stone spun between two octagons of casing on four posts, light round its rim and by its hub; along Y, its shaft's end at the bottom.
`antigrav_frame` stays still and `antigrav_wheel` turns, with the shaft: three blocks across and two high round the main block, in the middle of the
bottom. `antigrav_compact_frame` and `antigrav_compact_wheel` are the one-block drive's, its shaft right through it.
Run from the repository root (overwrites the files).
"""
import math, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import thruster_obj as t
import drive_obj as d
from thruster_obj import Model, CASING, METAL, DARK, P
from drive_obj import GLOW, round8, ringed, square

STONE, SHAFT, SHAFT_END = "stone", "shaft", "shaft_end"
t.LOOKS.update({STONE: ("minecraft:block/end_stone", (1, 1, 1)), SHAFT: ("create:block/axis", (1, 1, 1)), SHAFT_END: ("create:block/axis_top", (1, 1, 1))})
VIOLET = (.8, .5, 1)


def band(m, radius, y0, y1, n=16):
    """Light round it, its texture running round, whole times."""
    drum = Model(); round8(drum, GLOW, 0, radius, y0, y1, n)
    for f in drum.faces:
        if abs(t.newell(f.corners)[1]) < 1e-6: d.along(f); m.faces.append(f)


def rod(m, y0, y1):
    for x, s in ((6, -1), (10, 1)): m.face(SHAFT, [(x, y0, 6), (x, y0, 10), (x, y1, 10), (x, y1, 6)], (s, 0, 0))
    for z, s in ((6, -1), (10, 1)): m.face(SHAFT, [(6, y0, z), (10, y0, z), (10, y1, z), (6, y1, z)], (0, 0, s))
    for y, s in ((y0, -1), (y1, 1)): m.face(SHAFT_END, [(6, y, 6), (10, y, 6), (10, y, 10), (6, y, 10)], (0, s, 0))


HOLE = square(2.6, .8)


def frame(m):
    outer = square(23.9, 14); lip = square(21.6, 12.8); inner = square(9, 4.4)
    # (Its lids: a hoop of casing about a plate a little sunk, a boss in the middle; the bottom one open for the shaft.)
    for y0, y1, p0, p1, b0, b1, hole in ((0, 4, .6, 3.4, 0, 4.8, HOLE), (28, 32, 28.6, 31.4, 27.2, 32, None)):
        ringed(m, CASING, lip, outer, y0, y1)
        ringed(m, METAL, inner, lip, p0, p1)
        ringed(m, CASING, hole, inner, b0, b1)
    for y0, y1 in ((4.8, 7.2), (24.8, 27.2)):
        band(m, 5.8, y0, y1, 8)
        ringed(m, DARK, HOLE, square(5, 2), y0, y1)
    def post(b):
        b.box(METAL, 8 + 20, 4, 5.8, 8 + 23.4, 28, 10.2); b.box(CASING, 8 + 19.4, 4, 5.2, 8 + 23.8, 6.4, 10.8); b.box(CASING, 8 + 19.4, 25.6, 5.2, 8 + 23.8, 28, 10.8)
    m.around(4, post, P / 4)


def wheel(m):
    round8(m, STONE, 9, 17.4, 9, 23, 16)
    for y0, y1 in ((10.4, 12.8), (19.2, 21.6)): round8(m, METAL, 17.2, 18.6, y0, y1, 16)
    band(m, 17.9, 14.9, 17.1)
    for y0, y1 in ((9, 10), (22, 23)): round8(m, METAL, 8.2, 9.4, y0 - .4, y1 + .4, 16)
    m.around(4, lambda b: b.box(METAL, 8 + 1.6, 13.6, 6.4, 8 + 9.4, 18.4, 9.6))
    round8(m, METAL, 0, 4, 11, 21); rod(m, 0, 27)


def compact_frame(m):
    outer = square(8, 3.6)
    for y0, y1 in ((0, 2.4), (13.6, 16)): ringed(m, CASING, HOLE, outer, y0, y1)
    for y0, y1 in ((2.4, 3.6), (12.4, 13.6)): band(m, 3.8, y0, y1, 8)
    m.around(4, lambda b: b.box(METAL, 8 + 7, 2.4, 6.8, 8 + 8.7, 13.6, 9.2), P / 4)


def compact_wheel(m):
    round8(m, STONE, 3.4, 6, 4.4, 11.6, 16)
    for y0, y1 in ((5.2, 6.4), (9.6, 10.8)): round8(m, METAL, 5.8, 6.5, y0, y1, 16)
    band(m, 6.2, 7.4, 8.6)
    m.around(4, lambda b: b.box(METAL, 8 + 1.8, 6.8, 7, 8 + 3.6, 9.2, 9)); rod(m, 0, 16)


def main():
    parts = {"antigrav_frame": d.made(frame), "antigrav_wheel": d.made(wheel), "antigrav_compact_frame": d.made(compact_frame), "antigrav_compact_wheel": d.made(compact_wheel)}
    for name, m in parts.items(): t.write_parts(name, m); print(name, len(m.faces), "faces")
    t.LOOKS[GLOW] = (d.LIT, VIOLET)
    for name, model in (("antigravity_drive", "antigrav"), ("compact_antigravity_drive", "antigrav_compact")):
        whole = Model(); whole.faces = parts[model + "_frame"].faces + parts[model + "_wheel"].faces
        t.write_item(name, whole)


if __name__ == "__main__":
    main()
