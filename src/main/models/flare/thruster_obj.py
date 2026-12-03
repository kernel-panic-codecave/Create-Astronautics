#!/usr/bin/env python3
"""Low-poly OBJ shells for thrusters' Flare effects (ThrusterShells loads them; FlareThrusterAssets sizes templates
from them). One file per part: assets/create_astronautics/flare/obj/<model>/<part>.obj.

Frame: blocks; the thruster faces up (+Y, its nozzle's way); each part's own origin is its pivot, on the nozzle axis,
written as "# pivot x y z" (blocks, from the main block's corner), where the template places it. Lathes are 12-sided,
faces flat-shaded (normals from the faces), wound outward.

Small (1x1x2): a full-cube casing (the main block) and the nozzle in the second block (that space passable, as
Space Engineers' nozzles overhang their blocks); atmospheric: a turbine filling both. Proportions after Space
Engineers': a wide hydrogen bell, a squat wide ion emitter (its glowing face the `emitter` part), a turbofan open end
to end (fan at the intake, jet nozzle at the exhaust). Large (3x3x3 round the main block): a full 3x3x1 casing and the nozzle above it, 2 blocks long;
atmospheric: a turbine filling it all. Run from the repository root to regenerate (overwrites the files).
"""
import math
from obj_mesh import Mesh, part, OUT, SIDES


def bell(scale_r, scale_y, profile):
    return lambda m: m.lathe([(r * scale_r, y * scale_y) for r, y in profile])


# Space Engineers' looks: hydrogen a short throat flaring fast into a wide bell; ion a wide squat emitter housing (its
# glowing grid face the `emitter` part); atmospheric a ducted fan, its fan at the mouth.
HYDROGEN = [(0.15, 0.0), (0.19, 0.06), (0.3, 0.22), (0.4, 0.45), (0.46, 0.72), (0.485, 0.94), (0.49, 1.0)]
ION_HOUSING = [(0.3, 0.0), (0.44, 0.06), (0.47, 0.16), (0.47, 0.42), (0.43, 0.46)]

for size, half, base_y, nozzle_y, sr, sy in (("small", 0.5, 0.0, 1.0, 1.0, 1.0), ("large", 1.5, -1.0, 0.0, 3.0, 2.0)):
    # Casing: the main block (small) or the bottom 3x3x1 (large), full; a collar for the nozzle on top.
    def casing(m, half=half, h=nozzle_y - base_y, sr=sr):
        m.box(-half, 0, -half, half, h, half)
        m.lathe([(0.2 * sr, h), (0.2 * sr, h + 0.06 * sr)], cap_top=True)
    model = "thruster_hydrogen_%s" % size
    part(model, "casing", (0.5, base_y, 0.5), casing)
    part(model, "nozzle", (0.5, nozzle_y, 0.5), bell(sr, sy, HYDROGEN))
    model = "thruster_ion_%s" % size
    part(model, "casing", (0.5, base_y, 0.5), casing)
    # (The housing, squat: under half the nozzle's block; its grid face a disc just inside its rim.)
    part(model, "nozzle", (0.5, nozzle_y, 0.5), lambda m, sr=sr, sy=sy: m.lathe([(r * sr, y * sy) for r, y in ION_HOUSING]))
    part(model, "emitter", (0.5, nozzle_y + 0.42 * sy, 0.5),
         lambda m, sr=sr: m.lathe([(0.02 * sr, 0.0), (0.42 * sr, 0.0)], sides=SIDES))
    # Atmospheric: a ducted turbofan filling it all, open end to end: a fan at the intake (the back, the block's
    # mounted side), a core with stator struts behind it, the duct narrowing to a jet nozzle at the exhaust, a tail cone
    # in it; held in its space by a square frame round the intake.
    model = "thruster_atmospheric_%s" % size
    top = nozzle_y + sy
    length = top - base_y
    def turbine_casing(m, half=half, sr=sr, length=length):
        # (A square frame round the intake, the duct resting on its sides' middles; the middle open.)
        w, h = 0.07 * sr, 0.1 * length
        m.box(-half, 0.0, -half, half, h, -half + w); m.box(-half, 0.0, half - w, half, h, half)
        m.box(-half, 0.0, -half + w, -half + w, h, half - w); m.box(half - w, 0.0, -half + w, half, h, half - w)
        # (The core: a shaft from behind the fan, tapering to a tail cone just inside the jet's exit.)
        m.lathe([(0.13 * sr, 0.22 * length), (0.15 * sr, 0.3 * length), (0.15 * sr, 0.72 * length), (0.02 * sr, 0.97 * length)],
                cap_bottom=True)
        # (Stator struts: four bars from the core to the duct, behind the fan.)
        t = 0.03 * sr
        y0, y1 = 0.3 * length, 0.36 * length
        m.box(0.14 * sr, y0, -t, 0.48 * sr, y1, t); m.box(-0.48 * sr, y0, -t, -0.14 * sr, y1, t)
        m.box(-t, y0, 0.14 * sr, t, y1, 0.48 * sr); m.box(-t, y0, -0.48 * sr, t, y1, -0.14 * sr)
    part(model, "casing", (0.5, base_y, 0.5), turbine_casing)
    # (The duct: a rounded intake lip, straight, then converging to the jet nozzle.)
    part(model, "nozzle", (0.5, base_y, 0.5),
         lambda m, sr=sr, length=length: m.lathe([(0.45 * sr, 0.0), (0.49 * sr, 0.05 * length), (0.49 * sr, 0.55 * length),
                                                  (0.44 * sr, 0.78 * length), (0.36 * sr, length)]))
    def fan(m, sr=sr):
        # (A spinner cone pointing out of the intake, and the blades round it.)
        m.lathe([(0.01 * sr, -0.12 * sr), (0.1 * sr, -0.04 * sr), (0.13 * sr, 0.02 * sr), (0.13 * sr, 0.06 * sr)], cap_top=True)
        m.blades(9, 0.12 * sr, 0.46 * sr, 0.0, 0.14 * sr, 0.6)
    part(model, "fan", (0.5, base_y + 0.14 * length, 0.5), fan)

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
print("written to", OUT)
