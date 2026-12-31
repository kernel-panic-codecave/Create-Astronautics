#!/usr/bin/env python3
"""Thrusters' models (client/flight/FlightLooks: ThrusterLook) and their Flare effects' shells (ThrusterShells;
FlareThrusterAssets sizes templates from them): open machinery on a plate of casing, the nozzle
standing clear of it; the RCS block a hub on the hull, four small nozzles round it.

One low-poly OBJ a part, `flare/obj/<model>/<part>`: each part's one texture's (LOOKS, as ThrusterLook's):
- `casing` (styled as another block by Copycat) and, on large ones, `panel`: the same plate in its own casing, one frame
  round the whole of it, as Create's connected textures make it;
- `metal`, `nozzle`, `fan` (inconel; the fan turns), `nozzle_<part>` (what tilts with the nozzle on its gimbal), `copper`, `vessel`, `frame`, `dark`, `plasma`;
- for the effects alone: `heat` and `heat_inner` (just outside and inside a bell), `emitter` (an ion engine's plasma); and an
  RCS block's `jet`: one of its nozzles, upright about the middle they point out from, for its size.
A closed form's are in `<model>_closed`. And each kind whole, for its item and its broken bits: `models/block/thruster/<kind>.obj` (.mtl, .json).

Written in pixels (a sixteenth of a block) from the main block's corner, the thruster facing up (+Y, its nozzle's way):
1x1x2 small, the plate at the bottom; the large ones (3x3x3 round the main block) the same shapes three times as wide,
with finer detail. A file's "# uv own" says faces with a vt have their own uv (in blocks: whole textures), the others the
block grid's; "# closed", that they all face out, and need no backs (FlightMeshes). Run from the repository root
(overwrites the files).
"""
import json, math, os, shutil, sys

OUT = "src/main/resources/assets/astronautics/flare/obj"
MODELS = "src/main/resources/assets/astronautics/models/block/thruster"
P = math.pi
CASING, PANEL, METAL, NOZZLE, FAN, COPPER, VESSEL, FRAME, DARK, PLASMA = "casing", "panel", "metal", "nozzle", "fan", "copper", "vessel", "frame", "dark", "plasma"
HEAT, HEAT_INNER, EMITTER, JET = "heat", "heat_inner", "emitter", "jet"
SWIVEL = "nozzle_"  # (parts that tilt with the nozzle)
HUB = 6.5  # (how high an RCS block's nozzles point out)
# (As ThrusterLook's: each part's texture and its colour over it.)
INCONEL, CASE = "astronautics:block/inconel_block", "astronautics:block/inconel_casing"
LOOKS = {
    CASING: (CASE, (1, 1, 1)), PANEL: (CASE, (1, 1, 1)),
    METAL: (INCONEL, (1, 1, 1)), NOZZLE: (INCONEL, (0.9, 0.9, 0.9)), FAN: (INCONEL, (1, 1, 1)),
    COPPER: ("create:block/copper/copper_roof_top", (1, 1, 1)), VESSEL: ("create:block/fluid_tank", (1, 1, 1)),
    FRAME: ("create:block/industrial_iron_block", (1, 1, 1)), DARK: ("create:block/dark_metal_block", (1, 1, 1)),
    PLASMA: ("minecraft:block/smooth_stone", (0.45, 0.28, 0.6)),
}
LOOKS.update({SWIVEL + part: LOOKS[part] for part in (METAL, COPPER, DARK)})


def newell(c):
    n = [0.0, 0.0, 0.0]
    for (ax, ay, az), (bx, by, bz) in zip(c, c[1:] + c[:1]):
        n[0] += (ay - by) * (az + bz); n[1] += (az - bz) * (ax + bx); n[2] += (ax - bx) * (ay + by)
    return n


def dot(a, b):
    return sum(x * y for x, y in zip(a, b))


class Face:
    """A polygon of a part, wound to face [out]; its own [uv] (pixels), or None for the block grid's."""

    def __init__(self, part, corners, out, uv=None):
        corners = [tuple(map(float, c)) for c in corners]
        if dot(newell(corners), out) < 0:
            corners = corners[::-1]; uv = uv[::-1] if uv else None
        self.part, self.corners, self.uv = part, corners, uv


class Model:
    def __init__(self, sides=16, grid=1.0, blades=9):
        self.faces, self.sides, self.fine, self.blades = [], sides, grid, blades

    def face(self, part, corners, out, uv=None):
        self.faces.append(Face(part, corners, out, uv))

    def add(self, other, angle=0.0):
        """[other], turned about the nozzle's axis."""
        c, s = math.cos(angle), math.sin(angle)
        turn = lambda p: (8 + (p[0] - 8) * c + (p[2] - 8) * s, p[1], 8 - (p[0] - 8) * s + (p[2] - 8) * c)
        for f in other.faces:
            new = Face(f.part, [turn(p) for p in f.corners], (0, 0, 0), f.uv)
            self.faces.append(new)

    def like(self):
        return Model(self.sides, self.fine, self.blades)

    def around(self, count, build, offset=0.0):
        m = self.like(); build(m)
        for k in range(count):
            self.add(m, 2 * P * k / count + offset)

    def swivel(self, build):
        """What's [build]t tilts with its nozzle: parts of their own (`nozzle_<part>`), on its pivot."""
        m = self.like(); build(m)
        for f in m.faces:
            if f.part not in (NOZZLE, HEAT, HEAT_INNER): f.part = SWIVEL + f.part
            self.faces.append(f)

    def box(self, part, x0, y0, z0, x1, y1, z1, bottom=True):
        x0, x1, y0, y1, z0, z1 = min(x0, x1), max(x0, x1), min(y0, y1), max(y0, y1), min(z0, z1), max(z0, z1)
        for x, s in ((x0, -1), (x1, 1)): self.face(part, [(x, y0, z0), (x, y0, z1), (x, y1, z1), (x, y1, z0)], (s, 0, 0))
        for y, s in ((y0, -1), (y1, 1)):
            if s > 0 or bottom: self.face(part, [(x0, y, z0), (x1, y, z0), (x1, y, z1), (x0, y, z1)], (0, s, 0))
        for z, s in ((z0, -1), (z1, 1)): self.face(part, [(x0, y0, z), (x1, y0, z), (x1, y1, z), (x0, y1, z)], (0, 0, s))

    def lathe(self, part, profile, inward=False, sides=None, at=(8, 8)):
        """Round Y through (radius, y): its texture wrapped round it, whole times, and run along it."""
        n = sides or self.sides
        repeats = max(1, round(2 * P * max(r for r, _ in profile) / 16)); run = 0.0
        q = lambda r, k, y: (at[0] + r * math.cos(2 * P * (k + .5) / n), y, at[1] + r * math.sin(2 * P * (k + .5) / n))
        for (r0, y0), (r1, y1) in zip(profile, profile[1:]):
            length = math.hypot(r1 - r0, y1 - y0)
            for k in range(n):
                a = 2 * P * (k + 1) / n
                out = ((y1 - y0) * math.cos(a), r0 - r1, (y1 - y0) * math.sin(a))
                if inward: out = tuple(-c for c in out)
                u0, u1 = k * repeats * 16 / n, (k + 1) * repeats * 16 / n
                corners = [q(r0, k, y0), q(r0, k + 1, y0), q(r1, k + 1, y1), q(r1, k, y1)]
                uv = [(u0, -run), (u1, -run), (u1, -run - length), (u0, -run - length)]
                self.face(part, corners, out, uv)
            run += length

    def shell(self, part, profile, thick, inside=None):
        """A wall [thick] inside [profile] (its inner face [inside]'s), its ends closed."""
        inner = [(r - thick, y) for r, y in profile]
        self.lathe(part, profile); self.lathe(inside or part, inner, inward=True)
        (r0, y0), (r1, y1) = profile[0], profile[-1]
        self.lathe(part, [(r0, y0), (r0 - thick, y0)][::-1]); self.lathe(part, [(r1, y1), (r1 - thick, y1)])
        # (The bottom end faces down.)
        for f in self.faces[-2 * self.sides:-self.sides]:
            if newell(f.corners)[1] > 0: f.corners.reverse(); f.uv.reverse()

    def disc(self, part, radius, y, up=True, sides=None, at=(8, 8)):
        n = sides or self.sides
        q = lambda k: (at[0] + radius * math.cos(2 * P * (k + .5) / n), y, at[1] + radius * math.sin(2 * P * (k + .5) / n))
        for k in range(0, n - 2, 2):  # (Fans of four corners.)
            self.face(part, [q(0), q(k + 1), q(k + 2)] + ([q(k + 3)] if k + 3 < n else []), (0, 1 if up else -1, 0))

    def drum(self, part, radius, y0, y1, sides=8, at=(8, 8)):
        self.lathe(part, [(radius, y0), (radius, y1)], sides=sides, at=at); self.disc(part, radius, y1, sides=sides, at=at); self.disc(part, radius, y0, False, sides=sides, at=at)

    def hoop(self, part, profile, y, height, out):
        a, b = radius_at(profile, y), radius_at(profile, y + height)
        self.lathe(part, [(a - .1, y), (a + out, y), (b + out, y + height), (b - .1, y + height)])

    def pipe(self, part, points, wide=1.5):
        for a, b in zip(points, points[1:]):
            self.box(part, *[min(x, y) - wide / 2 for x, y in zip(a, b)], *[max(x, y) + wide / 2 for x, y in zip(a, b)])

    def plate(self, hole, y0, y1, bottom=True, top=True):
        """A plate of casing, square, with a round hole through it (or none)."""
        for (ax, az), (bx, bz), out in (((0, 0), (16, 0), (0, 0, -1)), ((16, 0), (16, 16), (1, 0, 0)), ((16, 16), (0, 16), (0, 0, 1)), ((0, 16), (0, 0), (-1, 0, 0))):
            self.face(CASING, [(ax, y0, az), (bx, y0, bz), (bx, y1, bz), (ax, y1, az)], out)
        for y, s in ((y0, -1), (y1, 1)):
            if not (top if s > 0 else bottom): continue
            if not hole:
                self.face(CASING, [(0, y, 0), (16, y, 0), (16, y, 16), (0, y, 16)], (0, s, 0)); continue
            n = self.sides
            for k in range(n):
                t = [2 * P * (j + .5) / n for j in (k, k + 1)]
                ends = [(8 + 8 * math.cos(a) / max(abs(math.cos(a)), abs(math.sin(a))), 8 + 8 * math.sin(a) / max(abs(math.cos(a)), abs(math.sin(a)))) for a in t]
                (ax, az), (bx, bz) = ends
                edge = [(ax, y, az)]
                if abs(ax - bx) > 1e-6 and abs(az - bz) > 1e-6:  # (round a corner)
                    edge.append((16. if ax + bx > 16 else 0., y, 16. if az + bz > 16 else 0.))
                edge.append((bx, y, bz))
                self.face(CASING, [(8 + hole * math.cos(t[0]), y, 8 + hole * math.sin(t[0]))] + edge + [(8 + hole * math.cos(t[1]), y, 8 + hole * math.sin(t[1]))], (0, s, 0))


def radius_at(profile, y):
    for (r0, y0), (r1, y1) in zip(profile, profile[1:]):
        if y0 - 1e-6 <= y <= y1 + 1e-6 and y1 > y0:
            return r0 + (r1 - r0) * (y - y0) / (y1 - y0)
    raise ValueError(y)


# ---- The kinds.

BELL = [(2.6, 16), (2.3, 17.5), (3.3, 19.5), (4.9, 22.5), (6.1, 26), (6.9, 29.5), (7.2, 32)]


def bell(m, profile, thick, hoops, lip, out, ribs=8, heat=True):
    """A bell: its wall, copper hoops (cooling pipes) round it, ribs along it; its heat's shells just off its faces."""
    m.shell(NOZZLE, profile, thick, inside=DARK)
    for y in hoops: m.hoop(COPPER, profile, y, .9, out)
    m.hoop(COPPER, profile, profile[-1][1] - lip, lip - .02, out)
    def rib(b):
        for (r0, y0), (r1, y1) in zip(profile[1:], profile[2:]):
            w, o = .35, .3
            for s in (-w, w): b.face(METAL, [(8 + r0 - .1, y0, 8 + s), (8 + r0 + o, y0, 8 + s), (8 + r1 + o, y1, 8 + s), (8 + r1 - .1, y1, 8 + s)], (0, 0, s))
            b.face(METAL, [(8 + r0 + o, y0, 8 - w), (8 + r0 + o, y0, 8 + w), (8 + r1 + o, y1, 8 + w), (8 + r1 + o, y1, 8 - w)], (y1 - y0, r0 - r1, 0))
    if ribs: m.around(ribs, rib, P / 16)
    if heat:
        m.lathe(HEAT, [(r + .06, y) for r, y in profile]); m.lathe(HEAT_INNER, [(r - thick - .06, y) for r, y in profile], inward=True)


def hydrogen(m):
    """A rocket: its chamber in an iron frame, a turbopump and its pipes either side, and the bell."""
    m.plate(None, 0, 3)
    for x, z in ((1.2, 1.2), (12.8, 1.2), (1.2, 12.8), (12.8, 12.8)): m.box(FRAME, x, 3, z, x + 2, 11.5, z + 2, bottom=False)
    for z in (1.2, 12.8): m.box(FRAME, 1.2, 11.5, z, 14.8, 13, z + 2)
    for x in (1.2, 12.8): m.box(FRAME, x, 11.5, 3.2, x + 2, 13, 12.8)
    chamber = [(1.8, 3), (1.8, 4.5), (3.7, 6), (3.7, 12.5), (2.6, 16)]
    m.lathe(VESSEL, chamber)
    for y in (6.6, 10.6): m.hoop(METAL, chamber, y, 1, .5)
    def pump(b):
        b.drum(METAL, 1.9, 4, 9.5, at=(13.4, 8)); b.drum(DARK, 1.2, 9.5, 10.6, at=(13.4, 8))
        b.pipe(COPPER, [(13.4, 11, 8), (13.4, 15.3, 8), (10.4, 15.3, 8)], 1.6)
        b.pipe(COPPER, [(13.4, 5, 8), (13.4, 5, 11.6), (9, 5, 11.6), (9, 5, 10)], 1.4)
    m.around(2, pump)
    m.around(4, lambda b: b.box(METAL, 13.2, 3, 7.2, 14.8, 4, 8.8, bottom=False), P / 4)
    m.swivel(lambda b: bell(b, BELL, .6, (18.6, 22.5, 26.5), 1.2, .45))


def ion(m):
    """An ion engine: copper coils stacked along its chamber, tied by four rods, and the grid its plasma comes through."""
    m.plate(None, 0, 3)
    m.lathe(DARK, [(5, 3), (5, 19.6)])
    for y in (4, 8, 12, 16): m.lathe(COPPER, [(4.9, y), (6.2, y), (6.2, y + 2.4), (4.9, y + 2.4)])
    m.around(4, lambda b: b.box(METAL, 14, 3, 7.2, 15.6, 20.5, 8.8, bottom=False), P / 4)
    ion_grid(m)


def ion_grid(m):
    housing = [(7.3, 19.6), (7.3, 23.4)]
    m.shell(NOZZLE, housing, 1.2, inside=DARK); m.hoop(METAL, housing, 22.3, 1.1, .45); m.hoop(METAL, housing, 19.62, 1.1, .45)
    m.disc(DARK, 6.2, 19.7, False); m.disc(PLASMA, 6.15, 22.2); m.disc(EMITTER, 6.1, 22.35)
    r, bar, x = 6.15, .35 * m.fine, -6.15 + m.fine
    while x < r:
        h = math.sqrt(r * r - x * x)
        m.box(DARK, 8 + x - bar, 22.5, 8 - h, 8 + x + bar, 23, 8 + h); m.box(DARK, 8 - h, 22.48, 8 + x - bar, 8 + h, 23.02, 8 + x + bar)
        x += 1.9 * m.fine


def fan(m, radius, hub, y):
    chord, pitch = 4.2 * 9 / m.blades, .5
    d, h = chord / 2 * math.cos(pitch), chord / 2 * math.sin(pitch)
    def blade(b):
        c = [(8 + hub * .7, y - h, 8 - d * .7), (8 + radius, y - h, 8 - d * 1.1), (8 + radius, y + h, 8 + d * 1.1), (8 + hub * .7, y + h, 8 + d * .7)]
        for s in (1, -1): b.face(FAN, c, (0, s, 0))
    m.around(m.blades, blade, .2)
    m.lathe(FAN, [(.05, y - 3.2), (hub * .6, y - 2.4), (hub, y - .4), (hub, y + 2)], sides=12)
    m.disc(FAN, hub, y + 2, sides=12)


def atmospheric(m):
    """A turbine: its fan in the intake, its core in the open between two cowls, its jet pipe narrowing."""
    m.plate(6.9, 0, 3)
    m.shell(METAL, [(6.95, -.02), (6.95, 3)], .7)
    cowl = [(7.3, 3), (7.3, 9)]
    m.shell(FRAME, cowl, .6, inside=DARK); m.hoop(METAL, cowl, 7.98, 1, .45)
    core = [(2.4, 8), (3.6, 10), (3.6, 22), (3.2, 23)]
    m.lathe(VESSEL, core); m.disc(DARK, 2.4, 8, False)
    for y in (12, 15, 18): m.hoop(METAL, core, y, 1.2, .8)
    m.around(4, lambda b: b.box(FRAME, 12.4, 8, 7.3, 14.6, 23, 8.7), P / 4)
    m.around(4, lambda b: b.box(COPPER, 11.4, 10.5, 7.4, 12.5, 20.5, 8.6))
    m.lathe(DARK, [(2.8, 22.6), (.1, 30)])
    turbine_ends(m)


def turbine_ends(m):
    jet = [(6.6, 22), (5.9, 26), (4.9, 32)]
    m.swivel(lambda b: (b.shell(NOZZLE, jet, .6, inside=DARK), b.hoop(METAL, jet, 30.88, 1.1, .45), b.hoop(METAL, jet, 22.02, 1.1, .45)))
    fan(m, 6.1, 1.9, 3.6)


# Closed (a block used on them: Copycat): their machinery in a block of casing, their nozzles where they were.

def hydrogen_closed(m):
    m.plate(None, 0, 14.5, top=False); m.plate(5.7, 14.5, 16, bottom=False)
    m.lathe(DARK, [(5.7, 13), (5.7, 16)], inward=True); m.disc(DARK, 5.7, 13)
    m.around(4, lambda b: b.box(METAL, 11.8, 13, 7, 13.0, 15, 9, bottom=False), P / 4)
    m.lathe(DARK, [(3.8, 13), (3.8, 15.4), (2.6, 16.2)])
    m.swivel(lambda b: bell(b, BELL, .6, (18.6, 22.5, 26.5), 1.2, .45))


def ion_closed(m):
    m.plate(None, 0, 16)
    m.lathe(DARK, [(5.6, 16), (5.6, 19.6)])
    for y in (16.3, 18): m.lathe(COPPER, [(5.5, y), (6.8, y), (6.8, y + 1.2), (5.5, y + 1.2)])
    ion_grid(m)


def atmospheric_closed(m):
    m.plate(6.9, 0, 3); m.plate(7.3, 13, 16)
    for x in (0, 13.6):
        for z in (0, 13.6): m.box(CASING, x, 3, z, x + 2.4, 13, z + 2.4, bottom=False)
    m.shell(METAL, [(6.95, -.02), (6.95, 3)], .7)
    duct = [(7.25, 3), (7.25, 20), (6.6, 22)]
    m.shell(FRAME, duct, .6, inside=DARK); m.hoop(METAL, duct, 17.5, 1.1, .45)
    m.lathe(DARK, [(2.4, 8), (2.8, 10), (2.8, 22.6), (.1, 30)]); m.disc(DARK, 2.4, 8, False)
    m.around(4, lambda b: b.box(DARK, 10, 10, 7.5, 15, 12, 8.5), P / 4)
    turbine_ends(m)


def rcs(m):
    """An RCS block: a hub of casing on a foot, and round it four small nozzles, each pointing its own way."""
    m.box(CASING, 1.5, 0, 1.5, 14.5, 2, 14.5)
    m.around(4, lambda b: b.box(METAL, 13, 2, 7.2, 14, 2.8, 8.8, bottom=False), P / 4)
    m.box(CASING, 4, 2, 4, 12, 11, 12, bottom=False)
    m.drum(METAL, 3, 11, 11.6, sides=8); m.drum(DARK, 1.6, 11.6, 12, sides=8)
    # (One, upright, its axis through the hub's middle, HUB up; then laid along each way.)
    def jet(b):
        profile = [(1.5, 4), (1.3, 4.9), (2.4, 6.4), (3.1, 8)]
        b.lathe(DARK, [(2.2, 4), (2.2, 4.5), (1.4, 4.5)], sides=12)
        b.sides = 12; bell(b, profile, .45, (), .8, .35, ribs=0, heat=False)
    upright = m.like(); jet(upright)
    laid = m.like()
    for f in upright.faces:  # (From up to +X.)
        laid.faces.append(Face(f.part, [(8 + y, HUB - (x - 8), z) for x, y, z in f.corners], (0, 0, 0), f.uv))
    for k in range(4): m.add(laid, k * P / 2)
    # (Feed pipes down the hub's corners.)
    m.around(4, lambda b: b.box(COPPER, 12.7, 2, 7.3, 14.1, 9.6, 8.7, bottom=False), P / 4)
    for f in upright.faces:
        if f.part == NOZZLE: m.faces.append(Face(JET, f.corners, (0, 0, 0), f.uv))


def large(build):
    """[build]'s shapes at 3x3x3, finer: three times as wide, its plate as thick as a small one's, its nozzle twice as long."""
    m = Model(24, .45, 13); build(m)
    tall = (lambda y: y * 1.5) if build in (atmospheric, atmospheric_closed) else (lambda y: y if y < 16 else 16 + 2 * (y - 16))
    for f in m.faces:
        f.corners = [(x * 3 - 16, tall(y) - 16, z * 3 - 16) for x, y, z in f.corners]
        if f.uv: f.uv = [(u * 3, v * 2) for u, v in f.uv]
    plain(m)
    # (The plate again, in its own casing: framed round the whole.)
    for f in [f for f in m.faces if f.part == CASING]: m.faces += framed(f, 24 if build is atmospheric_closed else 16)
    return m


def clip(corners, value):
    """[corners] (tuples of coordinates) clipped to where [value] is 0 or more."""
    out = []
    for a, b in zip(corners, corners[1:] + corners[:1]):
        da, db = value(a), value(b)
        if da >= -1e-7: out.append(a)
        if (da > 1e-7 and db < -1e-7) or (da < -1e-7 and db > 1e-7):
            t = da / (da - db); out.append(tuple(x + (y - x) * t for x, y in zip(a, b)))
    return out


def grid_uv(f):
    """[f]'s uv (pixels): its own, or the block grid's as FlightMeshes gives it."""
    if f.uv: return f.uv
    x, y, z = map(abs, newell(f.corners))
    if y >= x and y >= z: return [(p[0], p[2]) for p in f.corners]
    return [(p[2] if x >= z else p[0], -p[1]) for p in f.corners]


def plain(m):
    """Trim and blades take inconel from within its block's border: no seam across a small piece."""
    for i, f in enumerate(m.faces):
        if f.part not in (METAL, FAN, SWIVEL + METAL): continue
        uv = grid_uv(f); low = [min(c[k] for c in uv) for k in (0, 1)]; size = [max(c[k] for c in uv) - low[k] for k in (0, 1)]
        scale = [min(1, 12 / max(s, 1e-6)) for s in size]
        at = [2 + (i * step) % max(1, int(12.99 - s * c)) for step, s, c in zip((5, 3), size, scale)]
        f.uv = [tuple(at[k] + (c[k] - low[k]) * scale[k] for k in (0, 1)) for c in uv]
    return m


# (Its edges six pixels of the casing's, its middle the six in the texture's middle, over and over.)
FRAME_LINES = [(-16, -10)] + [(-10 + 6 * i, -4 + 6 * i) for i in range(6)] + [(26, 32)]


def framed(f, height):
    """A large plate's face cut so the casing's frame runs round all of it, its middle repeated within."""
    uv = grid_uv(f); flat = abs(newell(f.corners)[1]) > 1e-6
    points = [c + tuple(t) for c, t in zip(f.corners, uv)]
    base = lambda a: 0 if a < -10 else (10 if a >= 26 else 5)
    # (A side's v, down from 0 at y 0: its own rows from its bottom, y -16, up; a taller one's its frame's again at its top.)
    sides = [(0, 16, 0)] if height == 16 else [(6, 16, 0), (2, 6, 4), (-8, 2, 8)]
    out = []
    for u0, u1 in FRAME_LINES:
        for v0, v1, shift in [(a, b, base(a) - a) for a, b in FRAME_LINES] if flat else sides:
            piece = clip(clip(points, lambda p: p[3] - u0), lambda p: u1 - p[3])
            if piece: piece = clip(clip(piece, lambda p: p[4] - v0), lambda p: v1 - p[4])
            if len(piece) < 3: continue
            new = [(p[3] - u0 + base(u0), p[4] + shift) for p in piece]
            out.append(Face(PANEL, [p[:3] for p in piece], (0, 0, 0), new))
    return out


# ---- Writing them.

def write_parts(model, m, middle=False):
    """[m]'s parts; made about (8, 0, 8), its own [middle], for a look to turn and place by that."""
    folder = os.path.join(OUT, model)
    shutil.rmtree(folder, ignore_errors=True); os.makedirs(folder)
    for part in dict.fromkeys(f.part for f in m.faces):
        faces = [f for f in m.faces if f.part == part]
        # (What tilts together turns about one place: its nozzle's lowest.)
        tilts = part.startswith(NOZZLE) or part in (HEAT, HEAT_INNER)
        base = 0 if part == JET or middle else min(p[1] for f in m.faces if f.part == part or tilts and f.part == NOZZLE for p in f.corners)
        with open(os.path.join(folder, part + ".obj"), "w") as out:
            out.write("# Thruster part (src/main/models/flare/thruster_obj.py)\n# pivot %.4f %.4f %.4f\n# uv own\n# closed\n" % ((0, 0, 0) if middle else (.5, (HUB if part == JET else base) / 16, .5)))
            count = uvs = 0
            for f in faces:
                for x, y, z in f.corners: out.write("v %.4f %.4f %.4f\n" % ((x - 8) / 16, (y - base) / 16, (z - 8) / 16))
                n = len(f.corners)
                if f.uv:
                    for u, v in f.uv: out.write("vt %.5f %.5f\n" % (u / 16, v / 16))
                    out.write("f " + " ".join("%d/%d" % (count + i + 1, uvs + i + 1) for i in range(n)) + "\n"); uvs += n
                else: out.write("f " + " ".join(str(count + i + 1) for i in range(n)) + "\n")
                count += n


def cells(f):
    """[f] cut to whole textures: the corners (place, then uv, in textures) of each piece, by the texture it's on."""
    points = [tuple(c) + (u / 16, v / 16) for c, (u, v) in zip(f.corners, grid_uv(f))]
    us, vs = [p[3] for p in points], [p[4] for p in points]
    for cu in range(math.floor(min(us) + 1e-6), max(math.ceil(max(us) - 1e-6), math.floor(min(us) + 1e-6) + 1)):
        for cv in range(math.floor(min(vs) + 1e-6), max(math.ceil(max(vs) - 1e-6), math.floor(min(vs) + 1e-6) + 1)):
            piece = points
            for test in (lambda p: p[3] - cu, lambda p: cu + 1 - p[3], lambda p: p[4] - cv, lambda p: cv + 1 - p[4]):
                piece = clip(piece, test)
                if len(piece) < 3: break
            if len(piece) >= 3: yield (cu, cv), piece


def joined(faces):
    """The tile (across, down) of the sheet of joined casing for each of [faces]' textures, as JoinedCasing works it out in the game: {(face, texture): tile}."""
    def unit(v): l = math.sqrt(dot(v, v)) or 1; return tuple(c / l for c in v)
    less = lambda a, b: tuple(x - y for x, y in zip(a, b))
    pieces = []  # (its texture's key, its way, its corners)
    for i, f in enumerate(faces):
        n = unit(newell(f.corners)); plane = tuple(round(c, 3) for c in n) + (round(dot(n, f.corners[0]), 2),)
        for cell, piece in cells(f): pieces.append(((i if f.uv else plane, cell), n, piece, (i, cell)))
    groups = {}
    for key, n, piece, _ in pieces: groups.setdefault(key, (n, []))[1].append(piece)
    def rims(piece, cell, side):
        k, at = {"left": (3, cell[0]), "right": (3, cell[0] + 1), "up": (4, cell[1]), "down": (4, cell[1] + 1)}[side]
        return [(a[:3], b[:3]) for a, b in zip(piece, piece[1:] + piece[:1]) if abs(a[k] - at) < 1e-4 and abs(b[k] - at) < 1e-4 and math.dist(a[:3], b[:3]) > .03]
    def runs(rim, piece):
        long = math.dist(*rim); way = unit(less(rim[1], rim[0]))
        def along(p):
            o = less(p, rim[0]); t = dot(o, way); return t if math.dist(o, tuple(t * c for c in way)) < .03 else None
        for a, b in zip(piece, piece[1:] + piece[:1]):
            s, e = along(a[:3]), along(b[:3])
            if s is not None and e is not None and min(max(s, e), long) - max(min(s, e), 0) > .06: return True
        return False
    tiles = {}
    for key, (n, own) in groups.items():
        cell = key[1]; others = [(o, p) for k, o, p, _ in pieces if k != key and dot(o, n) > .8]
        on = {side: any(runs(rim, p) for q in own for rim in rims(q, cell, side) for _, p in others) for side in ("left", "right", "up", "down")}
        def corner(across, down):
            if not (on[across] and on[down]): return False
            u, v = cell[0] + (across == "right"), cell[1] + (down == "down")
            at = next((p[:3] for q in own for p in q if abs(p[3] - u) < 1e-4 and abs(p[4] - v) < 1e-4), None)
            # (Any other's corner there, besides the two that are joined to its sides.)
            return at is None or sum(1 for k in {k for k, o, p, _ in pieces if k != key and dot(o, n) > .99 and any(math.dist(c[:3], at) < .03 for c in p)}) > 2
        up, down, left, right = on["up"], on["down"], on["left"], on["right"]
        tl, tr, bl, br = corner("left", "up"), corner("right", "up"), corner("left", "down"), corner("right", "down")
        x, y = up + 2 * down, left + 2 * right
        borders = 4 - up - down - left - right
        # (How Create lays its sheets out: its AllCTTypes.OMNIDIRECTIONAL.)
        if borders == 0: x += tr + 2 * tl; y += 2 * br + bl
        if borders == 1:
            for row, off, a, b in ((4, right, bl, tl), (5, left, br, tr), (6, down, tl, tr), (7, up, bl, br)):
                if not off and (a or b): x, y = a + 2 * b - 1, row
        if borders == 2 and (tl or tr or bl or br): x += 3
        tiles[key] = (x, y)
    return {own: tiles[key] for key, _, _, own in pieces}


def write_item(name, m):
    """[m] whole, scaled into one block, each face cut to whole textures, its casing joined. Its [LOOKS]' parts, in their order."""
    os.makedirs(MODELS, exist_ok=True)
    points = [p for f in m.faces for p in f.corners]
    low = [min(p[i] for p in points) for i in range(3)]; high = [max(p[i] for p in points) for i in range(3)]
    size = max(h - l for l, h in zip(low, high)); place = lambda p: [(p[i] - (low[i] + high[i]) / 2) / size + 0.5 for i in range(3)]
    used = [part for part in LOOKS if any(f.part == part for f in m.faces) and not (part == CASING and any(f.part == PANEL for f in m.faces))]
    with open(os.path.join(MODELS, name + ".mtl"), "w") as out:
        out.write("# src/main/models/flare/thruster_obj.py\n")
        for part in used: out.write("newmtl %s\nKd %.2f %.2f %.2f\nmap_Kd #%s\n" % ((part,) + LOOKS[part][1] + (part,)))
    with open(os.path.join(MODELS, name + ".obj"), "w") as out:
        out.write("# A thruster, whole (src/main/models/flare/thruster_obj.py)\nmtllib %s.mtl\n" % name)
        count = 0
        for part in used:
            out.write("o %s\nusemtl %s\n" % (part, part))
            faces = [f for f in m.faces if f.part == part]
            tiles = joined(faces) if part == CASING else None
            for i, f in enumerate(faces):
                for (cu, cv), piece in cells(f):
                    for p in piece:
                        u, v = min(max(p[3] - cu, 0), 1), min(max(p[4] - cv, 0), 1)
                        if tiles: u, v = ((t + min(max(c, .01), .99)) / 8 for t, c in zip(tiles[i, (cu, cv)], (u, v)))
                        out.write("v %.5f %.5f %.5f\n" % tuple(place(p)))
                        out.write("vt %.5f %.5f\n" % (u, v))
                    # (Four corners a face at most, as the game's loader reads them.)
                    for k in range(1, len(piece) - 1, 2):
                        ids = [count + 1, count + k + 1, count + k + 2] + ([count + k + 3] if k + 2 < len(piece) else [])
                        out.write("f " + " ".join("%d/%d" % (n, n) for n in ids) + "\n")
                    count += len(piece)
    textures = {part: LOOKS[part][0] + ("_connected" if part == CASING else "") for part in used}
    textures["particle"] = LOOKS[CASING][0]
    with open(os.path.join(MODELS, name + ".json"), "w") as out:
        json.dump({"parent": "minecraft:block/block", "loader": "neoforge:obj", "model": "astronautics:models/block/thruster/%s.obj" % name, "textures": textures}, out, indent=2); out.write("\n")


def small(build):
    m = Model(); build(m); return plain(m)


def main():
    for model, kind, m in (
        ("thruster_hydrogen_small", "hydrogen_thruster", small(hydrogen)), ("thruster_ion_small", "ion_thruster", small(ion)),
        ("thruster_atmospheric_small", "atmospheric_thruster", small(atmospheric)), ("thruster_rcs", "rcs_jet", small(rcs)),
        ("thruster_hydrogen_large", "large_hydrogen_thruster", large(hydrogen)), ("thruster_ion_large", "large_ion_thruster", large(ion)),
        ("thruster_atmospheric_large", "large_atmospheric_thruster", large(atmospheric)),
    ):
        write_parts(model, m); write_item(kind, m)
        print(model, len(m.faces), "faces")
    for kind, build in (("hydrogen", hydrogen_closed), ("ion", ion_closed), ("atmospheric", atmospheric_closed)):
        for size, make in (("small", small), ("large", large)):
            m = make(build)
            # (Its effects are its open form's.)
            m.faces = [f for f in m.faces if f.part not in (HEAT, HEAT_INNER, EMITTER)]
            write_parts("thruster_%s_%s_closed" % (kind, size), m)
            if "--closed-items" in sys.argv: write_item("closed_%s_%s" % (kind, size), m)

    from obj_mesh import part

    # Flame: a supersonic jet, both sizes' and kinds' (scaled to each nozzle's exit), from its base: a tight column necking
    # slowly to a point (outer), a bright cone from the exit (core), and a chain of shock diamonds (Mach diamonds: bicones,
    # shrinking downstream).
    R, LENGTH = 0.45, 3.0
    part("thruster_flame", "outer", (0.0, 0.0, 0.0), lambda m: m.lathe(
        [(R * (1.0 - 0.35 * t) * (1.0 + 0.06 * math.sin(t * math.pi * 10)) * (1.0 if t < 0.85 else (1.0 - t) / 0.15) + 0.01, LENGTH * t)
         for t in (i / 10 for i in range(11))], sides=10))
    part("thruster_flame", "core", (0.0, 0.0, 0.0), lambda m: m.lathe([(R * 0.6, 0.0), (R * 0.45, 0.35), (R * 0.2, 1.0), (0.01, 1.5)], sides=10))
    def diamonds(m, count=5, cell=0.5):
        for k in range(count):
            y0 = 0.15 + k * cell
            r = R * 0.55 * (1.0 - 0.13 * k)
            m.lathe([(0.005, y0), (r, y0 + cell * 0.5), (0.005, y0 + cell * 0.95)], sides=8)
    part("thruster_flame", "diamonds", (0.0, 0.0, 0.0), diamonds)


if __name__ == "__main__":
    main()
