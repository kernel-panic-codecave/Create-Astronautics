#!/usr/bin/env python3
"""The reaction wheel's model (client/flight/FlightLooks: GyroscopeLook): a block of casing, a round window in each face
and a flywheel in each window, those either side on one shaft: a pair for each axis it turns its ship about.

Its parts, low-poly OBJ files as thruster_obj.py's (`flare/obj/reaction_wheel/<part>`, each one texture's):
- `casing` (styled as another block by Copycat) and `core`, the dark behind and round the windows, which stay still;
- `rim`, `weights` (its hubs with them) and `spokes` (its shaft's ends with them), one pair of wheels', on Y; drawn for
  each axis, turned to it.
And the whole block in one, for its item (`models/block/reaction_wheel.obj`, its materials the textures by name in its .json).

In pixels here (a sixteenth of a block), from the block's corner. Run from the repository root (overwrites the files).
"""
import json, math, os
from obj_mesh import Mesh, OUT

MODELS = "src/main/resources/assets/astronautics/models/block"
SIDES = 16
WINDOW, RECESS = 5.7, 13.7    # a window's radius; how far out the core comes behind it (past where windows' walls meet)
RIM, INNER = 5.1, 3.5         # a wheel's rim, outside and in
LOW, HIGH = 13.8, 15.4        # and its sides, over the block's floor (its pair's the same under its top)
MIDDLE = 8.0


def turned(p, angle):
    c, s = math.cos(angle), math.sin(angle)
    return (MIDDLE + (p[0] - 8) * c + (p[2] - 8) * s, p[1], MIDDLE - (p[0] - 8) * s + (p[2] - 8) * c)


def flipped(p):
    """The other wheel of a pair: half a turn about X (not a mirror: its faces stay facing out)."""
    return (p[0], 16 - p[1], 16 - p[2])


# (Each axis's wheels from those on Y; GyroscopeLook turns them the same ways.)
AXES = [lambda p: (p[1], 16 - p[0], p[2]), lambda p: p, lambda p: (p[0], 16 - p[2], p[1])]


def around(radius, k, y):
    a = 2 * math.pi * (k + 0.5) / SIDES
    return (MIDDLE + radius * math.cos(a), y, MIDDLE + radius * math.sin(a))


class Faces(list):
    """Polygons, each wound to face [out] (a way it roughly faces)."""

    def face(self, corners, out):
        (ax, ay, az), (bx, by, bz), (cx, cy, cz) = corners[0], corners[1], corners[2]
        u, v = (bx - ax, by - ay, bz - az), (cx - ax, cy - ay, cz - az)
        n = (u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0])
        self.append(list(corners) if sum(a * b for a, b in zip(n, out)) > 0 else list(corners)[::-1])

    def box(self, x0, y0, z0, x1, y1, z1, angle=0.0):
        m = Mesh(); m.box(x0, y0, z0, x1, y1, z1)
        for f in m.f:
            self.append([turned(m.v[i - 1], angle) for i in f])

    def ring(self, inner, outer, y0, y1, sides=SIDES, bottom=True):
        """A ring about the shaft (a disc, with no inner radius)."""
        at = lambda r, k, y: (MIDDLE + r * math.cos(2 * math.pi * (k + 0.5) / sides), y, MIDDLE + r * math.sin(2 * math.pi * (k + 0.5) / sides))
        for k in range(sides):
            a = 2 * math.pi * (k + 1) / sides
            out = (math.cos(a), 0, math.sin(a))
            self.face([at(outer, k, y0), at(outer, k, y1), at(outer, k + 1, y1), at(outer, k + 1, y0)], out)
            if inner:
                self.face([at(inner, k, y0), at(inner, k, y1), at(inner, k + 1, y1), at(inner, k + 1, y0)], (-out[0], 0, -out[2]))
            for y, way in ((y0, -1), (y1, 1)):
                if way < 0 and not bottom:
                    continue
                corners = [at(outer, k, y), at(outer, k + 1, y)] + ([at(inner, k + 1, y), at(inner, k, y)] if inner else [(MIDDLE, y, MIDDLE)])
                self.face(corners, (0, way, 0))


def pair(build):
    one = Faces(); build(one)
    return Faces(one + [[flipped(p) for p in f] for f in one])


def every_side(build):
    """What's [build]t on the top, on all six."""
    two = pair(build)
    return Faces([[axis(p) for p in f] for axis in AXES for f in two])


def edge(k):
    a = 2 * math.pi * (k + 0.5) / SIDES
    c, s = math.cos(a), math.sin(a)
    f = MIDDLE / max(abs(c), abs(s))
    return (MIDDLE + c * f, 16.0, MIDDLE + s * f)


def casing(m):
    for k in range(SIDES):
        a, b = edge(k), edge(k + 1)
        corners = [around(WINDOW, k, 16.0), a]
        if abs(a[0] - b[0]) > 1e-6 and abs(a[2] - b[2]) > 1e-6:  # (round one of the block's corners)
            corners.append((16.0 if a[0] + b[0] > 16 else 0.0, 16.0, 16.0 if a[2] + b[2] > 16 else 0.0))
        m.face(corners + [b, around(WINDOW, k + 1, 16.0)], (0, 1, 0))


def core(m):
    m.face([(16 - RECESS, RECESS, 16 - RECESS), (16 - RECESS, RECESS, RECESS), (RECESS, RECESS, RECESS), (RECESS, RECESS, 16 - RECESS)], (0, 1, 0))
    for k in range(SIDES):
        a = 2 * math.pi * (k + 1) / SIDES
        m.face([around(WINDOW, k, RECESS), around(WINDOW, k, 16.0), around(WINDOW, k + 1, 16.0), around(WINDOW, k + 1, RECESS)], (-math.cos(a), 0, -math.sin(a)))


def rim(m):
    m.ring(INNER, RIM, LOW, HIGH)


def weights(m):
    w = RIM - INNER
    for k in range(4):  # (Bolted through the rim, between its spokes.)
        m.box(MIDDLE + INNER + w * 0.22, LOW, MIDDLE - w * 0.42, MIDDLE + RIM - w * 0.22, HIGH + 0.25, MIDDLE + w * 0.42, math.pi / 4 + k * math.pi / 2)
    m.ring(0, 1.6, LOW, HIGH - 0.1, sides=8)  # its hub


def spokes(m):
    middle, thick = (LOW + HIGH) / 2, (HIGH - LOW) * 0.28
    for k in range(4):
        m.box(MIDDLE + 1.0, middle - thick, 7.4, MIDDLE + INNER + 0.2, middle + thick, 8.6, k * math.pi / 2)
    m.ring(0, 0.8, LOW, 15.9, sides=8)  # the shaft's end


PARTS = {"casing": every_side(casing), "core": every_side(core), "rim": pair(rim), "weights": pair(weights), "spokes": pair(spokes)}
# (As GyroscopeLook's: each part's texture, its name in the item's model, and its colour over it.)
LOOKS = {"casing": ("casing", (1, 1, 1)), "core": ("dark", (0.62, 0.62, 0.68)), "rim": ("inconel", (1, 1, 1)), "weights": ("dark", (1, 1, 1)), "spokes": ("steel", (0.7, 0.74, 0.78))}

for name, faces in PARTS.items():
    m = Mesh()
    for f in faces:
        ids = [m.vert(*((c - 8) / 16 for c in p)) for p in f]
        m.f.append(tuple(ids))
    path = os.path.join(OUT, "reaction_wheel", name + ".obj")
    m.write(path, (0.5, 0.5, 0.5))
    text = open(path).read().replace("# Thruster shell part (src/main/models/flare/thruster_obj.py)", "# Reaction wheel part (src/main/models/flare/reaction_wheel_obj.py)")
    open(path, "w").write(text)


def flat_uv(corners):
    """Uv across the block, as FlightMeshes gives it: in the plane the face mostly faces."""
    n = [0.0, 0.0, 0.0]
    for (ax, ay, az), (bx, by, bz) in zip(corners, corners[1:] + corners[:1]):
        n[0] += (ay - by) * (az + bz); n[1] += (az - bz) * (ax + bx); n[2] += (ax - bx) * (ay + by)
    x, y, z = map(abs, n)
    if y >= x and y >= z:
        return [(p[0] / 16, p[2] / 16) for p in corners]
    return [((p[2] if x >= z else p[0]) / 16, 1 - p[1] / 16) for p in corners]


with open(os.path.join(MODELS, "reaction_wheel.obj"), "w") as out, open(os.path.join(MODELS, "reaction_wheel.mtl"), "w") as materials:
    out.write("# The reaction wheel, whole (src/main/models/flare/reaction_wheel_obj.py)\nmtllib reaction_wheel.mtl\n")
    materials.write("# src/main/models/flare/reaction_wheel_obj.py\n")
    count = 0
    for name, faces in PARTS.items():
        texture, colour = LOOKS[name]
        materials.write("newmtl %s\nKd %.2f %.2f %.2f\nmap_Kd #%s\n" % ((name,) + colour + (texture,)))
        out.write("o %s\nusemtl %s\n" % (name, name))
        for axis in AXES if name in ("rim", "weights", "spokes") else [lambda p: p]:
            for f in faces:
                uv = flat_uv(f)
                for p in map(axis, f):
                    out.write("v %.5f %.5f %.5f\n" % tuple(c / 16 for c in p))
                for u, v in uv:
                    out.write("vt %.5f %.5f\n" % (u, v))
                # (Four corners a face at most, as the game's loader reads them. No normals: it works them out.)
                for k in range(1, len(f) - 1, 2):
                    ids = [count + 1, count + k + 1, count + k + 2] + ([count + k + 3] if k + 2 < len(f) else [])
                    out.write("f " + " ".join("%d/%d" % (i, i) for i in ids) + "\n")
                count += len(f)
with open(os.path.join(MODELS, "reaction_wheel.json"), "w") as out:
    json.dump({"parent": "minecraft:block/block", "loader": "neoforge:obj", "model": "astronautics:models/block/reaction_wheel.obj", "textures": {
        "casing": "astronautics:block/inconel_casing", "dark": "create:block/dark_metal_block", "inconel": "astronautics:block/inconel_block",
        "steel": "astronautics:block/flight_metal", "particle": "astronautics:block/inconel_casing"}}, out, indent=2)
print("written the reaction wheel")
