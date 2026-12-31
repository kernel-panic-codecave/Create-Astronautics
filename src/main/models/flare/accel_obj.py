#!/usr/bin/env python3
"""The accelerator's models (client/flight/AcceleratorLook), as synch_obj.py makes the synchrotron's: one OBJ a part, `flare/obj/<model>/<part>`.

Its pieces are laid round a ring of any size, each made about its beam: along Z, 26 pixels up the middle of its block, the ring's middle off to +X.
- `accel_foot`: what a set of containment rings floats over, its `glow` apart; `accel_pipe`: the pipe through them, in lengths with gaps;
- `accel_ring` and `accel_ring_large`: a containment ring, about its own middle, turned by its look; `glow` its inside;
- `accel_beam/glow`: a block of the beam, drawn out as long as it's to be;
- `accel_booster`: an impulse engine's coils round the pipe, their `heat` between them;
- `accel_frame`: where the beams meet, five blocks across (its chamber's block the middle of its floor), and `accel_gyro_<n>`, the three rings one in
  another in it, about their middle; `accel_core/bead`: what's held in them;
- `accel_line`: a block of the pipe from a ring that feeds it, from its end on, its `glow` in windows; `accel_post`: a block of what it stands on.
Run from the repository root (overwrites the files).
"""
import math, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import thruster_obj as t
import drive_obj as d
from thruster_obj import Face, Model, CASING, METAL, COPPER, DARK, P
from drive_obj import COIL, GLOW
from synch_obj import BEAD, ball

H = 26
# (Those made about their own middles, turned and put in their places by the look: about (8, 0, 8) here.)
MIDDLES = ("accel_ring", "accel_ring_large", "accel_gyro_1", "accel_gyro_2", "accel_gyro_3", "accel_core", "accel_line", "accel_post")
HEAT = "heat_coil"
t.LOOKS.update({HEAT: (d.LIT, (1, .55, .2))})


def turned(m, build, spin=0.0, up=H, along=0.0):
    """What's [build]t about Y (8, 0, 8), laid about the beam, [up] over the block's foot: turned [spin] about it."""
    b = Model(); build(b)
    c, s = math.cos(spin), math.sin(spin)
    for f in b.faces:
        out = []
        for x, y, z in f.corners:
            p = ((x - 8), (8 - z), y)
            p = (p[0] * c - p[1] * s, p[0] * s + p[1] * c, p[2])
            out.append((8 + p[0], up + p[1], along + p[2]))
        m.faces.append(Face(f.part, out, (0, 0, 0), f.uv))


def ring(m, part, ri, ro, z0, z1, n=20, up=H):
    turned(m, lambda b: d.round8(b, part, ri, ro, z0, z1, n), up=up)


def lit(m, part, radius, z0, z1, n=12, up=H, inward=False):
    """A band of light round the beam, facing out, or [inward]."""
    b = Model(); d.round8(b, part, 0, radius, z0, z1, n)
    faces = [f for f in b.faces if abs(t.newell(f.corners)[1]) < 1e-6]
    for f in faces:
        d.along(f)
        if inward: f.corners.reverse(); f.uv.reverse()
    turned(m, lambda q: q.faces.extend(faces), up=up)


def tube(m, z0, z1, r=4.6, n=12, up=H): ring(m, METAL, 0, r, z0, z1, n, up)


def foot(m):
    m.box(CASING, -7, 0, 0, 23, 3, 16); m.box(COIL, -5, 3, 2, 21, 4.6, 14, bottom=False)
    m.face(GLOW, [(-3, 4.7, 4), (19, 4.7, 4), (19, 4.7, 12), (-3, 4.7, 12)], (0, 1, 0), [(0, 0), (16, 0), (16, 16), (0, 16)])


def containment(ro):
    """A ring about (0, 0, 0), four pixels deep, its middle along the beam there."""
    def build(m):
        ring(m, COIL, ro - 4, ro, 6, 10, 24, 0); ring(m, METAL, ro - .2, ro + .8, 7.1, 8.9, 24, 0)
        lit(m, GLOW, ro - 4.1, 7.3, 8.7, 24, 0, inward=True)
        for k in range(6):
            turned(m, lambda b: b.box(COPPER, 7, 5.5, 8 + ro - 3, 9, 10.5, 8 + ro + 1.3), P / 3 * k, up=0)
    return build


def pipe(m):
    tube(m, -3, 19)
    for z in (-18, 29): tube(m, z, z + 5); ring(m, COPPER, 4.4, 6.2, z + 1.4, z + 3.6, 12)
    for z in (-11, 26): ring(m, DARK, 2.5, 4.2, z, z + 1, 12)


def beam(m): lit(m, GLOW, 2.4, 0, 16)


def booster(m):
    tube(m, -18, 34); m.box(CASING, -6, 0, -9, 22, 5, 25); m.box(METAL, -3, 5, -7, 19, H - 12, 23)
    for i in range(5):
        z = -8 + i * 7; ring(m, METAL, 4.4, 14, z, z + 4, 16)
        if i < 4: lit(m, HEAT, 11.5, z + 4, z + 7, 16)
    m.box(COPPER, 5, H + 13, -6, 11, H + 17, 22)
    for z in (-14, 27): ring(m, COPPER, 4.4, 6.2, z, z + 2.4, 12)


def frame(m):
    top = 60
    m.box(CASING, -32, 0, -32, 48, 6, 48); m.box(METAL, -26, 6, -26, 42, 8, 42, bottom=False)
    for sx in (-1, 1):
        for sz in (-1, 1):
            x, z = 8 + sx * 33, 8 + sz * 33
            m.box(CASING, x - 6, 6, z - 6, x + 6, 64, z + 6, bottom=False); m.box(COPPER, x - 3, 64, z - 3, x + 3, 67, z + 3)
    for z0, z1 in ((-31, -26), (42, 47)): m.box(CASING, -19, top - 2, z0, 35, top + 3, z1); m.box(CASING, z0, top - 2, -19, z1, top + 3, 35)
    # (The beams in, either side.)
    for z0, z1 in ((-34, -24), (40, 50)): ring(m, METAL, 5, 8, z0, z1, 16)
    for z in (-24.6, 39): ring(m, COPPER, 4, 8.6, z, z + 1.6, 16)
    lit(m, GLOW, 1.3, -34, 50)
    lit(m, GLOW, 3, -50, -30); lit(m, GLOW, 3, 46, 66)
    # (Coils laid in its floor, about what's held over it.)
    b = Model()
    d.round8(b, COIL, 14, 18, 8, 9.4, 24); d.round8(b, COPPER, 18, 19, 8, 9, 24)
    m.faces.extend(b.faces)


def gyro(ro, w):
    """A ring about (0, 0, 0), round the beam's way."""
    def build(m):
        ring(m, COIL, ro - w, ro, 8 - w * .6, 8 + w * .6, 28, 0); ring(m, COPPER, ro - .2, ro + .9, 8 - w * .3, 8 + w * .3, 28, 0)
        lit(m, GLOW, ro - w - .1, 8 - w * .22, 8 + w * .22, 28, 0, inward=True)
        for k in range(4): turned(m, lambda b: b.box(METAL, 6.7, 6.7 - w * .4, 8 + ro - w - 1.6, 9.3, 9.3 + w * .4, 8 + ro + 1.6), P / 2 * k, up=0)
    return build


def core(m):
    ball(m, BEAD, 4.6, 14)
    for f in m.faces: f.corners = [(x, y - 8, z) for x, y, z in f.corners]


def line(m):
    ring(m, METAL, 0, 2, 8, 19, 8, 0); ring(m, COPPER, 1.6, 2.7, 8, 9.2, 8, 0); ring(m, COPPER, 1.6, 2.7, 18, 19.2, 8, 0); lit(m, GLOW, 1.5, 19, 24, 8, 0)


def post(m): m.box(METAL, 6.7, 0, 6.7, 9.3, 16, 9.3)


def whole(*parts):
    """[parts] ((what builds it, where it's put, its scale)) as one, for an item: one of the [MIDDLES] by its middle."""
    m = Model()
    for build, (x, y, z), scale in parts:
        b = Model(); build(b)
        for f in b.faces: m.faces.append(Face(f.part, [(a * scale + x, c * scale + y, e * scale + z) for a, c, e in f.corners], (0, 0, 0), f.uv))
    return m


def main():
    parts = {"accel_foot": foot, "accel_ring": containment(15.5), "accel_ring_large": containment(19), "accel_pipe": pipe, "accel_beam": beam, "accel_booster": booster,
             "accel_frame": frame, "accel_gyro_1": gyro(25, 5), "accel_gyro_2": gyro(18.5, 4), "accel_gyro_3": gyro(12.5, 3), "accel_core": core, "accel_line": line, "accel_post": post}
    for name, build in parts.items():
        m = d.made(build); t.write_parts(name, m, middle=name in MIDDLES); print(name, len(m.faces), "faces")
    k = 1 / 5.6; at = (8 - 8 * k, 0, 8 - 8 * k); mid = lambda c: (8 - 8 * c, H * k, 8 - 8 * c)
    t.write_item("accelerator_chamber", t.plain(whole((frame, at, k), (gyro(25, 5), mid(k), k), (core, mid(k * 1.4), k * 1.4))))
    s = 16 / 42; low = (8 - 8 * s, 0, 8 - 8 * s)
    t.write_item("containment_ring", t.plain(whole((foot, low, s), (containment(15.5), (low[0], H * s, -8 * s), s), (containment(19), (low[0], H * s, low[2]), s), (containment(15.5), (low[0], H * s, 16 - 8 * s), s))))
    s = 16 / 52
    t.write_item("accelerator_booster", t.plain(whole((booster, (8 - 8 * s, 0, 8 - 8 * s), s))))
    t.write_item("beam_line", t.plain(whole((line, (0, 8, -8), 1))))


if __name__ == "__main__":
    main()
