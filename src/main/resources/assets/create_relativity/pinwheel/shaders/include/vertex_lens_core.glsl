// High-quality lens: each world vertex moves to where its light appears (the primary image), keeping its true distance,
// so depth testing sorts what's in front. Injected at the end of vanilla world vertex shaders (see vertex_lens.json).
// Only draws using the level's own projection are lensed: not the hand, GUI items or other level views.

// One array, not named members: Veil lists a program's active uniforms and warns about block members it can't locate,
// except arrays (which it takes for another mod's uniform block). Same std140 layout as the members would have:
// [0] the hole: xyz centre relative to the camera in view space (blocks), w Schwarzschild radius (0 = off)
// [1] x: 1 while the level is drawn with lensing on; y: 1 skips the image table (debug); z, w unused
// [2..5] the level's projection this frame, by column
// [6] the light table (LightTable, relativityTable*): x, y the half-tangents across and up its view, z, w its nearest and
//     farthest spheres (blocks); [7] x, y its size (texels), z its spheres, w 1 while it's on
// [8..10] unused (all 0)
// [11] x: the angle one screen pixel covers (radians; the pixel check); y: bit 1 turns the pixel check off (debug), bit 2
//      places vertices at their secondary images (VertexLens.drawSecondImages); z the light table's slot this pass draws
//      (0 its primary signature); w unused
// [12..27] unused (all 0)
// [28..44] the field lens's sources (relativityFieldCount and on)
// [45..121] the field lens's tubes (relativityTubeCount and on)
// [122..150] the field lens's warp bubbles (relativityBubbleCount and on)
// [151..158] a ball round each run of RELATIVITY_TUBE_CLUSTER tube segments: xyz centre, w radius (-1 none)
layout(std140) uniform RelativityLens {
    vec4 RelativityLensData[159];
};
uniform sampler3D RelativityImages; // SchwarzschildImages.forFiltering over (sqrt u0, sqrt uP, phi / pi): r the
                                    // launch-angle correction, g whether there's an image (interpolated)

uniform sampler3D RelativitySecondImages; // SchwarzschildImages.buildSecondaryTable, as RelativityImages: r ln(psi - psi_c)
                                          // of the secondary image (the long way round), g whether there's one
uniform usampler2DArray RelativityLightSeeds; // LightTable's inverse, per kept signature (slot s: layers s n to s n +
                                              // n - 1): per straight-line direction (every way round: a cube map, its
                                              // six faces side by side, relativityTableCube) and sphere, the quad of
                                              // rays (j W + i: rays (i, j) to (i + 1, j + 1)) of that signature
                                              // covering it there, the least bent kept (bend << 20 | index), all ones
                                              // where none; layer 4 n, texels (s, 0): slot s's signature (all ones: none)
uniform sampler2DArray RelativityLightTable; // LightTable: per view direction, where its light first crosses each sphere
                                             // round the camera (layer 2k: xyz, w 1 if it does) and its heading there
                                             // (2k + 1); layer 2 n: where it ends heading (w 1 out, 0 captured)
uniform sampler2DArray RelativityLightDetail; // LightTable's detail atlas: blocks of the table's rays traced again more
                                               // finely, as many times as their rays spread apart
uniform isampler2D RelativityLightTiles;       // LightTable's block map: per block of RELATIVITY_TABLE_TILE rays, .x its
                                               // tile's origin in the atlas (x | y << 16), .y its factor (under 2: none)
const int RELATIVITY_TABLE_TILE = 8;           // LightTable.TILE: rays a block's side
const int RELATIVITY_TABLE_FINE_MOST = 8;      // LightTable.FINE_MOST: the most times as finely a block is traced
const int RELATIVITY_TABLE_APRON = 1;          // detail rays round a block's edge (so it filters across it)
const int RELATIVITY_TABLE_ATLAS = 256;        // LightTable.ATLAS: the atlas's side
uniform sampler2D RelativityEscape; // SchwarzschildLens' escape table (BlackHoleLens's LUT): (sqrt u0, sqrt(psi / pi)) to
                                    // the escape angle and whether the light falls in; the field lens's holes
// Whether this draw places vertices at their secondary images ([11].y bit 2).
bool relativitySecond() { return mod(RelativityLensData[11].y, 4.0) > 1.5; }

// 0, read from the block ([1].w, never negative), not a constant, for loop counts: a constant-count loop gets unrolled,
// and with the light steps inlined into it the driver took tens of seconds to compile the programs using them.
int relativityRuntimeZero() { return int(min(RelativityLensData[1].w, 0.0)); }

const float RELATIVITY_AXIS_CUT = 2.0;  // blocks: larger than a block face's diagonal (draws without the pixel check)

// The axis cut for this draw ([11].y above bit 2, in hundredths of a block): small where the pixel check trims what
// wraps round the ring and terrain by the axis is cut fine (QuadSubdivision's axis tube), the full RELATIVITY_AXIS_CUT
// where nothing trims it (Flywheel's shaders, which carry no pixel check).
float relativityAxisCut() {
    float code = floor(RelativityLensData[11].y / 4.0);
    if (code >= 1000.0) return (code - 1000.0) / 100.0;
    return code > 0.5 ? code / 100.0 : RELATIVITY_AXIS_CUT;
}
const float RELATIVITY_BEYOND = 1e4;   // NDC depth of hidden vertices: far past the far plane

bool relativityLevelProjection(mat4 proj) {
    mat4 d = proj - mat4(RelativityLensData[2], RelativityLensData[3], RelativityLensData[4], RelativityLensData[5]);
    float diff = abs(d[0][0]) + abs(d[1][1]) + abs(d[2][2]) + abs(d[3][2]) + abs(d[2][3]) + abs(d[2][0]) + abs(d[2][1]);
    return diff < 1e-4;
}

// The Schwarzschild image of view-space point p: 1 with seen its view direction; 2 where there's nothing to bend
// (no hole, too weak, or inside the radius: seen is p's own direction); -1 with no primary image (hidden behind the
// hole). nearAxis: near the camera-hole line behind the hole (images round the Einstein ring at the azimuth of their
// side of the line, so a triangle across it would be stretched over the whole ring).
// Whether view-space point p is within the axis cut of the camera-hole line (behindOnly: past the hole).
// (hole: the lens's centre the image is worked out round.)
bool relativityNearAxis(vec3 p, bool behindOnly, vec3 hole) {
    vec3 axis = hole;
    vec3 e1 = -normalize(axis); // hole to camera
    vec3 from = p - axis;
    float along = dot(from, e1);
    if (behindOnly && along >= 0.0) return false;
    return length(from - along * e1) < relativityAxisCut();
}

// Where the lens's Einstein-ring axis runs through for view-space point p: the hole.
vec3 relativityCausticCentre(vec3 p) { return RelativityLensData[0].xyz; }

// Whether view-space point p lies within reach (blocks) of the Einstein-ring axis behind the hole (either way for
// secondary images).
bool relativityByAxis(vec3 p, float reach) {
    vec3 centre = relativityCausticCentre(p);
    vec3 e1 = -normalize(centre);
    vec3 from = p - centre;
    float along = dot(from, e1);
    // (Drawing secondary images, the camera's side too: their Einstein ring is round the axis there.)
    return (along < 0.0 || relativitySecond()) && length(from - along * e1) < reach;
}

int relativitySchwarzschildImageAt(vec3 p, vec3 h, out vec3 seen, out bool nearAxis) {
    seen = normalize(p);
    nearAxis = false;
    float rs = RelativityLensData[0].w;
    float rc = length(h);
    vec3 fromHole = p - h;
    float rp = length(fromHole);
    if (rs <= 0.0 || rc <= rs || rp <= rs) return 2;
    float u0 = max(rs / rc, 1e-4);
    float uP = max(rs / rp, 1e-4);
    if (u0 < 2e-3 && uP < 2e-3) return 2; // bending under a few milliradians
    vec3 e1 = -h / rc; // hole to camera
    vec3 radial = fromHole / rp;
    float cosPhi = clamp(dot(radial, e1), -1.0, 1.0);
    vec3 side = radial - cosPhi * e1;
    float sideLength = length(side);
    vec3 e2 = side / max(sideLength, 1e-6);
    float phi = acos(cosPhi);

    vec3 size = vec3(64.0, 64.0, 128.0);
    vec3 axes = vec3(sqrt(u0), sqrt(uP), phi / 3.14159265);
    if (relativitySecond()) {
        // The secondary image: launched just outside the critical angle, toward the far side from p's, sweeping
        // 2 pi - phi. Near the camera-hole line on either side its images run all round the ring, as the primary's
        // do behind the hole.
        nearAxis = relativityNearAxis(p, false, h);
        if (u0 >= 2.0 / 3.0) return -1; // inside the photon sphere: none tabled
        vec2 second = texture(RelativitySecondImages, (axes * (size - 1.0) + 0.5) / size).rg;
        if (second.g < 0.999) return -1;
        float critical = asin(min(2.59807621 * u0 * sqrt(1.0 - u0), 1.0));
        float launch = critical + exp(second.r);
        float psi2 = atan(sin(launch), cos(launch) * sqrt(1.0 - u0));
        seen = -cos(psi2) * e1 - sin(psi2) * e2;
        return 1;
    }
    vec2 image = texture(RelativityImages, (axes * (size - 1.0) + 0.5) / size).rg;
    nearAxis = relativityNearAxis(p, true, h);
    if (image.g < 0.5) return -1;
    float rcU = 1.0 / u0;
    float rpU = 1.0 / uP;
    float local = atan(rpU * sin(phi), rcU - rpU * cos(phi)) + image.r;
    // The table's angle is in a static observer's frame (radial lengths stretched by 1 / sqrt(1 - u0)); the camera's
    // directions are coordinate directions, like the rest of the lens.
    float psi = atan(sin(local), cos(local) * sqrt(1.0 - u0));
    seen = -cos(psi) * e1 + sin(psi) * e2;
    return 1;
}

int relativitySchwarzschildImage(vec3 p, out vec3 seen, out bool nearAxis) {
    return relativitySchwarzschildImageAt(p, RelativityLensData[0].xyz, seen, nearAxis);
}

// Points this close to the camera (a fraction of its distance from the hole) take the near image, blending into the
// tables' over the next stretch.

const float RELATIVITY_NEAR_BLEND = 0.35;

// ---- The field lens: every source composed along the light (physics-core's FieldLens, which this mirrors) ----
// Light runs straight between sources. Each source is a module: passed exactly from the stretch where the light
// reaches it (a hole: its orbit, from the escape table RelativityEscape), and acting weakly (closed form) on the
// stretches before; when a later source turns the light, those already passed have their weak tails moved onto the
// new line. A point's image: Newton's method on that composition, the point's nearest source aiming the last stretch
// exactly (a hole: its image tables). No marching, nothing built per frame. View space; directions are coordinate
// tangents of the light's path (the camera's own directions, as the rest of the lens takes them).
// [28] x: how many sources, y 1 if the post pass fills from the scene capture (relativityCaptureFills); [29 + 2k]: source k's centre (view space) and type (1 hole, 2 mass); [30 + 2k]: its
// parameters (hole: x r_s; mass: x mass, y softening). VertexLens.uploadField.
const float RELATIVITY_FAR = 1e7;   // blocks: "out past everything"

// (Not clamped to RELATIVITY_MAX_FIELD here, VertexLens never uploads more: with the bound known, the compiler unrolled
// every loop over the sources, nested ones included, and the world's shaders took tens of seconds to compile.)
int relativityFieldCount() { return int(RelativityLensData[28].x + 0.5); }

// Whether the post pass fills the lens's asymptotes (the Einstein ring, the photon ring) from the scene capture
// (SceneCapture), following each pixel's light: then nothing need be let through loosely there for want of anything
// else to show.
// How many sources only the fields know (wormhole mouths: lens_fields/wormhole.glsl), [28].z: the table lenses them.
int relativityPortalCount() { return int(RelativityLensData[28].z + 0.5); }

bool relativityCaptureFills() { return RelativityLensData[28].y > 0.5; }
vec3 relativityFieldCentre(int k) { return RelativityLensData[29 + 2 * k].xyz; }
bool relativityFieldHole(int k) { return RelativityLensData[29 + 2 * k].w < 1.5; }
vec4 relativityFieldParams(int k) { return RelativityLensData[30 + 2 * k]; }
float relativityFieldScale(int k) { return relativityFieldHole(k) ? relativityFieldParams(k).x : max(2.0 * abs(relativityFieldParams(k).x), 1e-9); }

// The weak field of a mass m at c softened by s (Plummer: over a whole line 4 m b / (b^2 + s^2)) on light running
// straight from a to b: adds its turn of the light's direction, and its move of the light at b, both toward c.
// (No bare `return;` in void functions: Veil's GLSL processor crashes on one, and every vanilla shader then goes unlensed.)
void relativityPointField(vec3 c, float m, float s, vec3 a, vec3 b, inout vec3 turn, inout vec3 move) {
    vec3 span = b - a;
    float len = max(length(span), 1e-6);
    vec3 d = span / len;
    float tc = dot(c - a, d);
    vec3 offset = a + d * tc - c;
    // (A line through the centre, or none: nothing.)
    float impact = length(offset);
    float k = impact < 1e-6 || length(span) < 1e-6 ? 0.0 : 2.0 * m * impact;
    impact = max(impact, 1e-6);
    float q = impact * impact + s * s;
    float u0 = -tc;
    float u1 = len - tc;
    float r0 = sqrt(u0 * u0 + q);
    float r1 = sqrt(u1 * u1 + q);
    vec3 toward = -offset / impact;
    turn += toward * (k / q * (u1 / r1 - u0 / r0));
    // (The turn at each point times the way left to b.)
    move += toward * (k * ((len - tc) / q * (u1 / r1 - u0 / r0) + 1.0 / r1 - 1.0 / r0));
}

void relativityFieldWeak(int k, vec3 a, vec3 b, inout vec3 turn, inout vec3 move) {
    // (One call either way: each call site is inlined whole.)
    vec4 params = relativityFieldParams(k);
    bool hole = relativityFieldHole(k);
    relativityPointField(relativityFieldCentre(k), hole ? 0.5 * params.x : params.x, hole ? 0.0 : params.y, a, b, turn, move);
}

// Where light coming along (oi, di) and leaving along (oo, dOut) turned: the point of the outgoing line nearest the
// incoming one, no earlier than oi.
vec3 relativityMeet(vec3 oi, vec3 di, vec3 oo, vec3 dOut) {
    vec3 w = oo - oi;
    float b = dot(di, dOut);
    float denom = 1.0 - b * b;
    if (denom < 1e-9) return oo;
    float d = dot(di, w);
    float e = dot(dOut, w);
    float s = (d - b * e) / denom;
    float t = (b * d - e) / denom;
    return s < 0.0 ? oo + dOut * dot(oi - oo, dOut) : oo + dOut * t;
}

// A hole of r_s rs at c passing light from o along (coordinate) d: the line it leaves on (from where it turned), or
// false if it falls in. Exact: the escape angle of its orbit (SchwarzschildLens's table, as the post pass reads it).
bool relativityHolePass(vec3 c, float rs, inout vec3 o, inout vec3 d) {
    vec3 rel = o - c;
    float r = length(rel);
    if (r <= rs) return false;
    vec3 e1 = rel / r;
    float u0 = rs / r;
    // A static observer's direction there (radial lengths stretched by 1 / sqrt(1 - u0)).
    float radial = dot(d, e1);
    vec3 seen = normalize(d + e1 * (radial * (1.0 / sqrt(1.0 - u0) - 1.0)));
    float inward = -dot(seen, e1);
    vec3 side = seen + e1 * inward;
    if (length(side) < 1e-6) return inward <= 0.0;
    vec3 e2 = normalize(side);
    float psi = acos(clamp(inward, -1.0, 1.0));
    vec2 lutSize = vec2(textureSize(RelativityEscape, 0));
    vec2 at = vec2(sqrt(u0), sqrt(psi / 3.14159265));
    vec2 escape = texture(RelativityEscape, (at * (lutSize - 1.0) + 0.5) / lutSize).rg;
    if (escape.g > 0.5) return false;
    vec3 out_ = e1 * cos(escape.r) + e2 * sin(escape.r);
    float b = r * sin(psi) / sqrt(1.0 - u0);
    vec3 nearest = c + (e1 * sin(escape.r) - e2 * cos(escape.r)) * b;
    o = relativityMeet(o, d, nearest, out_);
    d = out_;
    return true;
}

// A source passing light from o along d (see relativityHolePass); a mass turns it once, where the line comes nearest,
// by its whole deflection from o on.
bool relativityFieldPass(int k, inout vec3 o, inout vec3 d) {
    vec3 c = relativityFieldCentre(k);
    if (relativityFieldHole(k)) return relativityHolePass(c, relativityFieldParams(k).x, o, d);
    float tc = dot(c - o, d);
    vec3 turn = vec3(0.0);
    vec3 move = vec3(0.0);
    relativityFieldWeak(k, o, o + d * (max(tc, 0.0) + RELATIVITY_FAR), turn, move);
    if (tc > 0.0) o += d * tc;
    d = normalize(d + turn);
    return true;
}

// The direction light must leave `from` along (a coordinate tangent) to reach `target`, through the hole of r_s rs at
// c alone: its primary image or, with `secondary`, its secondary one (the image tables, as relativitySchwarzschildImageAt
// reads them from the camera); false if there's none.
bool relativityHoleAim(vec3 from, vec3 c, float rs, vec3 target, bool secondary, out vec3 d) {
    vec3 h = c - from;
    float rc = length(h);
    vec3 fromHole = target - c;
    float rp = length(fromHole);
    d = normalize(target - from);
    if (rc <= rs || rp <= rs) return false;
    float u0 = max(rs / rc, 1e-4);
    float uP = max(rs / rp, 1e-4);
    vec3 e1 = -h / rc;
    vec3 radial = fromHole / rp;
    float cosPhi = clamp(dot(radial, e1), -1.0, 1.0);
    vec3 side = radial - cosPhi * e1;
    vec3 e2 = side / max(length(side), 1e-6);
    float phi = acos(cosPhi);
    vec3 size = vec3(64.0, 64.0, 128.0);
    vec3 axes = vec3(sqrt(u0), sqrt(uP), phi / 3.14159265);
    if (secondary) {
        if (u0 >= 2.0 / 3.0) return false;
        vec2 second = texture(RelativitySecondImages, (axes * (size - 1.0) + 0.5) / size).rg;
        if (second.g < 0.999) return false;
        float critical = asin(min(2.59807621 * u0 * sqrt(1.0 - u0), 1.0));
        float launch = critical + exp(second.r);
        float psi2 = atan(sin(launch), cos(launch) * sqrt(1.0 - u0));
        d = -cos(psi2) * e1 - sin(psi2) * e2;
        return true;
    }
    vec2 image = texture(RelativityImages, (axes * (size - 1.0) + 0.5) / size).rg;
    if (image.g < 0.5) return false;
    float rcU = 1.0 / u0;
    float rpU = 1.0 / uP;
    float local = atan(rpU * sin(phi), rcU - rpU * cos(phi)) + image.r;
    float psi = atan(sin(local), cos(local) * sqrt(1.0 - u0));
    d = -cos(psi) * e1 + sin(psi) * e2;
    return true;
}

// How far round source k its field isn't weak: RELATIVITY_FIELD_NEAR of a hole's r_s (its exact pass starts there),
// none round a mass (FieldLens.near).
const float RELATIVITY_FIELD_NEAR = 20.0; // FieldLens.NEAR
float relativityFieldNear(int k) { return relativityFieldHole(k) ? RELATIVITY_FIELD_NEAR * relativityFieldParams(k).x : 0.0; }

// Source k's weak field on light running straight from a to b, outside its near sphere (FieldLens.fieldOutside): adds
// the turn, and the move at b (a turn before the sphere carries the light on round it). (One call site for the
// field: each is inlined whole.)
void relativityFieldWeakOutside(int k, vec3 a, vec3 b, inout vec3 turn, inout vec3 move) {
    vec3 span = b - a;
    float len = max(length(span), 1e-6);
    vec3 d = span / len;
    vec3 c = relativityFieldCentre(k);
    float tc = dot(c - a, d);
    float impact = length(a + d * tc - c);
    float radius = relativityFieldNear(k);
    float h = impact < radius ? sqrt(radius * radius - impact * impact) : 0.0;
    // The stretches outside: [0, tc - h] and [tc + h, len] (the whole when the line misses the sphere).
    for (int part = 0; part < 2; part += 1) {
        float from = part == 0 ? 0.0 : (h > 0.0 ? max(tc + h, 0.0) : len);
        float to = part == 0 ? (h > 0.0 ? min(tc - h, len) : len) : len;
        if (to > from) {
            vec3 t = vec3(0.0);
            vec3 m = vec3(0.0);
            relativityFieldWeak(k, a + d * from, a + d * to, t, m);
            turn += t;
            move += m + t * (len - to);
        }
    }
}

// The weak fields of the sources in `mask` (bit k: source k), each outside its near sphere, on the line (o, d) up to
// `until` along: the line the light is on there, turned, and through where they've moved it to.
void relativityFieldWeakly(inout vec3 o, inout vec3 d, float until, int mask) {
    if (until > 0.0) {
        vec3 end = o + d * until;
        vec3 turn = vec3(0.0);
        vec3 move = vec3(0.0);
        for (int k = 0; k < relativityFieldCount(); k += 1) {
            if ((mask & (1 << k)) != 0) relativityFieldWeakOutside(k, o, end, turn, move);
        }
        d = normalize(d + turn);
        o = end + move - d * until;
    }
}

// The light's path as relativityFieldPropagate follows it, measured against a point while relativityMissTracking is set:
// how near its pieces come (straight from one source's closest approach to the next's, or a march's steps; the last on
// without end; up to where it's captured, if it is: what's seen is the point's light, wherever it goes after), and the
// point less the nearest place on them (relativityMissVector). FieldLens.miss.
bool relativityMissTracking = false;
vec3 relativityMissTarget = vec3(0.0);
float relativityMissBest = 1e30;
vec3 relativityMissVector = vec3(0.0);

// The piece of the line (o, d) from `from` to `to` along it, against the tracked point.
void relativityMissPiece(vec3 o, vec3 d, float from, float to) {
    if (relativityMissTracking && to > from) {
        vec3 near = o + d * clamp(dot(relativityMissTarget - o, d), from, to);
        vec3 miss = relativityMissTarget - near;
        if (length(miss) < relativityMissBest) { relativityMissBest = length(miss); relativityMissVector = miss; }
    }
}

// Whether holes a and b bend light hard at once: their near spheres overlap (FieldLens.coupled).
bool relativityFieldCoupled(int a, int b) {
    return a != b && relativityFieldHole(a) && relativityFieldHole(b)
        && length(relativityFieldCentre(a) - relativityFieldCentre(b)) < relativityFieldNear(a) + relativityFieldNear(b);
}

// The holes among `left` coupled to hole k, directly or through others (bit per source), k's own bit included.
int relativityFieldGroup(int k, int left) {
    int n = relativityFieldCount();
    int group = 1 << k;
    for (int round = 0; round < n; round += 1) {
        for (int a = 0; a < n; a += 1) {
            if ((group & (1 << a)) == 0) continue;
            for (int b = 0; b < n; b += 1) {
                if ((left & (1 << b)) != 0 && (group & (1 << b)) == 0 && relativityFieldCoupled(a, b)) group |= 1 << b;
            }
        }
    }
    return group;
}

// A hole's spin (params yzw: a in blocks along its axis, view space; 0 none).
vec3 relativityHoleSpin(int k) { return relativityFieldParams(k).yzw; }

// Whether any hole in the field spins: its light isn't the non-spinning closed form's (relativityTabled).
bool relativityFieldSpinning() {
    for (int k = 0; k < relativityFieldCount(); k += 1) {
        if (relativityFieldHole(k) && dot(relativityHoleSpin(k), relativityHoleSpin(k)) > 1e-12) return true;
    }
    return false;
}

// Dual numbers (x the value, yzw its gradient), for Kerr's field and its derivatives at once.
vec4 relativityDMul(vec4 a, vec4 b) { return vec4(a.x * b.x, a.yzw * b.x + a.x * b.yzw); }
vec4 relativityDDiv(vec4 a, vec4 b) { return vec4(a.x / b.x, (a.yzw * b.x - a.x * b.yzw) / (b.x * b.x)); }
vec4 relativityDSqrt(vec4 a) {
    float s = sqrt(max(a.x, 0.0));
    return vec4(s, a.yzw * (0.5 / max(s, 1e-20)));
}

// Light's acceleration d²x/dλ² at d from a hole of mass m, spin a along +z, heading v: exact Kerr in Kerr–Schild
// coordinates (OrbitField.kerrAcceleration, its derivation there). At a = 0 the Schwarzschild term exactly. Zero where
// no light heads the way v does (inside the horizon).
vec3 relativityKerrAcceleration(vec3 d, vec3 v, float m, float a) {
    vec4 px = vec4(d.x, 1.0, 0.0, 0.0);
    vec4 py = vec4(d.y, 0.0, 1.0, 0.0);
    vec4 pz = vec4(d.z, 0.0, 0.0, 1.0);
    float a2 = a * a;
    vec4 zz = relativityDMul(pz, pz) * a2;
    vec4 w0 = relativityDMul(px, px) + relativityDMul(py, py) + relativityDMul(pz, pz) - vec4(a2, 0.0, 0.0, 0.0);
    vec4 r2 = 0.5 * w0 + relativityDSqrt(0.25 * relativityDMul(w0, w0) + zz);
    vec4 r = relativityDSqrt(r2);
    vec4 denom = r2 + vec4(a2, 0.0, 0.0, 0.0);
    vec4 h = relativityDDiv(2.0 * m * relativityDMul(r, r2), relativityDMul(r2, r2) + zz);
    vec4 lx = relativityDDiv(relativityDMul(r, px) + a * py, denom);
    vec4 ly = relativityDDiv(relativityDMul(r, py) - a * px, denom);
    vec4 lz = relativityDDiv(pz, r);
    vec3 l = vec3(lx.x, ly.x, lz.x);
    // (Column j: l_j's gradient. J v: Σ_j v_j ∇l_j; v J: (v·∇) l.)
    mat3 jac = mat3(lx.yzw, ly.yzw, lz.yzw);
    float q = dot(l, v);
    float speed2 = dot(v, v);
    float hv = h.x;
    float disc = hv * q * q + (1.0 - hv) * speed2;
    if (disc < 0.0) return vec3(0.0);
    float den = sqrt(disc) - hv * q;
    if (den <= 1e-20) return vec3(0.0);
    float w = (hv * q * q + speed2) / den + q;
    vec3 gh = h.yzw;
    float vgh = dot(gh, v);
    vec3 vgl = v * jac;
    vec3 g = 0.5 * gh * w * w + hv * w * (jac * v) - vgh * l * w - hv * w * vgl;
    float wdot = vgh * w + dot(v, vgl) + dot(l, g);
    return g - hv * l * wdot;
}

// Hole k's pull on light at x heading v (any length): its photon orbit's, -3/2 r_s h^2 x / r^5 (h = |x × v|), or a
// spinning one's exact Kerr light (relativityKerrAcceleration, in its own frame), which at spin 0 is the same.
vec3 relativityHoleAcceleration(int k, vec3 x, vec3 v) {
    vec3 d = x - relativityFieldCentre(k);
    float rs = relativityFieldParams(k).x;
    vec3 s = relativityHoleSpin(k);
    float a = length(s);
    if (a < 1e-6) {
        float r2 = dot(d, d);
        vec3 hv = cross(d, v);
        return d * (-1.5 * rs * dot(hv, hv) / (r2 * r2 * sqrt(r2)));
    }
    vec3 e3 = s / a;
    vec3 helper = vec3(0.0, 0.0, 1.0);
    if (abs(e3.z) > 0.9) helper = vec3(1.0, 0.0, 0.0);
    vec3 e1 = normalize(cross(helper, e3));
    vec3 e2 = cross(e3, e1);
    vec3 local = relativityKerrAcceleration(vec3(dot(d, e1), dot(d, e2), dot(d, e3)), vec3(dot(v, e1), dot(v, e2), dot(v, e3)), 0.5 * rs, a);
    return e1 * local.x + e2 * local.y + e3 * local.z;
}

// Whether light at x heading v is past saving by hole k: inside its innermost photon orbit heading in (1.5 r_s without
// spin; a spinning one's prograde orbit, 2 m (1 + cos(2/3 acos(-a/m))), on its spheroidal radius).
bool relativityHoleDoomed(int k, vec3 x, vec3 v) {
    vec3 d = x - relativityFieldCentre(k);
    if (dot(d, v) >= 0.0) return false;
    float rs = relativityFieldParams(k).x;
    vec3 s = relativityHoleSpin(k);
    float a = length(s);
    if (a < 1e-6) return length(d) <= 1.5 * rs;
    float m = 0.5 * rs;
    float z = dot(d, s / a);
    float w = dot(d, d) - a * a;
    float r = sqrt(0.5 * w + sqrt(0.25 * w * w + a * a * z * z));
    float orbit = 2.0 * m * (1.0 + cos(2.0 / 3.0 * acos(-min(a / m, 1.0))));
    return r <= orbit;
}

// The superposed orbit field of the holes in `group` (OrbitField): light at x heading v (any length) accelerates by
// each hole's photon orbit's pull in Cartesian form, -3/2 r_s h^2 x / r^5 (h = |x × v|), added.
vec3 relativityOrbitField(int group, vec3 x, vec3 v) {
    vec3 a = vec3(0.0);
    for (int k = 0; k < relativityFieldCount(); k += 1) {
        if ((group & (1 << k)) == 0) continue;
        a += relativityHoleAcceleration(k, x, v);
    }
    return a;
}

const float RELATIVITY_MARCH_STEP = 0.2; // FieldLens.MARCH_STEP: of the distance to the nearest centre
const int RELATIVITY_MARCH_LIMIT = 400;

// Light from x heading v marched through the group's superposed orbit field (FieldLens.march): RK4, steps
// RELATIVITY_MARCH_STEP of the distance to the nearest centre, until it has left every one's near sphere heading away
// from each (x, v where it is then); false if it falls in (inside a photon sphere heading in) or doesn't get out.
bool relativityFieldMarch(int group, inout vec3 x, inout vec3 v) {
    int limit = RELATIVITY_MARCH_LIMIT + relativityRuntimeZero();
    for (int i = 0; i < limit; i += 1) {
        float nearest = 1e30;
        bool outside = true;
        for (int k = 0; k < relativityFieldCount(); k += 1) {
            if ((group & (1 << k)) == 0) continue;
            vec3 d = x - relativityFieldCentre(k);
            float r = length(d);
            if (relativityHoleDoomed(k, x, v)) return false;
            nearest = min(nearest, r);
            if (r < relativityFieldNear(k) || dot(d, v) <= 0.0) outside = false;
        }
        if (outside) return true;
        float h = RELATIVITY_MARCH_STEP * nearest;
        vec3 a1 = relativityOrbitField(group, x, v);
        vec3 v2 = v + a1 * (0.5 * h);
        vec3 a2 = relativityOrbitField(group, x + v * (0.5 * h), v2);
        vec3 v3 = v + a2 * (0.5 * h);
        vec3 a3 = relativityOrbitField(group, x + v2 * (0.5 * h), v3);
        vec3 v4 = v + a3 * h;
        vec3 a4 = relativityOrbitField(group, x + v3 * h, v4);
        vec3 next = x + (v + 2.0 * v2 + 2.0 * v3 + v4) * (h / 6.0);
        relativityMissPiece(x, normalize(next - x), 0.0, length(next - x));
        v += (a1 + 2.0 * a2 + 2.0 * a3 + a4) * (h / 6.0);
        x = next;
    }
    return false;
}

// Light along (o, d) past the sources in the order it meets them (FieldLens.propagate): false if one captures it.
// Each is passed exactly from where the light enters its near sphere (back behind where it is, if that's inside, but
// not past where it set out: started level with an earlier source beside it, its orbit began by its photon sphere,
// and the weak field standing in before that is no good there: the order showed, a straight cut through a shadow).
bool relativityFieldPropagate(inout vec3 o, inout vec3 d) {
    int n = relativityFieldCount();
    vec3 start = o;
    vec3 piece = o; // where the light's current straight piece starts (relativityMissPiece)
    int left = (1 << n) - 1;
    int passed = 0;
    // (Bounded by the uniform count, not a constant: a constant bound is unrolled, and this is inlined at every call.)
    for (int i = 0; i < n; i += 1) {
        int next = -1;
        float nextAt = 1e30;
        for (int k = 0; k < n; k += 1) {
            if ((left & (1 << k)) == 0) continue;
            float t = dot(relativityFieldCentre(k) - o, d);
            if (t < nextAt) { nextAt = t; next = k; }
        }
        if (next < 0) break;
        vec3 c = relativityFieldCentre(next);
        // Holes coupled to it (near spheres overlapping): marched together, from where the light first enters any of
        // their near spheres to where it has left them all heading away; then each one's exact pass finishes its bend.
        int group = relativityFieldHole(next) ? relativityFieldGroup(next, left) : (1 << next);
        float groupEntry = 1e30;
        if (group != (1 << next)) {
            for (int k = 0; k < n; k += 1) {
                if ((group & (1 << k)) == 0) continue;
                float tk = dot(relativityFieldCentre(k) - o, d);
                float bk = length(o + d * tk - relativityFieldCentre(k));
                float rk = relativityFieldNear(k);
                if (bk < rk) groupEntry = min(groupEntry, max(tk - sqrt(rk * rk - bk * bk), dot(start - o, d)));
            }
        }
        if (groupEntry < 1e29) {
            if (groupEntry > 0.0) relativityFieldWeakly(o, d, groupEntry, left);
            else o += d * groupEntry;
            vec3 from = groupEntry > 0.0 ? o + d * groupEntry : o;
            relativityMissPiece(o, d, dot(piece - o, d), dot(from - o, d));
            left &= ~group;
            vec3 before = d;
            vec3 x = from;
            vec3 v = d;
            if (!relativityFieldMarch(group, x, v)) return false;
            // (Each one's exact pass from where the march left off, nearest first, the light kept where it is.)
            vec3 heading = normalize(v);
            int done = 0;
            for (int j = 0; j < n; j += 1) {
                int pick = -1;
                float closest = 1e30;
                for (int k = 0; k < n; k += 1) {
                    if ((group & (1 << k)) == 0 || (done & (1 << k)) != 0) continue;
                    float r = length(x - relativityFieldCentre(k));
                    if (r < closest) { closest = r; pick = k; }
                }
                if (pick < 0) break;
                done |= 1 << pick;
                vec3 at = x;
                if (!relativityFieldPass(pick, at, heading)) return false;
            }
            o = x;
            vec3 tails = vec3(0.0);
            for (int j = 0; j < 2 * n; j += 1) {
                int k = j / 2;
                if ((passed & (1 << k)) == 0) continue;
                bool old = j - 2 * k == 1;
                vec3 tail = vec3(0.0);
                vec3 unused = vec3(0.0);
                relativityFieldWeak(k, o, o + (old ? before : heading) * RELATIVITY_FAR, tail, unused);
                tails += old ? -tail : tail;
            }
            d = normalize(heading + tails);
            passed |= group;
            piece = o;
            continue;
        }
        float impact = length(o + d * nextAt - c);
        float radius = relativityFieldNear(next);
        float entry = impact < radius ? max(nextAt - sqrt(radius * radius - impact * impact), dot(start - o, d)) : 0.0;
        if (entry > 0.0) relativityFieldWeakly(o, d, entry, left);
        else o += d * entry;
        left &= ~(1 << next);
        vec3 before = d;
        // (The piece in, up to its closest approach.)
        relativityMissPiece(o, d, dot(piece - o, d), dot(c - o, d));
        if (!relativityFieldPass(next, o, d)) return false;
        // Those already passed counted their tails along the old line: from the turn on, the light runs along the new.
        // (Both tails at one call site: each is inlined whole.)
        vec3 tails = vec3(0.0);
        for (int j = 0; j < 2 * n; j += 1) {
            int k = j / 2;
            if ((passed & (1 << k)) == 0) continue;
            bool old = j - 2 * k == 1;
            vec3 tail = vec3(0.0);
            vec3 unused = vec3(0.0);
            relativityFieldWeak(k, o, o + (old ? before : d) * RELATIVITY_FAR, tail, unused);
            tails += old ? -tail : tail;
        }
        d = normalize(d + tails);
        passed |= 1 << next;
        // (The piece out starts at its closest approach.)
        piece = o + d * dot(c - o, d);
    }
    relativityMissPiece(o, d, dot(piece - o, d), RELATIVITY_FAR);
    return true;
}

// The view direction whose light passes through `target`, from `guess` (FieldLens.solve): Gauss-Newton on the miss,
// finite differences across the direction; false if it doesn't get within half a pixel's angle at the target.
float relativitySolveResidual = -1.0; // debug (LensCheck): the last solve's miss, in pixels' angle at the target

// ---- The light table (LightTable: light_table.comp fills it each frame) ----
// A grid of view directions over (a little past) the screen, each one's light marched the whole way through the
// superposed field (every hole's photon orbit, every mass weakly: physics-core's OrbitField), and where it first crosses
// each of n spheres round the camera (radii logarithmic from [6].z to [6].w) and its heading there. A point's image is
// the table inverted: Newton across the grid for the direction whose light reaches the point at its distance, cubic
// (Hermite) between the spheres round it. Exact up to the table's interpolation (physics-core FieldLensTest:
// lightTableImages), a few reads a step. View space.
bool relativityTableOn() { return RelativityLensData[7].w > 0.5; }
vec2 relativityTableSize() { return RelativityLensData[7].xy; }
int relativityTableShells() { return int(RelativityLensData[7].z + 0.5); }
float relativityTableRadius(float k) {
    return RelativityLensData[6].z * exp(log(RelativityLensData[6].w / RelativityLensData[6].z) * k / float(relativityTableShells() - 1));
}

// Light that comes back in (gone round a hole, toward the camera) is kept on its own radii, from where it was farthest
// (sample 0, the peak) inward: sample j at peak (1 - C j²), dense by the turn (where its distance hardly changes along
// a long way round the hole), down to 40% of the peak's distance. Layers 2 shells + 1 + 2j, + 1 its heading.
const float RELATIVITY_TABLE_RETURN_C = 0.6 / 961.0;
float relativityTableReturnRadius(float peak, float j) {
    return peak * (1.0 - RELATIVITY_TABLE_RETURN_C * j * j);
}

// The view direction through table position uv (texel units, centres at half-integers).
vec3 relativityTableDirection(vec2 uv) {
    vec2 t = (2.0 * uv / relativityTableSize() - 1.0) * RelativityLensData[6].xy;
    return normalize(vec3(t, -1.0));
}

// The table position seeing straight along view direction d; false if it's behind or off the table.
bool relativityTableUv(vec3 d, out vec2 uv) {
    uv = vec2(0.0);
    if (d.z >= -1e-6) return false;
    uv = ((d.xy / -d.z) / RelativityLensData[6].xy + 1.0) * 0.5 * relativityTableSize();
    return all(greaterThanEqual(uv, vec2(0.5))) && all(lessThanEqual(uv, relativityTableSize() - 0.5));
}

vec4 relativityTableRead(vec2 uv, int layer) {
    // (Where the block's traced finer, its detail: rays its factor times as close, an apron of them round it. Not the
    // return crossings: the detail holds light's way out only.)
    ivec2 tile = ivec2(floor(uv / float(RELATIVITY_TABLE_TILE)));
    ivec2 info = texelFetch(RelativityLightTiles, clamp(tile, ivec2(0), textureSize(RelativityLightTiles, 0) - 1), 0).xy;
    if (info.y >= 2 && layer <= 2 * relativityTableShells()) {
        vec2 local = (uv - vec2(tile * RELATIVITY_TABLE_TILE)) * float(info.y) + float(RELATIVITY_TABLE_APRON);
        vec2 origin = vec2(float(info.x & 65535), float(info.x >> 16));
        return texture(RelativityLightDetail, vec3((origin + local) / float(RELATIVITY_TABLE_ATLAS), float(layer)));
    }
    return texture(RelativityLightTable, vec3(uv / relativityTableSize(), float(layer)));
}

// Where the light through uv is at distance r from the camera, going out (base 0) or coming back in (base 2 shells + 1:
// the return crossings, light_table.comp); false where the table has none there.
bool relativityTablePointIn(vec2 uv, float r, int base, out vec3 p) {
    p = vec3(0.0);
    float s = log(r / RelativityLensData[6].z) / log(RelativityLensData[6].w / RelativityLensData[6].z) * float(relativityTableShells() - 1);
    if (base > 0) {
        // (Coming back in: on its own radii from its peak, relativityTableReturnRadius.)
        float peak = length(relativityTableRead(uv, base).xyz);
        if (r > peak) return false;
        s = sqrt(max(1.0 - r / max(peak, 1e-6), 0.0) / RELATIVITY_TABLE_RETURN_C);
    }
    int k = int(clamp(floor(s), 0.0, float(relativityTableShells() - 2)));
    vec4 a = relativityTableRead(uv, base + 2 * k);
    vec4 b = relativityTableRead(uv, base + 2 * k + 2);
    // (The far one may be partial, w 0.5: where captured light was last, short of that sphere.)
    if (a.w < 0.999 || b.w < 0.4) return false;
    vec3 ta = normalize(relativityTableRead(uv, base + 2 * k + 1).xyz);
    vec3 tb = normalize(relativityTableRead(uv, base + 2 * k + 3).xyz);
    float span = length(b.xyz - a.xyz);
    // (The parameter whose point is at distance r: from the radii's ratio, then Newton.)
    float t = clamp((r - length(a.xyz)) / max(length(b.xyz) - length(a.xyz), 1e-6), 0.0, 1.0);
    for (int i = 0; i < 2; i += 1) {
        float t2 = t * t;
        float t3 = t2 * t;
        vec3 q = a.xyz * (2.0 * t3 - 3.0 * t2 + 1.0) + ta * ((t3 - 2.0 * t2 + t) * span) + b.xyz * (-2.0 * t3 + 3.0 * t2) + tb * ((t3 - t2) * span);
        vec3 dq = a.xyz * (6.0 * t2 - 6.0 * t) + ta * ((3.0 * t2 - 4.0 * t + 1.0) * span) + b.xyz * (-6.0 * t2 + 6.0 * t) + tb * ((3.0 * t2 - 2.0 * t) * span);
        float slope = dot(q, dq) / max(length(q), 1e-6);
        if (abs(slope) > 1e-9) t = clamp(t - (length(q) - r) / slope, 0.0, 1.0);
    }
    float t2 = t * t;
    float t3 = t2 * t;
    p = a.xyz * (2.0 * t3 - 3.0 * t2 + 1.0) + ta * ((t3 - 2.0 * t2 + t) * span) + b.xyz * (-2.0 * t3 + 3.0 * t2) + tb * ((t3 - t2) * span);
    return true;
}

bool relativityTablePoint(vec2 uv, float r, out vec3 p) { return relativityTablePointIn(uv, r, 0, p); }

// Where the camera sees view-space point p by the table: Newton across it from `guess` (a view direction: the seed
// map's ray through p, relativityTableImage), along light's way out (base 0) or its way back in (base 2 shells + 1);
// false if it doesn't get within half a pixel's angle.
const int RELATIVITY_TABLE_STEPS = 16;
// How near its seed (table texels) an image of another signature is taken for the pass's own (relativityTableImage).
const float RELATIVITY_TABLE_SEAM = 4.0;
vec4 relativityTableWhy = vec4(0.0); // debug (LensCheck): how the last inversion ended (x: 1 off the table, 2 no data, 3 no
                                     // data a step over, 4 degenerate, 5 out of steps, 6 found), y steps, zw uv
bool relativityTableImageFromIn(vec3 p, vec3 guess, int base, out vec3 seen) {
    float r = length(p);
    seen = normalize(guess);
    vec2 uv;
    relativityTableWhy = vec4(1.0, 0.0, 0.0, 0.0);
    if (!relativityTableUv(seen, uv)) return false;
    float tolerance = 0.5 * RelativityLensData[11].x * r;
    int steps = RELATIVITY_TABLE_STEPS + relativityRuntimeZero();
    // (A step that leaves the point further off is halved and tried again, from where it was taken: far from the image
    // the table's map is anything but linear, and full steps wander off.)
    vec2 from = uv;
    vec2 last = vec2(0.0);
    float before = 1e30;
    for (int i = 0; i < steps; i += 1) {
        vec3 q;
        relativityTableWhy = vec4(2.0, float(i), uv);
        bool inside = relativityTablePointIn(uv, r, base, q);
        if (!inside && i == 0) return false;
        vec3 miss = p - q;
        if (inside && length(miss) < tolerance) { relativityTableWhy = vec4(6.0, float(i), uv); seen = relativityTableDirection(uv); return true; }
        if (!inside || length(miss) > before) {
            last *= 0.5;
            uv = from + last;
            continue;
        }
        before = length(miss);
        from = uv;
        vec3 qu;
        vec3 qv;
        relativityTableWhy = vec4(3.0, float(i), uv);
        if (!relativityTablePointIn(uv + vec2(0.25, 0.0), r, base, qu) || !relativityTablePointIn(uv + vec2(0.0, 0.25), r, base, qv)) return false;
        vec3 ju = (qu - q) * 4.0;
        vec3 jv = (qv - q) * 4.0;
        float a = dot(ju, ju);
        float b = dot(ju, jv);
        float c = dot(jv, jv);
        float det = a * c - b * b;
        relativityTableWhy = vec4(4.0, float(i), uv);
        if (abs(det) < 1e-20) return false;
        relativityTableWhy = vec4(5.0, float(i), uv);
        vec2 step = vec2(c * dot(ju, miss) - b * dot(jv, miss), a * dot(jv, miss) - b * dot(ju, miss)) / det;
        // (At most a dozen texels a step: far from the image the table's map is anything but linear.)
        float size = length(step);
        if (size > 12.0) step *= 12.0 / size;
        uv = clamp(uv + step, vec2(0.5), relativityTableSize() - 0.5);
        last = uv - from;
    }
    return false;
}

bool relativityTableImageFrom(vec3 p, vec3 guess, out vec3 seen) { return relativityTableImageFromIn(p, guess, 0, seen); }

// An image's signature (LightTable.signature): bit k set if its light, seen along view direction d, passes hole k on the
// other side from view-space point p, as seen from the camera: (c × d) · (c × p) < 0. 0 the primary image; within one
// signature the map from points to images is continuous (broken only on a hole's camera-hole axis, an asymptote).
uint relativityTableSignature(vec3 d, vec3 p) {
    uint bits = 0u;
    for (int k = 0; k < relativityFieldCount(); k += 1) {
        if (!relativityFieldHole(k)) continue;
        vec3 c = relativityFieldCentre(k);
        if (dot(cross(c, d), cross(c, p)) < 0.0) bits |= 1u << uint(k);
    }
    // (And which side of each wormhole mouth: light either side of a throat reaches a point by different paths.)
    // (The mouths read from the block: relativityMouthCount and relativityMouth come later in this file.)
    for (int i = 0; i < min(int(RelativityLensData[28].z + 0.5), 2); i += 1) {
        int bit = relativityFieldCount() + i;
        if (bit > 7) break;
        vec3 c = RelativityLensData[12 + 2 * i].xyz;
        if (dot(cross(c, d), cross(c, p)) < 0.0) bits |= 1u << uint(bit);
    }
    return bits;
}

// The inverse map's cube (LightTable.CUBE texels a face edge): where direction d falls on face f (0 to 5: axis f / 2, +
// for even f), in texels of that face (beyond 0 to CUBE where d lies off it; false if d isn't in front of the face's
// plane). So points seen by light bent round from beside or behind the camera have seeds too.
const int RELATIVITY_TABLE_CUBE = 128; // LightTable.CUBE
// (No ?: in these: Veil's GLSL processor writes them back without their brackets, and the face comes out 0 or 1.)
bool relativityTableCube(vec3 d, int f, out vec2 cell) {
    int axis = f / 2;
    float along = d[axis];
    if (f % 2 == 1) along = -along;
    cell = vec2(0.0);
    if (along <= 0.05 * length(d)) return false;
    cell = (vec2(d[(axis + 1) % 3], d[(axis + 2) % 3]) / along * 0.5 + 0.5) * float(RELATIVITY_TABLE_CUBE);
    return true;
}
// The face d falls on (its largest component's).
int relativityTableFace(vec3 d) {
    vec3 a = abs(d);
    int axis = 2;
    if (a.x >= a.y && a.x >= a.z) axis = 0;
    else if (a.y >= a.z) axis = 1;
    int face = 2 * axis;
    if (d[axis] < 0.0) face += 1;
    return face;
}

// The light table's slots (one geometry pass each: VertexLens.drawSecondImages); this pass's ([11].z) and its signature.
const int RELATIVITY_TABLE_SLOTS = 4; // LightTable.SLOTS
int relativityTableSlot() { return int(RelativityLensData[11].z + 0.5); }
uint relativityTableSlotSignature(int slot) {
    return texelFetch(RelativityLightSeeds, ivec3(slot, 0, RELATIVITY_TABLE_SLOTS * relativityTableShells()), 0).r;
}

// Where the camera sees view-space point p by the table in this pass's signature: seeded from `hint` (table position)
// if it's given (x > 0: a neighbour's image, nearby), else from that signature's inverse map (the quad of rays covering
// p's straight-line direction at its sphere, or a neighbour's), refined by Newton, kept only if the image found has the
// signature.
bool relativityTableImageInFrom(vec3 p, int slot, vec2 hint, out vec3 seen) {
    seen = normalize(p);
    uint signature = relativityTableSlotSignature(slot);
    if (signature == 0xFFFFFFFFu) return false;
    vec2 seed = hint;
    if (hint.x <= 0.0) {
        int face = relativityTableFace(seen);
        vec2 uv;
        relativityTableCube(seen, face, uv);
        float r = length(p);
        float s = log(r / RelativityLensData[6].z) / log(RelativityLensData[6].w / RelativityLensData[6].z) * float(relativityTableShells() - 1);
        int k = int(clamp(floor(s + 0.5), 0.0, float(relativityTableShells() - 1)));
        ivec2 cell = ivec2(uv);
        uint best = 0xFFFFFFFFu;
        for (int n = 0; n < 9; n += 1) {
            ivec2 at = clamp(cell + ivec2(n % 3 - 1, n / 3 - 1), ivec2(0), ivec2(RELATIVITY_TABLE_CUBE - 1));
            best = min(best, texelFetch(RelativityLightSeeds, ivec3(at.x + face * RELATIVITY_TABLE_CUBE, at.y, slot * relativityTableShells() + k), 0).r);
        }
        relativityTableWhy = vec4(7.0, float(face), uv);
        if (best == 0xFFFFFFFFu) {
            // (No seed there (the map's gaps: by folds, where light is magnified past its quads' reach): from the
            // point's straight-line direction instead, where that's on the table; Newton walks from it.)
            vec2 straight;
            if (!relativityTableUv(normalize(p), straight)) return false;
            seed = straight;
        } else {
            int index = int(best & 0xFFFFFu);
            int width = int(relativityTableSize().x);
            seed = vec2(float(index % width), float(index / width)) + 1.0;
        }
    }
    if (!relativityTableImageFrom(p, relativityTableDirection(seed), seen)) return false;
    // An image of another signature close by the seed is this one across a false seam (light passing close to another
    // hole's axis: that hole's bit is noise there), kept, or the triangles across the seam are drawn in no pass. Far off,
    // it's another image (that pass draws it).
    // (Not for the primary draw, slot 0: whatever image its search lands on is one of the point, and refused it leaves a
    // hole where neighbouring vertices fall in different slots (by the far side of a second hole).)
    if (slot > 0 && relativityTableSignature(seen, p) != signature && length(relativityTableWhy.zw - seed) > RELATIVITY_TABLE_SEAM) {
        relativityTableWhy = vec4(8.0, float(relativityTableSignature(seen, p)), seed);
        return false;
    }
    return true;
}

bool relativityTableImageIn(vec3 p, int slot, out vec3 seen) { return relativityTableImageInFrom(p, slot, vec2(0.0), seen); }

// The image of view-space point p in this pass's slot (relativityTableImageIn).
bool relativityTableImage(vec3 p, out vec3 seen) { return relativityTableImageIn(p, relativityTableSlot(), seen); }

// Where the light seen along view direction d ends heading, by the table: false if d is off it, or by a shadow's edge
// (the texels round it disagree on capture: there the table's steps would show, so the light is followed per pixel
// instead); captured if a source took it.
bool relativityTableEscape(vec3 d, out vec3 escape, out bool captured) {
    escape = d;
    captured = false;
    vec2 uv;
    if (!relativityTableUv(d, uv)) return false;
    vec4 e = relativityTableRead(uv, 2 * relativityTableShells());
    if (e.w > 0.001 && e.w < 0.999) return false;
    captured = e.w < 0.5;
    escape = normalize(e.xyz);
    return true;
}

// ---- Tubes (physics-core's TubeModule, which this mirrors): a field uniform inside a tube of thin walls round a
// polyline (a Krasnikov tube's tipped light cones, a warp tube's push) ----
// Light runs straight but at the walls and the joints between segments, where it keeps its energy at infinity and its
// momentum along the wall and solves for the part across: refracted, or reflected, or if neither captured (a horizon).
// Inside, its direction is the one the inside's observers see. Followed the way the camera sees light, arriving: time
// reversal turns a tube's push round, so VertexLens uploads each spine reversed and these follow light forward.
// [45] x: how many tubes, y how many spine points in all, z the walk's most events, w the aim's most steps; [46 + 3j]:
// tube j's radius ([122].y: the aim's most traces); [47 + 3j]: its inside's g^tt, g^ts, g^ss and its observers' alpha; [48 + 3j]: their beta, gamma
// (TubeModule.Interior); [58 + i]: spine point i (view space) and its tube. VertexLens.uploadTubes.

int relativityTubeCount() { return int(RelativityLensData[45].x + 0.5); }

// Warp bubbles (physics-core's BubbleModule, which these mirror): the same walk, the same crossings, an ellipsoidal wall
// round a uniform warp push, frozen where it is. [122] x: how many; [123 + 7e]: bubble e's centre (view space); [124 +
// 7e ..]: its three semi-axes ([122].y: the walls' aim's most traces) (unit, then length); [127 + 7e]: its inside's g^tt, g^ts, g^ss, alpha; [128 + 7e]: beta,
// gamma; [129 + 7e]: its push's direction (reversed, as the tubes' spines: light followed arriving). VertexLens.uploadBubbles.
// Bubble e is region RELATIVITY_BUBBLE_REGION + e.

int relativityBubbleCount() { return int(RelativityLensData[122].x + 0.5); }

// The walks over segments go a run of RELATIVITY_TUBE_CLUSTER at a time, skipping runs whose ball (VertexLens's
// [151..158]) the line or point misses: a long tube's segments are mostly far from any one line.

// Region g's inside (outside: flat): g^tt, g^ts, g^ss and alpha; beta and gamma; its direction t.
// A tube whose tilt changes along it (a Krasnikov tube easing back to flat: VertexLens, its y): each point's tilt rides
// in its w after the tube's index (RELATIVITY_TUBE_TILT_SCALE of it); a segment is the Krasnikov interior of its ends'
// mean (TubeModule.Interior.Krasnikov).

// Whether the field lens places the geometry: any source at all (a lone hole as any other, a tube, a bubble).
bool relativityFieldComposed() { return relativityFieldCount() > 0 || relativityTubeCount() > 0 || relativityBubbleCount() > 0 || relativityPortalCount() > 0; }

// Whether the light's exact closed form places the geometry rather than the light table: one source in all, a hole that
// doesn't spin or a mass (relativityFieldImage). Anything else, the table (marched through every source's field).
bool relativityClosedForm() {
    return relativityFieldCount() == 1 && relativityTubeCount() == 0 && relativityBubbleCount() == 0 && relativityPortalCount() == 0 && !relativityFieldSpinning();
}

// Where the light leaving the camera along d ends (FieldLens.sky): false if it's captured. Tubes first: they're round the
// camera, or near it (nothing farther lenses them).
// With where its last straight leg sets off from (o: the camera's if nothing bent it): no nearer than where it passes
// closest to each source (a hole's leg is the line it leaves on, from where that meets the line it came in on: for light
// bent far round, a point it never came near).
bool relativityFieldLeg(vec3 d, out vec3 o, out vec3 escape) {
    o = vec3(0.0);
    escape = d;
    if (!relativityFieldPropagate(o, escape)) return false;
    float past = 0.0;
    for (int k = 0; k < relativityFieldCount(); k += 1) past = max(past, dot(relativityFieldCentre(k) - o, escape));
    o += escape * past;
    return true;
}

// ---- Wormhole mouths (VertexLens's [12..15]: [12 + 2i] centre (view space) and throat b, [13 + 2i] its twin's centre
// and its redshift mu). The same metric and portal as lens_fields/wormhole.glsl, for the post pass's pixels. ----
int relativityMouthCount() { return min(relativityPortalCount(), 2); }
vec4 relativityMouth(int i) { return RelativityLensData[12 + 2 * i]; }
vec4 relativityMouthTwin(int i) { return RelativityLensData[13 + 2 * i]; }

// How far out of a throat (of it) light goes through, and comes out of the twin's (lens_fields/wormhole.glsl's).
const float RELATIVITY_PORTAL_IN = 1.05;
const float RELATIVITY_PORTAL_OUT = 1.08;

// The mouths' share of light's velocity (dH/dp) and force (-dH/dx) for momentum p at x (wormhole.glsl's fieldVelocity,
// fieldForce).
vec3 relativityMouthVelocity(vec3 x, vec3 p) {
    vec3 v = p;
    for (int i = 0; i < relativityMouthCount(); i += 1) {
        vec4 m = relativityMouth(i);
        vec3 d = x - m.xyz;
        float r2 = max(dot(d, d), 1e-12);
        v -= m.w * m.w * dot(d, p) * d / (r2 * r2);
    }
    return v;
}

vec3 relativityMouthForce(vec3 x, vec3 p) {
    vec3 f = vec3(0.0);
    for (int i = 0; i < relativityMouthCount(); i += 1) {
        vec4 m = relativityMouth(i);
        float mu = relativityMouthTwin(i).w;
        vec3 d = x - m.xyz;
        float r2 = max(dot(d, d), 1e-12);
        float r = sqrt(r2);
        float b2 = m.w * m.w;
        float dp = dot(d, p);
        f += -mu * exp(2.0 * mu / r) * d / (r2 * r) + b2 * dp * p / (r2 * r2) - 2.0 * b2 * dp * dp * d / (r2 * r2 * r2);
    }
    return f;
}

// Whether the light seen along view direction d goes through a wormhole's throat: then where it comes out of the twin
// (at) and which way (exit), the mouth's own metric (and the holes' pull) followed from the camera, as far as the mouths'
// near spheres; false if it misses every throat (or a hole takes it). Only light passing near a mouth is followed.
bool relativityThroughMouth(vec3 d, out vec3 at, out vec3 exit) {
    at = vec3(0.0);
    exit = d;
    if (relativityMouthCount() == 0) return false;
    bool near = false;
    float reach = 0.0;
    for (int i = 0; i < relativityMouthCount(); i += 1) {
        vec4 m = relativityMouth(i);
        float along = max(dot(m.xyz, d), 0.0);
        if (length(m.xyz - d * along) < 4.0 * m.w) near = true;
        reach = max(reach, length(m.xyz) + 8.0 * m.w);
    }
    if (!near) return false;
    vec3 x = vec3(0.0);
    vec3 p = d;
    int holes = 0;
    for (int k = 0; k < relativityFieldCount(); k += 1) {
        if (relativityFieldHole(k)) holes |= 1 << k;
    }
    for (int i = 0; i < 400; i += 1) {
        float nearest = 1e30;
        for (int k = 0; k < relativityMouthCount(); k += 1) {
            vec4 m = relativityMouth(k);
            vec3 rel = x - m.xyz;
            float r = length(rel);
            // (All light within the margin: what's there is the mouth's portal's view. Not followed round the throat however
            // often it would circle it, as the light table follows light just outside it once, for the second images.)
            if (r <= RELATIVITY_PORTAL_IN * m.w && dot(rel, p) < 0.0) {
                // (Out of the twin's opposite side, going on the same way: Wormholes.pass.)
                vec3 n = rel / max(r, 1e-9);
                at = relativityMouthTwin(k).xyz - n * (RELATIVITY_PORTAL_OUT * m.w);
                exit = normalize(relativityMouthVelocity(at, p));
                return true;
            }
            nearest = min(nearest, r - RELATIVITY_PORTAL_IN * m.w);
        }
        if (length(x) > reach) return false;
        float h = max(0.2 * nearest, 0.01);
        // (Midpoint step on x and p: the mouths' metric, and the holes' acceleration at the velocity.)
        vec3 v = relativityMouthVelocity(x, p);
        vec3 f = relativityMouthForce(x, p);
        if (holes != 0) f += relativityOrbitField(holes, x, v);
        float dl = h / max(length(v), 1e-6);
        vec3 xm = x + v * (0.5 * dl);
        vec3 pm = p + f * (0.5 * dl);
        vec3 vm = relativityMouthVelocity(xm, pm);
        vec3 fm = relativityMouthForce(xm, pm);
        if (holes != 0) fm += relativityOrbitField(holes, xm, vm);
        x += vm * dl;
        p += fm * dl;
    }
    return false;
}


// How close (in r_s) a pixel's straight line of sight passes a hole for its light to be marched (relativityEscapes):
// none farther out is captured (a Kerr shadow's widest edge, retrograde at the most spin, is 3.4 r_s).
const float RELATIVITY_CAPTURE_MARCH = 4.0;

// Whether the light seen along view direction d escapes (where to: escape), as a pixel decides it: whether it's captured
// from its own light, never the light table (a table texel spans many pixels: an edge drawn from it follows the table's
// grid). One source in all by its closed form (relativityFieldLeg, exact). Else light passing close to a hole
// (RELATIVITY_CAPTURE_MARCH) marched through the holes' field (relativityFieldMarch: exact, Kerr with spin), the rest
// by the sources' closed forms; and where tubes or bubbles bend it too (their fields aren't marched here), the sky it
// escapes to as the light table has it (only where it escapes: never whether).
// Where the light seen along view direction d escapes to past the wormhole mouths it passes (their metric, and the holes'
// pull, followed from the camera): only for light passing within a few throats of one (else d itself); false if it goes
// into a throat (the mouth's portal shows what's there).
bool relativityMouthEscape(vec3 d, out vec3 escape) {
    escape = d;
    bool near = false;
    float reach = 0.0;
    for (int i = 0; i < relativityMouthCount(); i += 1) {
        vec4 m = relativityMouth(i);
        float along = max(dot(m.xyz, d), 0.0);
        if (length(m.xyz - d * along) < 8.0 * m.w) near = true;
        reach = max(reach, length(m.xyz) + 16.0 * m.w);
    }
    if (!near) return true;
    vec3 x = vec3(0.0);
    vec3 p = d;
    int holes = 0;
    for (int k = 0; k < relativityFieldCount(); k += 1) {
        if (relativityFieldHole(k)) holes |= 1 << k;
    }
    for (int i = 0; i < 600; i += 1) {
        float nearest = 1e30;
        for (int k = 0; k < relativityMouthCount(); k += 1) {
            vec4 m = relativityMouth(k);
            vec3 rel = x - m.xyz;
            float r = length(rel);
            if (r <= RELATIVITY_PORTAL_IN * m.w && dot(rel, p) < 0.0) return false;
            nearest = min(nearest, r - RELATIVITY_PORTAL_IN * m.w);
        }
        if (length(x) > reach) break;
        float h = max(0.2 * nearest, 0.01);
        vec3 v = relativityMouthVelocity(x, p);
        vec3 f = relativityMouthForce(x, p);
        if (holes != 0) f += relativityOrbitField(holes, x, v);
        float dl = h / max(length(v), 1e-6);
        vec3 xm = x + v * (0.5 * dl);
        vec3 pm = p + f * (0.5 * dl);
        vec3 vm = relativityMouthVelocity(xm, pm);
        vec3 fm = relativityMouthForce(xm, pm);
        if (holes != 0) fm += relativityOrbitField(holes, xm, vm);
        x += vm * dl;
        p += fm * dl;
    }
    escape = normalize(relativityMouthVelocity(x, p));
    return true;
}

bool relativityEscapes(vec3 d, out vec3 escape) {
    escape = d;
    if (relativityClosedForm()) {
        vec3 from = vec3(0.0);
        return relativityFieldLeg(d, from, escape);
    }
    int group = 0;
    bool close = false;
    for (int k = 0; k < relativityFieldCount(); k += 1) {
        if (!relativityFieldHole(k)) continue;
        group |= 1 << k;
        vec3 c = relativityFieldCentre(k);
        float along = max(dot(c, d), 0.0);
        if (length(c - d * along) < RELATIVITY_CAPTURE_MARCH * relativityFieldParams(k).x) close = true;
    }
    if (close) {
        vec3 x = vec3(0.0);
        vec3 v = d;
        if (!relativityFieldMarch(group, x, v)) return false;
        // (A step gone wrong by the ring singularity: not a number, taken as captured.)
        if (any(isnan(v)) || any(isnan(x))) return false;
        escape = normalize(v);
    } else {
        vec3 from = vec3(0.0);
        if (!relativityFieldLeg(d, from, escape)) return false;
    }
    // (Past wormhole mouths, each pixel's own light, as near holes: the table's texels, laid round the lens's centre, would
    // band the sky in rings.)
    if (relativityMouthCount() > 0) {
        vec3 past;
        // (Into a throat: not a shadow, the portal's view; the post pass leaves those pixels to it, relativityThroughMouth.)
        if (relativityMouthEscape(d, past) && !close) escape = past;
    }
    if (relativityTubeCount() > 0 || relativityBubbleCount() > 0) {
        vec3 tabled;
        bool captured;
        if (relativityTableOn() && relativityTableEscape(d, tabled, captured) && !captured) escape = tabled;
    }
    return true;
}

bool relativityFieldSky(vec3 d, out vec3 escape) {
    vec3 o;
    return relativityFieldLeg(d, o, escape);
}

// Images this far into a hole's shadow (a fraction of its angular radius) are hidden: a little short of its edge, where
// the camera's directions (coordinate tangents) and the critical angle's (a static observer's) differ.
const float RELATIVITY_SHADOW_MARGIN = 0.97;

// How far either side of the flip in the chain's order (a fraction of the two sources' distance apart, along the line
// of sight) its two orders are blended.
const float RELATIVITY_FIELD_BLEND = 0.3;

// Where the camera sees `target` (FieldLens.image): its primary image or, with `secondary`, its secondary one; false
// if a hole hides it. Each source's own exact image, chained back toward the camera: the source the light meets last
// (farthest along the line of sight) images the target, the point as that makes it appear (at the same distance)
// is imaged by the next source back, and so on. Nothing solved: a lookup per source. (Exact for one source; for
// several as close as solving the composition, or closer: FieldLensTest.) The secondary image is the target's own
// nearest hole's; the rest image it as a primary. A mass, which doesn't aim, moves it the other way as far as it
// moves the light there.
bool relativityFieldImage(vec3 target, bool secondary, bool tubes, out vec3 seen) {
    int n = relativityFieldCount();
    int terminal = -1;
    float best = 1e30;
    for (int k = 0; k < n; k += 1) {
        float x = length(target - relativityFieldCentre(k)) / relativityFieldScale(k);
        if (x < best) { best = x; terminal = k; }
    }
    if (secondary && (terminal < 0 || !relativityFieldHole(terminal))) return false;
    float distance = length(target);
    vec3 line = target / distance;
    // The order the chain takes the sources in flips where two of them are equally far along the line of sight (a
    // plane through the camera, between two holes it stands between): images jumped there, a seam. So near the
    // flip the chain is taken both ways (that pair swapped the second time) and the two blended, evenly at the flip.
    int pairA = -1;
    int pairB = -1;
    float pairGap = 1e30;
    for (int a = 0; a < n; a += 1) {
        for (int b = a + 1; b < n; b += 1) {
            float gap = abs(dot(relativityFieldCentre(a) - relativityFieldCentre(b), line));
            if (gap < pairGap) { pairGap = gap; pairA = a; pairB = b; }
        }
    }
    float width = pairA >= 0 ? RELATIVITY_FIELD_BLEND * length(relativityFieldCentre(pairA) - relativityFieldCentre(pairB)) : 0.0;
    float keep = pairA >= 0 ? 0.5 + 0.5 * smoothstep(0.0, width, pairGap) : 1.0;
    int passes = keep < 0.999 ? 2 : 1;
    vec3 blended = vec3(0.0);
    float weights = 0.0;
    for (int pass = 0; pass < passes; pass += 1) {
        vec3 point = target;
        vec3 chained = line;
        bool found = true;
        int done = 0;
        for (int i = 0; i < n && found; i += 1) {
            int next = -1;
            float farthest = -1e30;
            for (int k = 0; k < n; k += 1) {
                if ((done & (1 << k)) != 0) continue;
                // (The second pass swaps the pair's places in the order.)
                int key = pass == 1 && k == pairA ? pairB : pass == 1 && k == pairB ? pairA : k;
                float along = dot(relativityFieldCentre(key), line);
                if (along > farthest) { farthest = along; next = k; }
            }
            done |= 1 << next;
            if (relativityFieldHole(next)) {
                vec3 aimed;
                found = relativityHoleAim(vec3(0.0), relativityFieldCentre(next), relativityFieldParams(next).x, point, secondary && next == terminal, aimed);
                chained = aimed;
            } else {
                vec3 turn = vec3(0.0);
                vec3 move = vec3(0.0);
                relativityFieldWeak(next, vec3(0.0), point, turn, move);
                chained = normalize(chained - move / distance);
            }
            point = chained * distance;
        }
        float weight = pass == 0 ? keep : 1.0 - keep;
        if (found) {
            blended += chained * weight;
            weights += weight;
        }
    }
    // (One way hidden, the other found: that one, not a hole at the flip.)
    if (weights <= 0.0) return false;
    seen = normalize(blended);
    // Where the chain's sources couple too strongly for it (light round two holes in turn), its answer can be light
    // that really falls in: never seen inside a hole's shadow (from the camera, the critical angle round it; past 90
    // degrees inside its photon sphere), unless nearer than the hole (in front of it). (Not where the light passes the
    // target, checked forward: by an Einstein ring the map stretches without bound, and that hid the floor behind a hole
    // seen head-on.)
    for (int k = 0; k < n; k += 1) {
        if (!relativityFieldHole(k)) continue;
        vec3 c = relativityFieldCentre(k);
        float rc = length(c);
        float u0 = relativityFieldParams(k).x / rc;
        if (u0 >= 1.0 || distance <= rc) continue;
        float critical = asin(min(2.59807621 * u0 * sqrt(1.0 - u0), 1.0));
        float shadow = u0 > 2.0 / 3.0 ? 3.14159265 - critical : critical;
        if (acos(clamp(dot(seen, c / rc), -1.0, 1.0)) < RELATIVITY_SHADOW_MARGIN * shadow) return false;
    }
    return true;
}

int relativityFarImage(vec3 p, out vec3 seen) {
    bool nearAxis = false;
    int image = relativitySchwarzschildImage(p, seen, nearAxis);
    if (relativitySecond()) return image == 2 || nearAxis ? -1 : image;
    if (image == 2) return 2;
    if (nearAxis) return -1;
    return image;
}

// Works in view space (camera at the origin): the projection alone recovers that from the clip position, whatever
// space the draw's own vertices and model-view matrix use (chunk-relative, world, posed).
// The bend itself, whether or not the level is being drawn with lensing on (the post pass uses it after).
// Whether points are placed by the light table rather than a lone source's own exact image (relativityBend): several
// sources, or any walls.
bool relativityTabled() {
    // (Debug, [8].x bit 128: the chain for several sources too.)
    // (A spinning hole's light isn't the non-spinning closed form's: by the table, lone or not.)
    return relativityTableOn() && !relativityClosedForm() && mod(RelativityLensData[8].x, 256.0) < 127.5;
}

vec4 relativityBend(vec4 clip, mat4 proj) {
    if (RelativityLensData[0].w <= 0.0) return clip;
    vec4 view = inverse(proj) * clip;
    vec3 p = view.xyz / view.w;
    if (RelativityLensData[1].y > 0.5) return proj * vec4(p, 1.0);
    float d = length(p);
    vec3 hole = RelativityLensData[0].xyz;
    // Composed along the light (the field lens), primary and secondary images alike: every source's a field (a lone hole
    // too). (Called from here alone, each call inlined whole: so the chain once, below.)
    vec3 seen;
    bool longWay = relativitySecond();
    bool found = false;
    // A lone source by its own exact image (relativityFieldImage: a hole's by its image tables, a mass's weak bend). Several,
    // or any walls (tubes, bubbles), by the light table: it marches light through their superposed field, where the
    // chain of single sources is a thin-lens approximation whose order matters (sources at about the same depth, light
    // wrapping round two at once: wrong). The chain still the long way round (the table holds light's first crossings
    // outward from the camera; the light that comes back round a hole, the player's own image, passes it again, inward).
    bool table = relativityTabled() && !longWay;
    if (!table) {
        found = relativityFieldImage(p, longWay, true, seen);
    } else {
        // (The light marched through every source's field together, walls and all: its image as the table has it.)
        found = relativityTableImage(p, seen);
    }
    if (!found) {
        vec4 hidden = proj * vec4(normalize(hole) * d, 1.0);
        hidden.z = RELATIVITY_BEYOND * abs(hidden.w);
        return hidden;
    }
    // (A secondary image behind the primaries along the same ray: its light went the long way round.)
    // (Not a ?: inside the constructor: Veil's GLSL processor writes that one back wrong.)
    float depth = d;
    if (longWay) depth += 4.0 * RelativityLensData[0].w;
    return proj * vec4(seen * depth, 1.0);
}

// The lens for a shader pack's level programs (VertexLens's pack path, which calls it from its generated main): the
// level's projection, as uploaded.
vec4 relativityLensLevel(vec4 clip) {
    if (RelativityLensData[1].x < 0.5) return clip;
    return relativityBend(clip, mat4(RelativityLensData[2], RelativityLensData[3], RelativityLensData[4], RelativityLensData[5]));
}

// The lens for draws that may not use the level's projection (vanilla, Sodium, Flywheel: the hand, GUI items...).
vec4 relativityLens(vec4 clip, mat4 proj) {
    if (RelativityLensData[1].x < 0.5 || !relativityLevelProjection(proj)) return clip;
    return relativityBend(clip, proj);
}

// ---- The pixel check (world fragment shaders) ----
// A triangle is drawn with straight edges between its bent corners, but near the Einstein ring a block's image is a long
// arc: a triangle there is stretched across the sky though each corner is right. So each pixel checks itself: the point
// it shows (its corners' unbent positions, interpolated) must appear where it's drawn (the bent ones, interpolated), to
// within RELATIVITY_PIXEL_SLACK pixels; if not, or if that point has no image, it's discarded, and what's truly there
// shows through (the geometry behind, or the post pass). Close to the camera the corners are placed directly (the near
// march) and the check is skipped: too costly per pixel, and not needed there.
const float RELATIVITY_PIXEL_SLACK = 6.0;
const float RELATIVITY_POLAR_REACH = 0.75; // QuadSubdivision.POLAR_REACH
const float RELATIVITY_POLAR_EINSTEIN = 0.15; // QuadSubdivision.POLAR_EINSTEIN
// How far round the axis (blocks) faces by p are split polar (QuadSubdivision.polarReach): at least
// RELATIVITY_POLAR_REACH, more with the Einstein radius at p's distance along the axis.
float relativityPolarReach(vec3 p) {
    vec3 hole = RelativityLensData[0].xyz;
    float rc = length(hole);
    float d = abs(dot(p - hole, normalize(hole)));
    return max(RELATIVITY_POLAR_REACH, RELATIVITY_POLAR_EINSTEIN * sqrt(2.0 * RelativityLensData[0].w * d * rc / (rc + d)));
}
const float RELATIVITY_AXIS_SLACK = 40.0;

// Whether the lens bends draws made with projection proj (the level's, with lensing on): those carry the check.
bool relativityLensed(mat4 proj) {
    return RelativityLensData[0].w > 0.0 && RelativityLensData[1].x > 0.5 && RelativityLensData[1].y < 0.5 && relativityLevelProjection(proj);
}

// How far the light seen where a pixel's drawn may pass from the point it shows, through tubes: this much of its distance
// and these many blocks (loose: where a tube squeezes the view a tiny turn is a long way at the point).

// For the pixel showing view-space point unbent, drawn at view-space bent: whether it's in the wrong place.
// Whether a pixel of the light table's other signatures' passes shows a face from behind: the light seen where it's
// drawn arrives at the face (heading, from the table at the point's distance) on the side away from its outward
// normal (view space). Those passes draw without culling (their images' orientations differ, some mirrored), so this
// stands in: else the back of the world's floor, unlit, shows through as black.
bool relativityTableBackFacing(vec3 unbent, vec3 bent, vec3 normal, bool always) {
    if (!relativityFieldComposed() || !relativityTableOn() || !(relativitySecond() || always)) return false;
    vec2 uv;
    if (!relativityTableUv(normalize(bent), uv)) return false;
    float s = log(length(unbent) / RelativityLensData[6].z) / log(RelativityLensData[6].w / RelativityLensData[6].z) * float(relativityTableShells() - 1);
    int k = int(clamp(floor(s), 0.0, float(relativityTableShells() - 2)));
    vec3 heading = mix(relativityTableRead(uv, 2 * k + 1).xyz, relativityTableRead(uv, 2 * k + 3).xyz, clamp(s - float(k), 0.0, 1.0));
    return dot(normal, heading) > 0.0;
}

bool relativityPixelWrong(vec3 unbent, vec3 bent) {
    // Composed: by the light table, forward (one read): the light seen where the pixel's drawn, at the point's distance,
    // must be by the point (inside the Einstein rings too: whichever way round the light went); else the pixel's own
    // image (a lookup per source) against where it's drawn.
    if (relativityFieldComposed() && relativityTableOn()) {
        vec2 uv;
        vec3 at;
        if (!relativityTableUv(normalize(bent), uv) || !relativityTablePoint(uv, length(unbent), at)) return true;
        return length(at - unbent) > RELATIVITY_PIXEL_SLACK * RelativityLensData[11].x * length(unbent);
    }
    if (relativityFieldComposed()) {
        vec3 own;
        if (!relativityFieldImage(unbent, relativitySecond(), false, own)) return true;
        return acos(clamp(dot(own, normalize(bent)), -1.0, 1.0)) > RELATIVITY_PIXEL_SLACK * RelativityLensData[11].x;
    }
    if (mod(RelativityLensData[11].y, 2.0) > 0.5) return false;
    float d = length(unbent);
    vec3 hole = RelativityLensData[0].xyz;
    // (Close to the camera the primary images are placed by the near march, not checked; the secondary ones always are:
    // the player's own body, round the camera, is all triangles across the ring.)
    if (d < RELATIVITY_NEAR_BLEND * length(hole) && !relativitySecond()) return false;
    // By the axis behind the hole the image moves round the Einstein ring far faster than the point does,
    // and a pixel's own image is touchy: checked as closely as elsewhere it threw away a ring of what's there (the faces
    // there are split round the axis, QuadSubdivision.POLAR_REACH, so their edges follow the ring anyway). Checked
    // loosely, which still catches a face straddling the axis (with the camera moving, before the split catches up):
    // drawn straight across the ring, off by hundreds of pixels. (With the capture filling the ring, an asymptote of the
    // lens, from the light itself, as closely as elsewhere.)
    float slack = !relativitySecond() && !relativityCaptureFills() && relativityByAxis(unbent, relativityPolarReach(unbent)) ? RELATIVITY_AXIS_SLACK : RELATIVITY_PIXEL_SLACK;
    vec3 seen;
    int image = relativityFarImage(unbent, seen);
    if (image == 2) return false;
    if (image < 0) return true;
    float angle = acos(clamp(dot(seen, normalize(bent)), -1.0, 1.0));
    return angle > slack * RelativityLensData[11].x;
}

