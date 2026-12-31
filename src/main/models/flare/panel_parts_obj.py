#!/usr/bin/env python3
"""Control panels' solid parts (content/flight/panel; drawn by client/flight/PanelLook): low-poly OBJ files, one a colour or
a moving part, as thruster_obj.py's; and the navball's texture, the seat's and the panel's item models, and the modules' icons.

Frames, in pixels here (a sixteenth of a block):
- a quarter of a panel (`quarter`, `bend_*`, `point_*`, `foot`): its middle on the floor, whoever sits there toward +Z;
- a module's part: the middle of its slot's sloping top, Y out of it, +Z down the slope toward them, X to their right.
A `# pivot` is where a moving part turns about, in the module's frame. Files marked `# uv` keep their own uv (the ball).

Run from the repository root to regenerate (overwrites the files).
"""
import json, math, os
from PIL import Image, ImageDraw
from obj_mesh import Mesh, OUT

RES = "src/main/resources/assets/astronautics"
LOW, HIGH = 10.0, 14.0  # the slope's near and far edges
MODEL = "panel"


def write(name, build, pivot=(0, 0, 0), uv=False):
    m = Mesh()
    build(m)
    m.v = [(x / 16, y / 16, z / 16) for x, y, z in m.v]
    path = os.path.join(OUT, MODEL, name + ".obj")
    m.write(path, tuple(p / 16 for p in pivot))
    text = open(path).read().replace("# Thruster shell part (src/main/models/flare/thruster_obj.py)", "# Control panel part (src/main/models/flare/panel_parts_obj.py)" + ("\n# uv" if uv else ""))
    open(path, "w").write(text)


def boxes(*all):
    return lambda m: [m.box(*b) for b in all]


# --- The panel itself ---

def height(m, h):
    """A quarter's prism, its top at h(x, z) over a 2 by 2 split along whichever diagonal its ridge or valley runs."""
    lo, hi = -4.0, 4.0
    c = [(lo, lo), (hi, lo), (hi, hi), (lo, hi)]
    top = [m.vert(x, h(x, z), z) for x, z in c]
    base = [m.vert(x, 1.0, z) for x, z in c]
    # (The fold's between the two corners it's to run through: 0 to 2, or 1 to 3.)
    if h.fold == 0:
        m.quad(top[0], top[2], top[1], top[1]); m.quad(top[0], top[3], top[2], top[2])
    else:
        m.quad(top[0], top[3], top[1], top[1]); m.quad(top[1], top[3], top[2], top[2])
    for i in range(4):
        j = (i + 1) % 4
        m.quad(base[i], top[i], top[j], base[j])


def slope(kind, left):
    far = lambda x, z: (4 - z) / 8
    side = lambda x, z: ((4 - x) if left else (4 + x)) / 8
    f = {"quarter": far, "bend": lambda x, z: max(far(x, z), side(x, z)), "point": lambda x, z: min(far(x, z), side(x, z))}[kind]
    h = lambda x, z: LOW + (HIGH - LOW) * f(x, z)
    h.fold = 0 if left else 1
    return h


write("quarter", lambda m: height(m, slope("quarter", True)))
for side in ("left", "right"):
    for kind in ("bend", "point"):
        write("%s_%s" % (kind, side), lambda m, k=kind, s=side: height(m, slope(k, s == "left")))
write("foot", boxes((-4, 0, -4, 4, 1, 4)))
write("lip", boxes((-4, 9.55, 3.9, 4, 10.05, 4.25)))
write("strip", boxes((-3.4, 8.6, 4.0, 3.4, 8.95, 4.08)))
write("plate", boxes((-3.7, -0.1, -4.1, 3.7, 0.3, 4.1)))
write("plate_wide", boxes((-7.7, -0.1, -4.1, 7.7, 0.3, 4.1)))
write("plinth", boxes((-3.2, -0.6, -3.2, 3.2, 1.0, 3.2)))
write("blank", boxes((-2.9, 0.3, -3.3, 2.9, 0.5, 3.3)))

# --- Lever: along its slot from low (near) to full (far) ---
write("lever_slot", boxes((-0.75, 0.3, -3.2, -0.3, 0.6, 2.4), (0.3, 0.3, -3.2, 0.75, 0.6, 2.4), (-0.75, 0.3, -3.5, 0.75, 0.6, -3.2), (-0.75, 0.3, 2.4, 0.75, 0.6, 2.7)))
write("lever_marks", boxes(*[(s * 2.0 - (0.75 if i % 2 == 0 else 0.45), 0.3, 2.0 - i * 0.6 - 0.09, s * 2.0 + (0.75 if i % 2 == 0 else 0.45), 0.36, 2.0 - i * 0.6 + 0.09) for s in (-1, 1) for i in range(9)]))
write("lever_arm", boxes((-0.25, 0, -0.28, 0.25, 6.0, 0.28)), (0, -2.0, -0.4))
write("lever_knob", boxes((-1.7, 5.6, -0.6, 1.7, 6.7, 0.6)), (0, -2.0, -0.4))

# --- Switches: four, each on a plate of its own, its lamp by it ---
write("switch_plate", boxes((-1.65, 0.3, -1.9, 1.65, 0.5, 1.9)))
write("switch_base", boxes((-1.15, 0.5, -1.05, 0.05, 0.8, 0.15)))
write("switch_toggle", boxes((-0.24, 0, -0.24, 0.24, 1.6, 0.24)), (-0.55, 0.7, -0.45))
write("switch_lamp", boxes((0.55, 0.5, -0.85, 1.25, 0.85, -0.1)))

# --- A button, on warning stripes ---
write("button_stripes_dark", boxes((-3.3, 0.3, -2.9, 3.3, 0.45, 2.5)))
write("button_stripes", boxes(*[(-3.3 + i * 1.2, 0.45, z0, -2.7 + i * 1.2, 0.5, z1) for i in range(6) for z0, z1 in ((-2.9, -2.0), (1.6, 2.5))]))
write("button_base", boxes((-1.9, 0.45, -1.7, 1.9, 0.95, 1.3)))
write("button_cap", boxes((-1.3, 0, -1.2, 1.3, 0.9, 1.2)), (0, 0.8, -0.2))

# --- A gauge ---
write("gauge_rim", lambda m: (m.lathe([(3.4, 0.3), (3.3, 1.2), (2.9, 1.2), (2.85, 0.8)], sides=20)))
write("gauge_face", lambda m: m.lathe([(2.95, 0.7), (2.95, 0.82)], sides=20, cap_top=True))


def ticks(m):
    for i in range(11):
        a = math.radians(-135 + 27 * i)
        r0, w = (2.0, 0.13) if i % 5 == 0 else (2.35, 0.08)
        s, c = math.sin(a), -math.cos(a)
        at = lambda r, off: m.vert(r * s + off * c, 0.86, r * c - off * s)
        m.quad(at(r0, w), at(2.75, w), at(2.75, -w), at(r0, -w))


write("gauge_ticks", ticks)
write("gauge_needle", boxes((-0.1, 0, -2.4, 0.1, 0.12, 0.5)), (0, 0.98, 0))
write("gauge_hub", boxes((-0.35, 0.8, -0.35, 0.35, 1.25, 0.35)))

# --- The yoke: its base; its column, tilting (pitch); its wheel, turning on it (roll) ---
write("yoke_base", boxes((-3.4, 0.3, -2.8, 3.4, 1.0, 2.8)))
write("yoke_gaiter", boxes((-2.0, 1.0, -1.8, 2.0, 1.9, 1.8)))
YOKE = (0, 0.8, 0)
write("yoke_column", boxes((-0.65, 0, -0.65, 0.65, 6.0, 0.65)), YOKE)
write("yoke_collar", boxes((-0.95, 1.3, -0.95, 0.95, 2.1, 0.95)), YOKE)
WHEEL = (0, 6.6, 0)  # from the column's own pivot; faces +Z
write("yoke_wheel", boxes((-1.4, -1.0, -0.8, 1.4, 1.1, 0.8), (-4.2, -0.75, -0.5, -1.4, 0.15, 0.5), (1.4, -0.75, -0.5, 4.2, 0.15, 0.5),
                          (-4.6, -1.1, -0.6, -3.6, 2.8, 0.6), (3.6, -1.1, -0.6, 4.6, 2.8, 0.6)))
write("yoke_trim", boxes((-0.8, -0.5, 0.8, 0.8, 0.5, 0.95), (-4.65, -1.4, -0.65, -3.55, -0.7, 0.65), (3.55, -1.4, -0.65, 4.65, -0.7, 0.65)))
write("yoke_buttons", boxes((-4.35, 1.7, 0.6, -3.85, 2.2, 0.85), (3.85, 1.7, 0.6, 4.35, 2.2, 0.85)))

# --- The navball: leaning up toward whoever sits there; its parts from the ball's middle, out of its face +Z ---
R = 3.0
write("ball_stand", boxes((-7.5, 0.3, -3.6, -0.5, 1.6, 3.4)))
write("readout_stand", boxes((0.2, 0.3, -2.6, 7.2, 1.3, 2.9)))


def turned(build):
    """A lathe about Y turned to be about Z, its top toward +Z."""
    def f(m):
        n = len(m.v)
        build(m)
        m.v[n:] = [(x, -z, y) for x, y, z in m.v[n:]]
    return f


write("ball_cup", turned(lambda m: m.lathe([(2.4, -3.6), (3.35, -2.4), (3.35, 0.0)], sides=20, cap_bottom=True)))
write("ball_ring", turned(lambda m: m.lathe([(3.35, -0.5), (3.75, -0.4), (3.75, 0.45), (3.35, 0.6), (3.08, 0.3)], sides=20)))


def ball(m, across=24, down=12):
    # (Its middle's straight ahead north, sky up its Y: a place at heading h and pitch p at u = h/360, v = (90 - p)/180.)
    p = [[m.vert(R * math.cos(b) * math.sin(a), R * math.sin(b), R * math.cos(b) * math.cos(a), i / across, j / down)
          for i in range(across + 1) for a in [2 * math.pi * i / across]] for j in range(down + 1) for b in [math.pi / 2 - math.pi * j / down]]
    for j in range(down):
        for i in range(across):
            m.quad(p[j][i], p[j + 1][i], p[j + 1][i + 1], p[j][i + 1])


write("ball", ball, uv=True)
# (The nose's mark, over the ball.)
write("ball_nose", boxes((-1.5, -0.1, 3.15, -0.6, 0.1, 3.3), (0.6, -0.1, 3.15, 1.5, 0.1, 3.3), (-0.6, -0.32, 3.15, -0.25, 0.0, 3.3), (0.25, -0.32, 3.15, 0.6, 0.0, 3.3),
                         (-0.3, -0.55, 3.15, 0.3, -0.3, 3.3), (-0.09, -0.09, 3.15, 0.09, 0.09, 3.3)))


def lines(*all, wide=0.09):
    """Flat strokes on a plane facing +Z."""
    def f(m):
        for x0, y0, x1, y1 in all:
            l = math.hypot(x1 - x0, y1 - y0); nx, ny = -(y1 - y0) / l * wide, (x1 - x0) / l * wide
            m.quad(m.vert(x0 + nx, y0 + ny, 0), m.vert(x0 - nx, y0 - ny, 0), m.vert(x1 - nx, y1 - ny, 0), m.vert(x1 + nx, y1 + ny, 0))
    return f


ring = lambda r, n=10: [(r * math.cos(2 * math.pi * k / n), r * math.sin(2 * math.pi * k / n), r * math.cos(2 * math.pi * (k + 1) / n), r * math.sin(2 * math.pi * (k + 1) / n)) for k in range(n)]
cross = lambda r0, r1: [(r0 * math.cos(a), r0 * math.sin(a), r1 * math.cos(a), r1 * math.sin(a)) for a in [math.pi / 4 + k * math.pi / 2 for k in range(4)]]
write("mark_prograde", lines(*ring(0.42), (0, 0.42, 0, 0.78), (-0.42, 0, -0.78, 0), (0.42, 0, 0.78, 0), (-0.05, 0, 0.05, 0)))
write("mark_retrograde", lines(*ring(0.42), (-0.29, -0.29, 0.29, 0.29), (-0.29, 0.29, 0.29, -0.29), (0, -0.42, 0, -0.78)))
write("mark_normal", lines((-0.5, -0.33, 0, 0.5), (0, 0.5, 0.5, -0.33), (0.5, -0.33, -0.5, -0.33), (-0.05, 0, 0.05, 0)))
write("mark_antinormal", lines((-0.5, 0.33, 0, -0.5), (0, -0.5, 0.5, 0.33), (0.5, 0.33, -0.5, 0.33), (-0.05, 0, 0.05, 0)))
write("mark_radial_out", lines(*ring(0.26, 8), *cross(0.26, 0.65)))
write("mark_radial_in", lines(*ring(0.55), *cross(0.2, 0.55)))
# (The words beside it: a screen in a frame, from its own middle, facing +Z.)
write("readout_frame", boxes((-3.4, -2.5, -0.7, 3.4, 2.5, 0.0)))
write("readout_screen", boxes((-3.0, -2.1, 0.0, 3.0, 2.1, 0.08)))

# --- Textures ---
# The navball's (as client/map/Navball paints its own): sky over ground, headings across from north, pitches down from straight up.
W, H, UP = 256, 128, 4
im = Image.new("RGB", (W * UP, H * UP)); d = ImageDraw.Draw(im)
mix = lambda a, b, t: tuple(round(p * (1 - t) + q * t) for p, q in zip(a, b))
for y in range(H * UP):
    up = 1 - 2 * (y + 0.5) / (H * UP)
    d.line([(0, y), (W * UP, y)], fill=mix((0x4F, 0x9B, 0xD9), (0x12, 0x3A, 0x78), up) if up > 0 else mix((0xB0, 0x71, 0x3A), (0x4A, 0x2A, 0x14), -up))
line = (0xDC, 0xE6, 0xEE)
yof = lambda p: (90 - p) / 180 * H * UP
xof = lambda h: h / 360 * W * UP
for h in range(0, 360, 45):
    for y in range(int(yof(78)), int(yof(-78))):
        w = 2.2 / max(0.15, math.cos(math.radians(90 - 180 * y / (H * UP)))) * (1.4 if h % 90 == 0 else 1)
        for x in (xof(h), xof(h) + W * UP):
            d.line([(x - w, y), (x + w, y)], fill=line)
for p in range(-75, 76, 15):
    if p % 30 == 0 and p:
        d.rectangle([0, yof(p) - 2, W * UP, yof(p) + 1], fill=line)
    elif p:
        w = 22 / max(0.15, math.cos(math.radians(p)))
        for h in range(0, 361, 45):
            d.rectangle([xof(h) - w, yof(p) - 2, xof(h) + w, yof(p) + 1], fill=line)
d.rectangle([0, yof(0) - 5, W * UP, yof(0) + 4], fill=(255, 255, 255))
im = im.resize((W, H), Image.LANCZOS)
GLYPH = {"N": "110101101101101", "E": "111100110100111", "S": "111100111001111", "W": "101101111111101", "3": "111001111001111", "6": "111100111101111", "0": "111101101101111"}


def word(text, h, p, colour):
    x0 = round(h / 360 * W) - (len(text) * 4 - 1) // 2; y0 = round((90 - p) / 180 * H) - 2
    for n, c in enumerate(text):
        for k, b in enumerate(GLYPH[c]):
            if b == "1":
                im.putpixel(((x0 + n * 4 + k % 3) % W, y0 + k // 3), colour)


for h, t in ((0, "N"), (90, "E"), (180, "S"), (270, "W")):
    word(t, h + 7, 6, (255, 144, 112) if h == 0 else (255, 255, 255))
for h in range(0, 360, 90):
    for p in (-60, -30, 30, 60):
        word(str(abs(p)), h + 22.5, p + 5, (255, 255, 255))
im.convert("RGBA").save(RES + "/textures/block/navball.png")

# Modules' icons.
P = {".": None, "k": (24, 27, 33), "d": (52, 60, 74), "s": (139, 150, 165), "l": (190, 198, 208), "b": (214, 158, 70), "B": (150, 104, 40), "r": (205, 50, 42),
     "c": (226, 221, 206), "a": (255, 182, 72), "u": (79, 155, 217), "g": (160, 104, 54), "w": (250, 250, 250), "y": (224, 165, 31)}
ICONS = {
    "yoke": ["................", "................", ".kk..........kk.", ".rk..........kr.", ".kk...kkkk...kk.", ".kk...kbbk...kk.", ".kkkkkkbbkkkkkk.", ".kkkkkkkkkkkkkk.",
             ".bb....ss....bb.", ".......ss.......", ".......bb.......", ".......ss.......", "....ssssssss....", "...sddddddddl...", "...llllllllll...", "................"],
    "throttle": ["................", ".....bbbbbb.....", ".....bbbbbb.....", ".....BBBBBB.....", "......BssB......", ".......ss.......", ".......ss.......", "..dddddssddddd..",
                 "..dl.dkssk.dld..", "..d..dkkkk..dd..", "..dl.dkkkk.dld..", "..d..dkkkk..dd..", "..dl.dkkkk.dld..", "..d..dddddd.dd..", "..dddddddddddd..", "................"],
    "switches": ["................", ".dddddd.dddddd..", ".dssasd.dsscsd..", ".dcsssd.dkcssd..", ".dkkssd.dkkssd..", ".dkkssd.dkkssd..", ".dddddd.dddddd..", "................",
                 ".dddddd.dddddd..", ".dssasd.dsscsd..", ".dcsssd.dkcssd..", ".dkkssd.dkkssd..", ".dkkssd.dkkssd..", ".dddddd.dddddd..", "................", "................"],
    "cutoff": ["................", "................", ".yykkyykkyykkyy.", ".ykkyykkyykkyyk.", ".kk..........kk.", ".k..ssssssss..y.", ".y..srrrrrrs..y.", ".y..srrrrrrs..k.",
               ".k..srrrrrrs..k.", ".k..srrrrrrs..y.", ".y..ssssssss..y.", ".yy..........yy.", ".ykkyykkyykkyyk.", ".kkyykkyykkyykk.", "................", "................"],
    "gauge": ["................", ".....bbbbbb.....", "...bbccccccbb...", "..bcckccccrccb..", "..bccccccrcccb..", ".bccccccrccccBb.", ".bkcccccrcccckb.", ".bccccckkccccBb.",
              ".bccccckkccccBb.", ".bkccccccccckBb.", ".bccccccccccBBb.", "..bcckccckccBb..", "..bbccccccBBb...", "...bbbbbbbbb....", "................", "................"],
    "navball": ["................", ".....ssssss.....", "...ssuuuuuuss...", "..suuuuwuuuuul..", "..suuuuwuuuuul..", ".suuuuuwuuuuuul.", ".suaaauuuuaaaul.", ".swwwwauuawwwwl.",
                ".sggggaaaaggggl.", ".sggggggggggggl.", ".sgggggwggggggl.", "..sggggwgggggl..", "..sggggwgggggl..", "...llggggggll...", ".....llllll.....", "................"],
}
os.makedirs(RES + "/textures/item", exist_ok=True)
for name, rows in ICONS.items():
    i = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    for y, row in enumerate(rows):
        for x, c in enumerate(row[:16]):
            if P[c]:
                i.putpixel((x, y), P[c] + (255,))
    i.save("%s/textures/item/module_%s.png" % (RES, name))


# --- Block models: the panel's (its item's) and the seat's ---
def element(b, texture, **faces):
    return {"from": list(b[:3]), "to": list(b[3:]), "faces": {f: {"texture": faces.get(f, texture)} for f in ("down", "up", "north", "south", "west", "east")}}


def model(name, textures, elements, **more):
    path = "%s/models/block/%s.json" % (RES, name)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    json.dump({"parent": "block/block", "textures": textures, "elements": elements, **more}, open(path, "w"), indent=1)


dark = {"particle": "minecraft:block/polished_deepslate", "body": "minecraft:block/polished_deepslate", "top": "minecraft:block/smooth_basalt", "foot": "minecraft:block/black_concrete"}
model("control_panel", dark, [element((0, 0, 0, 16, 1, 16), "#foot")] + [element((0, 1, 2 * k, 16, 13.5 - k, 2 * k + 2), "#body", up="#top") for k in range(4)])
model("helm_seat", {"particle": "minecraft:block/red_wool", "cloth": "minecraft:block/red_wool", "metal": "minecraft:block/iron_block", "dark": "minecraft:block/polished_deepslate"}, [
    element((5, 0, 5, 11, 4, 11), "#dark"), element((1.5, 4, 1.5, 14.5, 5, 14.5), "#metal"), element((2, 5, 2, 14, 8, 14), "#cloth"),
    element((2, 8, 12, 14, 21, 15), "#cloth"), element((4, 21, 12.5, 12, 24, 14.5), "#cloth"), element((1.5, 5, 14.5, 14.5, 18, 15.5), "#metal")])
print("written control panel parts")
