#!/usr/bin/env python3
"""The synchrotron's models (client/flight/SynchrotronLook), as drive_obj.py makes the drives': one OBJ a part, `flare/obj/<model>/<part>`.

Its pieces are laid round a ring of any size, so each is made about its beam: along Z, eight pixels up the middle of its block, the ring's
middle off to +X.
- `synch_chamber`: the block the bead's pressed in, its beam's `glow` and the `bead` apart;
- `synch_magnet`: a bend, a C of doped aresite open to the ring's middle, copper at its poles;
- `synch_cavity`: what gives the beam its push, turned by the shaft in its top; `glow` shows between its rings;
- `synch_pipe`: a block of the pipe, drawn out as long as it's to be; `synch_joint`: a collar where two meet, on its foot, `glow` its window.
Run from the repository root (overwrites the files).
"""
import math, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import thruster_obj as t
import drive_obj as d
from thruster_obj import Face, Model, CASING, METAL, COPPER, DARK, P
from drive_obj import COIL, GLOW, round8

BEAD = "bead"
t.LOOKS.update({BEAD: (d.LIT, (.86, .97, 1))})


def about_beam(m, build):
    """What's [build]t about Y, y 8 its middle, laid about the beam instead."""
    b = Model(); build(b)
    for f in b.faces: m.faces.append(Face(f.part, [(x, 16 - z, y) for x, y, z in f.corners], (0, 0, 0), f.uv))


def chamber(m):
    m.box(CASING, 0, 0, 0, 16, 3.6, 16); m.box(CASING, 0, 13, 0, 16, 16, 16)
    for x in (0, 13.6):
        for z in (0, 13.6): m.box(METAL, x, 3.6, z, x + 2.4, 13, z + 2.4)
    for y0, y1 in ((3.6, 5.4), (11.2, 13)): round8(m, COIL, 0, 4.8, y0, y1)
    for y0, y1 in ((5.4, 5.9), (10.7, 11.2)): round8(m, COPPER, 0, 3.2, y0, y1)
    # (The beam in, at either end.)
    for z0, z1 in ((0, 1.6), (14.4, 16)): about_beam(m, lambda b: round8(b, COPPER, 0, 2.6, z0, z1))
    for z0, z1 in ((1.6, 5.4), (10.6, 14.4)): about_beam(m, lambda b: round8(b, GLOW, 0, .7, z0, z1))
    ball(m, BEAD, 2.1)


def ball(m, part, r, n=10):
    q = lambda i, k: (8 + r * math.sin(P * i / 6) * math.cos(2 * P * k / n), 8 + r * math.cos(P * i / 6), 8 + r * math.sin(P * i / 6) * math.sin(2 * P * k / n))
    for i in range(6):
        for k in range(n):
            c = [q(i, k), q(i + 1, k), q(i + 1, k + 1), q(i, k + 1)]
            if i == 0: c = c[:3]
            if i == 5: c = [c[0], c[1], c[3]]
            mid = [sum(p[j] for p in c) / len(c) - 8 for j in range(3)]
            m.face(part, c, mid, [(0, 0), (16, 0), (16, 16), (0, 16)][:len(c)])


def magnet(m, long=11):
    z0, z1 = 8 - long / 2, 8 + long / 2; w = 5.6
    m.box(CASING, 8 - w, 0, z0, 8 + w, 3, z1)
    m.box(COIL, 8 - w, 3, z0, 8 + w, 5.4, z1); m.box(COIL, 8 - w, 10.6, z0, 8 + w, 13.6, z1); m.box(COIL, 8 - w, 5.4, z0, 8 - w + 2.6, 10.6, z1)
    for y0, y1 in ((5.4, 6.1), (9.9, 10.6)): m.box(COPPER, 8 - w + 3, y0, z0 + .8, 8 + w - .6, y1, z1 - .8)
    for z in (z0 + 1.4, z1 - 2.9): m.box(METAL, 8 - w - .3, 13.6, z, 8 + w + .3, 14.3, z + 1.5); m.box(METAL, 8 - w - .3, 3.2, z, 8 - w, 13.6, z + 1.5)


def cavity(m):
    m.box(CASING, 1, 0, 0, 15, 2, 16)
    for z in (2.2, 5.9, 9.6, 13.3): about_beam(m, lambda b: round8(b, METAL, 0, 5.4, z - 1.2, z + 1.2, 16))
    about_beam(m, lambda b: round8(b, COPPER, 0, 3.4, .2, 1.0))
    about_beam(m, lambda b: round8(b, COPPER, 0, 3.4, 14.5, 15.3))
    for a, b in ((3.4, 4.7), (7.1, 8.4), (10.8, 12.1)): about_beam(m, lambda q: d.lit(q, 4.4, a, b))
    # (Where its shaft comes in, in a frame over it.)
    m.box(COPPER, 5, 12.6, 5, 11, 14, 11); m.box(CASING, 3.4, 14, 3.4, 12.6, 16, 12.6)
    for x in (2, 12): m.box(METAL, x, 2, 6.6, x + 2, 15, 9.4)


def pipe(m):
    about_beam(m, lambda b: b.lathe(METAL, [(1.6, 0), (1.6, 16)], sides=8))


def joint(m):
    for z0, z1 in ((6, 7), (9, 10)): about_beam(m, lambda b: round8(b, COPPER, 0, 2.6, z0, z1))
    about_beam(m, lambda b: d.lit(b, 2.1, 7, 9))
    m.box(METAL, 6.7, 0, 6.7, 9.3, 5.8, 9.3); m.box(CASING, 5.4, 0, 5.4, 10.6, 1.2, 10.6)


def main():
    parts = {"synch_chamber": d.made(chamber), "synch_magnet": d.made(magnet), "synch_cavity": d.made(cavity), "synch_pipe": d.made(pipe), "synch_joint": d.made(joint)}
    for name, m in parts.items(): t.write_parts(name, m); print(name, len(m.faces), "faces")
    t.write_item("synchrotron_chamber", parts["synch_chamber"]); t.write_item("synchrotron_cavity", parts["synch_cavity"]); t.write_item("synchrotron_magnet", parts["synch_magnet"])


if __name__ == "__main__":
    main()
