#!/usr/bin/env python3
"""Low-poly OBJ shells for the cockpits' and gyroscope's Flare effects (ThrusterShells loads every flare/obj file;
FlareThrusterAssets writes their templates). One file per part, as thruster_obj.py's.

Frame: blocks; a part's own origin is its pivot ("# pivot", from the seat's block's corner). Cockpits face north (−Z:
the pilot looks that way), Y up; the renderer turns them to the block's facing. Sized after Space Engineers' (its
2.5 m blocks against our 1 m).

- control_seat (1 wide, 2 tall, 2 deep: the seat's column and the console's ahead): a big chair, a flight `stick` on
  its right arm (turned by the pilot's pitch and roll) and a `throttle` on its left (pushed by their forward), a
  console ahead; hologram panels over it at eye level: `holo_horizon` (attitude), `holo_bars` (thrust, speed),
  `holo_status` (dampeners, heading).
- cockpit (a one-seat fighter's: 1 wide, 2 tall, 3 deep, the seat in the middle): square to the grid outside (a body
  flush with its footprint below the waist, a full face behind, the nose sloping), a curved glass bubble `canopy` over
  the pilot; the same chair, stick, throttle and holograms (a HUD); `lights` along the canopy's sills and behind.
- gyroscope (one block, a control moment gyro): a motor `casing`, a `gimbal` yoke swung about Y as it gives torque, a
  spherical `rotor` spinning about Z on an axle between the yoke's arms.

Run from the repository root to regenerate (overwrites the files).
"""
import math
from obj_mesh import Mesh, part


def panel(m, corners):
    """A flat quad through four (x, y, z) corners (counter-clockwise seen from its front), uv 0..1 across it."""
    uvs = [(0.0, 0.0), (1.0, 0.0), (1.0, 1.0), (0.0, 1.0)]
    m.quad(*[m.vert(x, y, z, u, v) for (x, y, z), (u, v) in zip(corners, uvs)])


def wedge(m, x0, x1, y0, z_front, z_back, top_front, top_back):
    """A box from x0 to x1 and z_front (−Z) to z_back, from y0 up to a top sloping from top_front to top_back."""
    p = lambda x, y, z: m.vert(x, y, z, 0.0, 0.0)
    a, b = p(x0, y0, z_front), p(x1, y0, z_front)
    c, d = p(x1, y0, z_back), p(x0, y0, z_back)
    e, f = p(x0, top_front, z_front), p(x1, top_front, z_front)
    g, h = p(x1, top_back, z_back), p(x0, top_back, z_back)
    m.quad(a, b, f, e)  # front
    m.quad(c, d, h, g)  # back
    m.quad(d, a, e, h)  # left
    m.quad(b, c, g, f)  # right
    m.quad(e, f, g, h)  # top (sloping)
    m.quad(a, d, c, b)  # bottom


def chair(m, half=0.4):
    """A chair on the seat's block, its back to +Z: a seat, a back curved round the pilot, a headrest, arms."""
    m.box(-half, 0.06, -0.3, half, 0.5, 0.36)  # seat
    # (The back: a middle panel and two wings angled forward round the pilot, faceted; a headrest.)
    m.box(-half * 0.5, 0.5, 0.3, half * 0.5, 1.75, 0.42)
    for side in (-1, 1):
        x_in, x_out = side * half * 0.5, side * (half + 0.04)
        for y0, y1 in ((0.5, 1.75),):
            panel(m, [(x_in, y0, 0.36), (x_out, y0, 0.18), (x_out, y1, 0.22), (x_in, y1, 0.36)])
            panel(m, [(x_in, y0, 0.42), (x_in, y1, 0.42), (x_out, y1, 0.28), (x_out, y0, 0.24)])
    m.box(-half * 0.45, 1.75, 0.3, half * 0.45, 1.95, 0.4)  # headrest
    for x in (-half - 0.08, half - 0.06):
        m.box(x, 0.5, -0.34, x + 0.14, 0.72, 0.26)  # arms


def stick(m):
    """A flight stick about its pivot (its base on the right arm): a shaft and a grip."""
    m.box(-0.025, 0.0, -0.025, 0.025, 0.18, 0.025)
    m.box(-0.04, 0.18, -0.05, 0.04, 0.3, 0.04)


def throttle(m):
    """A throttle lever about its pivot (on the left arm): an arm and a T handle."""
    m.box(-0.02, 0.0, -0.02, 0.02, 0.16, 0.02)
    m.box(-0.06, 0.16, -0.03, 0.06, 0.2, 0.03)


def controls(model, half=0.4):
    part(model, "stick", (0.5 + half + 0.01, 0.72, 0.5 - 0.2), stick)
    part(model, "throttle", (0.5 - half - 0.01, 0.72, 0.5 - 0.2), throttle)


# A seated pilot's eyes: about 1.4 above the seat's floor (Create's seat puts a rider's feet just under its entity;
# the view stays a standing one), looking level ahead (FlightClient locks it so).
EYE = 1.4


def holograms(model, z, horizon_half, side_from, side_to):
    """Three panels at eye level, [z] ahead (−Z), leaning back to face the pilot (uv 0..1 across each)."""
    def flat(m, x0, x1, ya, yb, za, zb):
        panel(m, [(x0, ya, za), (x1, ya, za), (x1, yb, zb), (x0, yb, zb)])
    y0 = EYE - 0.3
    part(model, "holo_horizon", (0.5, 0.0, 0.5), lambda m: flat(m, -horizon_half, horizon_half, y0, y0 + 2 * horizon_half, z, z - 0.08))
    part(model, "holo_bars", (0.5, 0.0, 0.5), lambda m: flat(m, -side_to, -side_from, y0 - 0.12, y0 + 0.18, z + 0.12, z + 0.06))
    part(model, "holo_status", (0.5, 0.0, 0.5), lambda m: flat(m, side_from, side_to, y0 - 0.12, y0 + 0.18, z + 0.12, z + 0.06))


# Control seat: the chair on its block, a rounded console filling the block ahead, holograms over the console.
model = "control_seat"
def control_seat(m):
    m.box(-0.5, 0.0, -1.5, 0.5, 0.06, 0.5)  # deck under both
    chair(m)
    # (The console: a rounded hood over the block ahead, highest at its far end, sides down to the deck.)
    hood = [(-0.7, 0.06, 0.44, 0.74), (-1.0, 0.06, 0.46, 0.86), (-1.3, 0.06, 0.46, 0.9), (-1.46, 0.06, 0.44, 0.82)]
    m.loft(hood, 0.0, math.pi, steps=8, cap_start=True, cap_end=True)
part(model, "casing", (0.5, 0.0, 0.5), control_seat)
controls(model)
holograms(model, -0.86, 0.24, 0.3, 0.5)

# Cockpit: a one-seat fighter's, 1 wide, 2 tall, 3 deep, the seat in the middle; square to the grid outside, so it
# builds in like a block: a body flush with its footprint's sides, floor and ends below the waist, a full face behind
# (the turtle-deck, to the waist's top and up to the roof), the nose's top sloping down to the front; a curved glass
# canopy between, its base the body's full width; an instrument hood in the nose; a HUD of holograms at eye level.
model = "cockpit"
WAIST = 0.85
GLASS_FROM, GLASS_TO = 0.75, -1.05  # the canopy's run (z)
def body(m):
    m.box(-0.5, 0.0, -1.5, 0.5, WAIST, 1.5)  # below the waist, flush all round
    m.box(-0.5, WAIST, GLASS_FROM, 0.5, 2.0, 1.5)  # the turtle-deck: a full face behind
    wedge(m, -0.5, 0.5, WAIST, -1.5, GLASS_TO, WAIST + 0.12, WAIST + 0.32)  # the nose's top, sloping down to the front
    chair(m, half=0.34)
    m.loft([(-0.72, WAIST, 0.38, 0.12), (-1.0, WAIST, 0.36, 0.18)], 0.0, math.pi, steps=6, cap_start=True)  # instrument hood
part(model, "casing", (0.5, 0.0, 0.5), body)
controls(model, half=0.34)
holograms(model, -0.62, 0.2, 0.22, 0.4)
def canopy(m):
    # (A bubble: half-ellipses across, full width at the waist, highest over the pilot, down to the deck and the nose.)
    runs = [(GLASS_FROM, 1.15), (0.4, 1.12), (0.0, 1.1), (-0.4, 1.0), (-0.75, 0.78), (GLASS_TO, 0.5)]
    m.loft([(z, WAIST, 0.5, h) for z, h in runs], 0.0, math.pi, steps=10)
part(model, "canopy", (0.5, 0.0, 0.5), canopy)
def lights(m):
    # (Strips along the canopy's sills, a light high on the turtle-deck's back.)
    for side in (-1, 1):
        m.box(side * 0.5 - 0.02, WAIST - 0.03, GLASS_TO + 0.05, side * 0.5 + 0.02, WAIST + 0.01, GLASS_FROM - 0.05)
    m.box(-0.06, 1.8, 1.49, 0.06, 1.9, 1.52)
part(model, "lights", (0.5, 0.0, 0.5), lights)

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
print("written cockpits and gyroscope")
