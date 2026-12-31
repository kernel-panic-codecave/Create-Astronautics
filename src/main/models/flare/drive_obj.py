#!/usr/bin/env python3
"""The impulse engine's and the warp drives' models (client/flight/ImpulseLook, WarpLook), in inconel, doped aresite and light.
Built of thruster_obj.py's shapes, written as its parts are: one OBJ a part (its texture's), `flare/obj/<model>/<part>`, and each whole
for its item. What's lit is parts of its own (`grille`, `window`, `glow`), coloured as they shine by their looks.

The impulse engine is a deck section, one block, its back up (+Y), laid along X: any number side by side make one long deck.
`impulse_deck` is what each has; `_end` closes its -X end, `_join` meets the next one there (each turned half round for its +X end).

The warp drive is a lit column along Y through its core (`warp_core`, a block, its front +Z), a tier of coils round it over and under:
`warp_tier_<n>` is the nth over the core, its ring (2n + 1) blocks across, round the block of column in it; `warp_cap` ends the last.
`warp_struts` stand round the core. What's under it is what's over it, turned over. `warp_column/glow` is a third of a block of the column's light. `warp_compact` is the
one-block drive. All in pixels from the core block's corner; run from the repository root (overwrites the files).
"""
import math, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import thruster_obj as t
from thruster_obj import Face, Model, CASING, METAL, COPPER, DARK, P

COIL, GRILLE, WINDOW, GLOW, HALO = "coil", "grille", "window", "glow", "halo"
LIT = "astronautics:block/drive_glow"
t.LOOKS.update({COIL: ("astronautics:block/aresite_coil", (1, 1, 1)), GRILLE: (LIT, (1, .42, .16)), WINDOW: (LIT, (.6, .85, 1)), GLOW: (LIT, (.62, .88, 1))})


def prism(m, part, corners, x0, x1):
    """A bar along X from [x0] to [x1], [corners] (y, z) round it."""
    y = sum(c[0] for c in corners) / len(corners); z = sum(c[1] for c in corners) / len(corners)
    for (ay, az), (by, bz) in zip(corners, corners[1:] + corners[:1]):
        out = (0, (ay + by) / 2 - y, (az + bz) / 2 - z)
        m.face(part, [(x0, ay, az), (x1, ay, az), (x1, by, bz), (x0, by, bz)], out)
    m.face(part, [(x0, a, b) for a, b in corners], (-1, 0, 0)); m.face(part, [(x1, a, b) for a, b in corners], (1, 0, 0))


# ---- The impulse deck.

def deck(m):
    m.box(CASING, 0, 0, .6, 16, 7.4, 15.4)
    m.box(METAL, 0, 7.4, 1.4, 16, 12.6, 14.6, bottom=False)
    for z0, z1 in ((.6, 2.6), (13.4, 15.4)): m.box(CASING, 0, 12.6, z0, 16, 15.4, z1)
    # (What shines, under slats leaning over it.)
    m.face(GRILLE, [(0, 12.7, 2.6), (16, 12.7, 2.6), (16, 12.7, 13.4), (0, 12.7, 13.4)], (0, 1, 0), [(0, 0), (16, 0), (16, 16), (0, 16)])
    for k in range(4):
        z = 4.36 + k * 2.16; prism(m, DARK, [(13.3, z), (13.3, z + .6), (14.9, z + .8), (14.9, z + .2)], 0, 16)
    for s in (0, 1):
        z = lambda a: a if s == 0 else 16 - a
        for x in (2, 10.2): coil(m, x, z)
        # (The bead of fuel, seen through its window between the two.)
        m.box(METAL, 6.1, 2, z(.2), 9.9, 6.2, z(.7)); m.face(WINDOW, [(6.7, 2.7, z(.15)), (9.3, 2.7, z(.15)), (9.3, 5.5, z(.15)), (6.7, 5.5, z(.15))], (0, 0, -1 if s == 0 else 1), [(0, 16), (16, 16), (16, 0), (0, 0)])
        m.box(COPPER, 1.2, 8.7, z(.9), 14.8, 9.5, z(1.5)); m.box(COPPER, 1.2, 10.4, z(.9), 14.8, 11.2, z(1.5))
        for x in (3.4, 11): m.box(DARK, x, 8.2, z(.7), x + 1.6, 11.7, z(1.5))
    # (Its glow's sheets, lengthwise so they run on from one section into the next: Flare's, not solid.)
    for z, lean in ((3.4, -1.6), (5.7, -.8), (8, 0), (10.3, .8), (12.6, 1.6)):
        m.face(HALO, [(0, 15, z), (16, 15, z), (16, 23, z + lean), (0, 23, z + lean)], (0, 0, 1))


def coil(m, x, z):
    m.box(COIL, x, 1.2, z(0), x + 3.8, 6.8, z(.8)); m.box(COPPER, x + 1.3, .8, z(-.0), x + 2.5, 7.2, z(1))


def deck_end(m):
    m.box(CASING, 0, 7.4, .6, 1.6, 15.4, 15.4)
    m.box(METAL, -.0, 8.6, 3, 2.2, 14.2, 13); m.box(DARK, 0, 15.4, 3.6, 1.2, 15.8, 12.4)


def deck_join(m):
    m.box(DARK, 0, 12.7, 2.6, .5, 15.2, 13.4); m.box(COIL, 0, 7.4, 1, .9, 12.6, 15)


# ---- The warp drive.

def round8(m, part, ri, ro, y0, y1, n=8):
    """A ring about the column, [n] sided, a side to each way."""
    turn = P / n if n == 8 else 0
    q = lambda r, k: (8 + r / math.cos(P / n) * math.cos(2 * P * k / n + turn), 8 + r / math.cos(P / n) * math.sin(2 * P * k / n + turn))
    ringed(m, part, [q(ri, k) for k in range(n)] if ri else None, [q(ro, k) for k in range(n)], y0, y1)


def square(half, cut):
    """A square's corners about the column, [half] a side from it, its corners cut [cut] along each side."""
    a, b = half, half - cut
    return [(8 + x, 8 + z) for x, z in ((a, -b), (a, b), (b, a), (-b, a), (-a, b), (-a, -b), (-b, -a), (b, -a))]


def ringed(m, part, inner, outer, y0, y1):
    n = len(outer)
    for k in range(n):
        (ax, az), (bx, bz) = outer[k], outer[(k + 1) % n]; mid = ((ax + bx) / 2 - 8, 0, (az + bz) / 2 - 8)
        m.face(part, [(ax, y0, az), (bx, y0, bz), (bx, y1, bz), (ax, y1, az)], mid)
        if inner:
            (cx, cz), (dx, dz) = inner[k], inner[(k + 1) % n]
            m.face(part, [(cx, y0, cz), (dx, y0, dz), (dx, y1, dz), (cx, y1, cz)], tuple(-c for c in mid))
            for y, s in ((y0, -1), (y1, 1)): m.face(part, [(ax, y, az), (bx, y, bz), (dx, y, dz), (cx, y, cz)], (0, s, 0))
    if not inner:
        for y, s in ((y0, -1), (y1, 1)): m.face(part, [(x, y, z) for x, z in outer], (0, s, 0))


COLUMN = 4.6


def tier(n):
    """The [n]th tier over the core: y 0 to 16 over its block's (moved to its place in the drive by its look)."""
    def build(m):
        half = 8 + 16 * n; cut = 14 if n == 1 else 22
        big = square(half - .5, cut)
        inside = square(half - 8.5, cut * .75)
        # (Its ring: casing, a band of light let in round it between two hoops.)
        for y0, y1 in ((3.4, 6.4), (9.6, 12.6)): ringed(m, CASING, inside, big, y0, y1)
        ringed(m, DARK, inside, square(half - 1.7, cut * .96), 6.4, 9.6)
        band = Model(); ringed(band, GLOW, None, square(half - 1.3, cut * .97), 6.9, 9.1)
        for f in band.faces:
            if abs(t.newell(f.corners)[1]) < 1e-6: along(f); m.faces.append(f)
        for y0, y1 in ((2.6, 3.4), (12.6, 13.4)): ringed(m, METAL, square(half - 6.6, cut * .8), square(half - 2.2, cut * .94), y0, y1)
        # (Arms out to it from the column, the coils laid on them.)
        reach = half - 8.5
        def arm(b):
            b.box(METAL, 8 + 6.5, 5, 6.7, 8 + reach + .5, 11, 9.3)
            b.box(COPPER, 8 + 7.6, 11, 7.4, 8 + reach - .6, 11.6, 8.6); b.box(COPPER, 8 + 7.6, 4.4, 7.4, 8 + reach - .6, 5, 8.6)
        m.around(4, arm)
        slant = (half - 8.5) - cut * .375  # (To the middle of the ring's cut corner, each way.)
        def corner(b): b.box(METAL, 8 + 6.8, 5.6, 7, 8 + slant * math.sqrt(2) + .6, 10.4, 9)
        m.around(4, corner, P / 4)
        for k in range(1, n):
            r = 8 + 16 * k; c = 12 if k == 1 else 20
            ringed(m, COIL, square(r - 3.2, c * .85), square(r + 3.2, c), 4.6, 11.4)
            for y0, y1 in ((4.1, 4.6), (11.4, 11.9)): ringed(m, COPPER, square(r - 1.2, c * .9), square(r + 1.2, c * .95), y0, y1)
        # (Collars about the column, its light between them.)
        round8(m, COIL, COLUMN - .2, 7.6, 1.2, 3.6); round8(m, METAL, COLUMN - .2, 7, 6, 10); round8(m, COIL, COLUMN - .2, 7.6, 12.4, 14.8)
    return build


def along(f):
    """[f], a side's lit band: its light runs along it, whole times."""
    a, b = f.corners[0], f.corners[1]
    flat = math.hypot(a[0] - b[0], a[2] - b[2]) if abs(a[1] - b[1]) < 1e-6 else math.hypot(b[0] - f.corners[2][0], b[2] - f.corners[2][2])
    n = max(1, round(flat / 16)) * 16
    low = min(c[1] for c in f.corners); start = min(f.corners, key=lambda c: (c[0], c[2]))
    f.uv = [(math.hypot(c[0] - start[0], c[2] - start[2]) / flat * n, 0 if c[1] > low + 1e-6 else 16) for c in f.corners]


def column(m):
    lit(m, COLUMN, 0, 16 / 3)


def cap(m):
    """What ends the column, on its last tier: its light coming out of the top through a hoop."""
    round8(m, METAL, COLUMN - .2, 6.6, 15, 16.4); drum = Model(); round8(drum, GLOW, 0, COLUMN, 16, 18.6)
    for f in drum.faces:
        up = t.newell(f.corners)[1]
        if abs(up) < 1e-6: along(f)
        if up > -1e-6: m.faces.append(f)


def struts(m):
    """Between the first tiers over and under a core: four posts off its corners."""
    def post(b):
        b.box(METAL, 8 + 18.6, -5, 6.8, 8 + 21, 21, 9.2); b.box(COPPER, 8 + 18.2, 6.6, 6.4, 8 + 21.4, 9.4, 9.6)
    m.around(4, post, P / 4)


def lit(m, radius, y0, y1):
    drum = Model(); round8(drum, GLOW, 0, radius, y0, y1)
    for f in drum.faces:
        if abs(t.newell(f.corners)[1]) < 1e-6: along(f); m.faces.append(f)


def front(m, far):
    """A frame on a drive's front, the way it takes its ship: its setting's in it."""
    for a, b in ((3, 4.4), (11.6, 13)): m.box(METAL, a, 3.2, far - 2, b, 12.8, far); m.box(METAL, 4.4, a, far - 1.8, 11.6, b, far - .2)


def core(m):
    """The core's block: the brightest of the column between two hoops, framed on its front."""
    lit(m, 5.6, 2.4, 13.6)
    for y0, y1 in ((0, 2), (14, 16)): ringed(m, CASING, None, square(7.9, 3.6), y0, y1)
    for y0, y1 in ((2, 3.2), (12.8, 14)): round8(m, METAL, 0, 6.8, y0, y1)
    m.around(4, lambda b: b.box(COPPER, 8 + 6.4, 2, 6.9, 8 + 8.2, 14, 9.1), P / 4)
    front(m, 15.8)


def compact(m):
    """The one-block drive: a hoop of aresite over and under a core of its own, its front as the big one's."""
    for y0, y1 in ((0, 2.2), (13.8, 16)): ringed(m, CASING, None, square(8, 4), y0, y1)
    for y0, y1 in ((2.2, 4.4), (11.6, 13.8)): round8(m, COIL, 0, 6.6, y0, y1)
    for y0, y1 in ((4.4, 5), (11, 11.6)): round8(m, COPPER, 0, 5.4, y0, y1)
    lit(m, 4.4, 5, 11); round8(m, METAL, 4.2, 5, 7.4, 8.6)
    m.around(4, lambda b: b.box(METAL, 8 + 6.8, 2.2, 6.9, 8 + 8.8, 13.8, 9.1), P / 4)
    front(m, 15.8)


def made(build, plain=True):
    m = Model(); build(m)
    return t.plain(m) if plain else m


def moved(m, by=(0, 0, 0), over=False):
    """[m] moved [by], or turned over about X first (as what's under the core is)."""
    out = m.like()
    for f in m.faces:
        c = [(x, 16 - y, 16 - z) if over else (x, y, z) for x, y, z in f.corners]
        out.faces.append(Face(f.part, [tuple(a + b for a, b in zip(p, by)) for p in c], (0, 0, 0), t.grid_uv(f)))
    return out


def half_turn(m):
    out = m.like()
    for f in m.faces: out.faces.append(Face(f.part, [(16 - x, y, 16 - z) for x, y, z in f.corners], (0, 0, 0), t.grid_uv(f)))
    return out


def whole(tiers, parts):
    """The drive as it's built, [tiers] high each way."""
    out = Model(); out.faces += parts["warp_core"].faces + parts["warp_struts"].faces
    for over in (False, True):
        way = -1 if over else 1
        for n in range(1, tiers + 1):
            out.faces += moved(parts["warp_tier_%d" % n], (0, way * 16 * n, 0), over).faces
            for k in range(3): out.faces += moved(moved(parts["warp_column"], (0, k * 16 / 3, 0)), (0, way * 16 * n, 0), over).faces
        out.faces += moved(parts["warp_cap"], (0, way * 16 * tiers, 0), over).faces
    return out


def models():
    parts = {"impulse_deck": made(deck), "impulse_deck_end": made(deck_end), "impulse_deck_join": made(deck_join), "warp_core": made(core), "warp_compact": made(compact), "warp_column": made(column), "warp_cap": made(cap), "warp_struts": made(struts)}
    parts.update({"warp_tier_%d" % n: made(tier(n)) for n in range(1, 5)})
    return parts


def main():
    parts = models()
    for name, m in parts.items():
        t.write_parts(name, m); print(name, len(m.faces), "faces")
    one = Model(); one.faces = [f for f in parts["impulse_deck"].faces if f.part != HALO] + parts["impulse_deck_end"].faces + half_turn(parts["impulse_deck_end"]).faces
    t.write_item("impulse_engine", one); t.write_item("warp_core", parts["warp_core"]); t.write_item("compact_warp_drive", parts["warp_compact"])


if __name__ == "__main__":
    main()
