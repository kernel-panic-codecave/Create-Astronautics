#!/usr/bin/env python3
"""Low-poly OBJ shells of the gyroscope (ThrusterShells and FlightMeshes load every flare/obj file; the control panel's
are panel_parts_obj.py's). One file per part, as thruster_obj.py's.

Frame: blocks; a part's own origin is its pivot ("# pivot", from the block's corner).

- gyroscope (one block, a control moment gyro): a motor `casing`, a `gimbal` yoke swung about Y as it gives torque, a
  spherical `rotor` spinning about Z on an axle between the yoke's arms.

Run from the repository root to regenerate (overwrites the files).
"""
import math
from obj_mesh import Mesh, part

# Gyroscope: a control moment gyro. A motor base; a yoke on it, turned about Y; a sphere on an axle along Z between
# the yoke's arms, spinning about it.
model = "gyroscope"
def gyro_casing(m):
    m.box(-0.46, 0.0, -0.46, 0.46, 0.14, 0.46)
    m.lathe([(0.24, 0.14), (0.2, 0.2), (0.2, 0.26)], cap_top=True)  # motor
part(model, "casing", (0.5, 0.0, 0.5), gyro_casing)
def gimbal(m):
    # (About its pivot on the motor: a base plate, arms up either side along Z to the axle.)
    m.lathe([(0.17, 0.0), (0.17, 0.05)], cap_top=True, cap_bottom=True)
    m.box(-0.07, 0.0, -0.44, 0.07, 0.05, 0.44)
    for z in (-0.44, 0.38):
        m.box(-0.07, 0.0, z, 0.07, 0.62, z + 0.06)
part(model, "gimbal", (0.5, 0.26, 0.5), gimbal)
def rotor(m, radius=0.3, rings=7):
    start = len(m.v)
    # (A low-poly sphere about Y, then turned so its axis is Z; its axle with it.)
    m.lathe([(0.005 + radius * math.sin(math.pi * k / rings), -radius * math.cos(math.pi * k / rings)) for k in range(rings + 1)], sides=10)
    m.lathe([(0.045, -0.4), (0.045, 0.4)], sides=6, cap_bottom=True, cap_top=True)
    m.lathe([(radius + 0.02, -0.04), (radius + 0.02, 0.04)], sides=10)  # a band round its middle, to see it turn
    m.v[start:] = [(x, -z, y) for (x, y, z) in m.v[start:]]
part(model, "rotor", (0.5, 0.26 + 0.6 - 0.02, 0.5), rotor)
print("written gyroscope")
