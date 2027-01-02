#!/usr/bin/env python3
"""The gravity generator's model (client/flight/GravityLook), as drive_obj.py makes the drives': one OBJ a part, `flare/obj/<model>/<part>`.

A heavy black ball held over a foot of casing, light about its middle and under it, in two rings that turn about it every way; up along Y, its shaft's end
at the bottom. `gravity_frame` stays still; `gravity_ball`, `gravity_inner` and `gravity_outer` are made about the ball's middle ([MIDDLE] pixels up), to
turn about it with the shaft.
Run from the repository root (overwrites the files).
"""
import math, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import thruster_obj as t
import drive_obj as d
from thruster_obj import Face, Model, CASING, METAL, P
from drive_obj import COIL, GLOW, round8, ringed, square
from antigrav_obj import HOLE, SHAFT, band, rod

BALL = "ball"
MIDDLE = 9.3
AMBER = (1, .62, .2)
t.LOOKS.update({BALL: ("minecraft:block/netherite_block", (.34, .31, .33))})


def frame(m):
    ringed(m, CASING, HOLE, square(8, 1.2), 0, 2.6)
    round8(m, METAL, 3.6, 6.4, 2.6, 3.0); round8(m, GLOW, 0, 3.6, 2.4, 2.9)
    rod(m, 0, 2)
    m.around(4, lambda b: (b.box(METAL, 15.7, 2.6, 6.8, 17.9, 13, 9.2), b.box(CASING, 15.4, 11.6, 6.5, 18.1, 13.6, 9.5)), P / 4)


def ball(m, r=3.4, n=16, rows=8):
    q = lambda i, k: (8 + r * math.sin(P * i / rows) * math.cos(2 * P * k / n), r * math.cos(P * i / rows), 8 + r * math.sin(P * i / rows) * math.sin(2 * P * k / n))
    for i in range(rows):
        for k in range(n):
            c = [q(i, k), q(i + 1, k), q(i + 1, k + 1), q(i, k + 1)]
            if i == 0: c = c[:3]
            if i == rows - 1: c = [c[0], c[1], c[3]]
            out = [sum(p[j] for p in c) / len(c) - (0 if j == 1 else 8) for j in range(3)]
            m.face(BALL, c, out, [(k * 2, i * 2), (k * 2, i * 2 + 2), (k * 2 + 2, i * 2 + 2), (k * 2 + 2, i * 2)][:len(c)])
    band(m, r + .06, -.3, .3, n)


def inner(m): round8(m, METAL, 4.3, 4.9, -.5, .5, 16)
def outer(m): round8(m, COIL, 5.4, 6.05, -.6, .6, 16)


def posed(m, x, z):
    """[m], turned about X and then Z, where it is in the block: as its item has it."""
    out = m.like()
    for f in m.faces:
        c = []
        for px, py, pz in f.corners:
            px, pz = px - 8, pz - 8
            py, pz = py * math.cos(x) - pz * math.sin(x), py * math.sin(x) + pz * math.cos(x)
            px, py = px * math.cos(z) - py * math.sin(z), px * math.sin(z) + py * math.cos(z)
            c.append((px + 8, py + MIDDLE, pz + 8))
        out.faces.append(Face(f.part, c, (0, 0, 0), t.grid_uv(f) if f.uv is None else f.uv))
    return out


def main():
    still = d.made(frame); t.write_parts("gravity_frame", still); print("gravity_frame", len(still.faces), "faces")
    whole = Model(); whole.faces = list(still.faces)
    for name, build, x, z in (("ball", ball, 0, 0), ("inner", inner, .4, .5), ("outer", outer, 1.2, .5)):
        m = d.made(build); t.write_parts("gravity_" + name, m, middle=True); print("gravity_" + name, len(m.faces), "faces")
        whole.faces += posed(m, x, z).faces
    t.LOOKS[GLOW] = (d.LIT, AMBER)
    t.write_item("gravity_generator", whole)


if __name__ == "__main__":
    main()
