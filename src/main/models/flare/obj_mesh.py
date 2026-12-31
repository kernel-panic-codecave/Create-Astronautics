"""Low-poly OBJ meshes for Flare shells (thruster_obj.py, panel_parts_obj.py, reaction_wheel_obj.py): boxes, lathes, fan blades, written
with a "# pivot x y z" line (blocks, from the main block's corner) where the template places the part."""
import math, os

OUT = "src/main/resources/assets/astronautics/flare/obj"
SIDES = 12


class Mesh:
    def __init__(self):
        self.v, self.vt, self.f = [], [], []

    def vert(self, x, y, z, u=0.0, w=0.0):
        self.v.append((x, y, z)); self.vt.append((u, w))
        return len(self.v)

    def quad(self, a, b, c, d):
        self.f.append((a, b, c, d))

    def box(self, x0, y0, z0, x1, y1, z1):
        p = [self.vert(x, y, z, (x - x0) / max(x1 - x0, 1e-6), (y - y0) / max(y1 - y0, 1e-6))
             for x in (x0, x1) for y in (y0, y1) for z in (z0, z1)]
        i = lambda x, y, z: p[x * 4 + y * 2 + z]
        self.quad(i(0, 0, 0), i(0, 0, 1), i(0, 1, 1), i(0, 1, 0))  # -x
        self.quad(i(1, 0, 0), i(1, 1, 0), i(1, 1, 1), i(1, 0, 1))  # +x
        self.quad(i(0, 0, 0), i(1, 0, 0), i(1, 0, 1), i(0, 0, 1))  # -y
        self.quad(i(0, 1, 0), i(0, 1, 1), i(1, 1, 1), i(1, 1, 0))  # +y
        self.quad(i(0, 0, 0), i(0, 1, 0), i(1, 1, 0), i(1, 0, 0))  # -z
        self.quad(i(0, 0, 1), i(1, 0, 1), i(1, 1, 1), i(0, 1, 1))  # +z

    def lathe(self, profile, sides=SIDES, twist=0.0, cap_bottom=False, cap_top=False):
        """A surface of revolution about Y through (radius, y) points, bottom to top, wound outward."""
        rings = []
        for k, (r, y) in enumerate(profile):
            ring = []
            for s in range(sides + 1):
                a = 2 * math.pi * s / sides + twist * k
                ring.append(self.vert(r * math.cos(a), y, r * math.sin(a), s / sides, k / max(len(profile) - 1, 1)))
            rings.append(ring)
        for k in range(len(rings) - 1):
            lo, hi = rings[k], rings[k + 1]
            for s in range(sides):
                self.quad(lo[s], hi[s], hi[s + 1], lo[s + 1])
        for cap, ring, down in ((cap_bottom, rings[0], True), (cap_top, rings[-1], False)):
            if not cap:
                continue
            y = self.v[ring[0] - 1][1]
            c = self.vert(0, y, 0, 0.5, 0.5)
            for s in range(sides):
                a, b = ring[s], ring[s + 1]
                self.quad(c, a, b, b) if down else self.quad(c, b, a, a)

    def blades(self, count, r0, r1, y, chord, pitch):
        """Fan blades: flat boards from r0 to r1 round Y at height y, each pitched by `pitch` radians."""
        for k in range(count):
            a = 2 * math.pi * k / count
            ca, sa = math.cos(a), math.sin(a)
            dy, dt = chord / 2 * math.sin(pitch), chord / 2 * math.cos(pitch)
            pts = []
            for r, side in ((r0, -1), (r1, -1), (r1, 1), (r0, 1)):
                # (along the radius, then across it, tilted)
                x = r * ca - side * dt * sa
                z = r * sa + side * dt * ca
                pts.append(self.vert(x, y + side * dy, z, r, (side + 1) / 2))
            self.quad(*pts)

    def loft(self, sections, a0, a1, steps=8, cap_start=False, cap_end=False):
        """A surface through elliptic arcs, one a section: (z, cy, rx, ry) - centre (0, cy) at depth z, radii rx across,
        ry up - from angle a0 to a1 (radians: 0 is +X, pi/2 up, pi -X, 3pi/2 down), steps segments each; joined section
        to section by quads. Capped flat at either end if asked."""
        rings = []
        for k, (z, cy, rx, ry) in enumerate(sections):
            ring = []
            for i in range(steps + 1):
                a = a0 + (a1 - a0) * i / steps
                ring.append(self.vert(rx * math.cos(a), cy + ry * math.sin(a), z, i / steps, k / max(len(sections) - 1, 1)))
            rings.append(ring)
        for k in range(len(rings) - 1):
            for i in range(steps):
                self.quad(rings[k][i], rings[k][i + 1], rings[k + 1][i + 1], rings[k + 1][i])
        for cap, ring in ((cap_start, rings[0]), (cap_end, rings[-1])):
            if not cap:
                continue
            z, cy = self.v[ring[0] - 1][2], sections[0 if ring is rings[0] else -1][1]
            c = self.vert(0.0, cy, z, 0.5, 0.5)
            for i in range(steps):
                self.quad(c, ring[i], ring[i + 1], ring[i + 1])

    def write(self, path, pivot):
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w") as out:
            out.write("# Thruster shell part (src/main/models/flare/thruster_obj.py)\n")
            out.write("# pivot %.4f %.4f %.4f\n" % pivot)
            for x, y, z in self.v:
                out.write("v %.4f %.4f %.4f\n" % (x, y, z))
            for u, w in self.vt:
                out.write("vt %.4f %.4f\n" % (u, w))
            for face in self.f:
                out.write("f " + " ".join("%d/%d" % (i, i) for i in face) + "\n")


def part(model, name, pivot, build):
    m = Mesh(); build(m); m.write(os.path.join(OUT, model, name + ".obj"), pivot)


