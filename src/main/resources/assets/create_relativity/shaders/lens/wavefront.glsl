// The wavefront (LensWavefront): the lens's light. Light from the camera on a cube of launch directions (a quadtree per
// face), every ray marched exactly (march.glsl, with its Jacobi fields by the launch) and kept where it crosses the
// spheres round the camera (WAVE_SPHERES, log-spaced from WAVE_NEAR to the reach; camera at the origin, the world's
// axes), going out or coming back in: each crossing's direction on its sphere, its derivatives by the launch, which
// sphere, which way, the light's image order there and its ordinal (the how-manyeth crossing of that sphere that way at
// that order). A cell (face, a, b at WAVE_UNIT, size) splits in four while its centre or edge-midpoint rays' crossings
// miss its corners' cubic Hermite prediction (wavefront_judge.comp). Shared by wavefront_*.comp; prepended by
// LensWavefront after the version and its constants (WAVE_UNIT, WAVE_HASH, WAVE_RAYS, WAVE_CELLS, WAVE_CROSSINGS,
// WAVE_SPHERES, WAVE_NEAR).

// Counters: rays allocated, rays this wave traces, cells the next wave holds, leaves, leaves still over the tolerance at
// the deepest level, allocations refused (the pool full), this wave's cells.
layout(std430, binding = 8) buffer WaveCounters {
    uint waveRayCount;
    uint waveTraceCount;
    uint waveNextCount;
    uint waveLeafCount;
    uint waveUnresolved;
    uint waveOverflow;
    uint waveCellCount;
    uint wavePad; // (debug: the longest march this wave, steps)
};
// Each ray's head: its launch key, crossings kept, its end (bit 0: captured; the high 16 bits its strength, how fast its
// crossings' directions move as the camera does, radians per block, a half float), how far round a source it wound.
layout(std430, binding = 9) buffer WaveHeads { uvec4 waveHeads[]; };
// Its crossings, WAVE_CROSS_STRIDE words each (ray s's n-th at WAVE_CROSS_STRIDE (s WAVE_CROSSINGS + n)): its direction
// (octahedral, 2 floats), its derivatives by the launch's a and b in its direction's tangent basis (radians per unit of
// a: 2 half floats each), what it is (waveCrossingMeta), the light's heading there (octahedral, 2 snorm16), and the
// light's place there's derivatives by the camera's place (blocks per block, less the camera's own: its 3 x 3 as 9 half
// floats in 5 words).
layout(std430, binding = 10) buffer WaveCrossings { uint waveCrossings[]; };
// Launch key -> ray slot, and leaf key -> leaf: open addressing (x the key, WAVE_EMPTY if none; y the value).
layout(std430, binding = 11) buffer WaveHash { uvec2 waveHash[]; };
// This wave's cells, the next's, the leaves: (face, a, b, size) each.
layout(std430, binding = 12) buffer WaveCells { uvec4 waveCells[]; };
layout(std430, binding = 13) buffer WaveNext { uvec4 waveNext[]; };
layout(std430, binding = 14) buffer WaveLeaves { uvec4 waveLeaves[]; };
// The rays this wave traces (their slots).
layout(std430, binding = 15) buffer WaveTrace { uint waveTrace[]; };

uniform float WaveReach; // blocks: the last sphere's radius

const uint WAVE_EMPTY = 0xFFFFFFFFu;
const int WAVE_CROSS_STRIDE = 11;

// Blocks (world axes): where the camera is now against the build's anchor; every crossing read is moved by its
// derivatives by the camera's place from where its ray was marched (the anchor, or a re-march's camera) to there, so a
// build serves the camera as it moves. 0 while building.
uniform vec3 WaveCameraShift;

// Where ray slot was marched from (from the anchor): kept in its last crossing's place.
vec3 waveRayOrigin(uint slot) {
    int at = WAVE_CROSS_STRIDE * (int(slot) * WAVE_CROSSINGS + WAVE_CROSSINGS - 1);
    return vec3(uintBitsToFloat(waveCrossings[at]), uintBitsToFloat(waveCrossings[at + 1]), uintBitsToFloat(waveCrossings[at + 2]));
}

// A launch point's key: face, a, b (at WAVE_UNIT; a and b up to WAVE_UNIT itself, 13 bits each).
uint waveKey(uint face, uint a, uint b) {
    return (face << 26u) | (a << 13u) | b;
}

// A leaf's key (top bit set: never a launch point's): its level, face, and corner in units of its size.
uint waveLeafKey(uint face, uint level, uvec2 at) {
    return 0x80000000u | (level << 27u) | (face << 24u) | (at.x << 12u) | at.y;
}

uint waveHashOf(uint key) {
    uint h = key * 2654435761u;
    h ^= h >> 15u;
    return h & uint(WAVE_HASH - 1);
}

// The value under [key], WAVE_EMPTY if none.
uint waveFind(uint key) {
    uint h = waveHashOf(key);
    for (int probe = 0; probe < WAVE_HASH; probe += 1) {
        uint k = waveHash[h].x;
        if (k == key) return waveHash[h].y;
        if (k == WAVE_EMPTY) return WAVE_EMPTY;
        h = (h + 1u) & uint(WAVE_HASH - 1);
    }
    return WAVE_EMPTY;
}

// The launch direction on face [face] at face coordinates (a, b) in [0, 1].
vec3 waveDirection(uint face, vec2 ab) {
    int axis = int(face) / 2;
    vec3 d = vec3(0.0);
    float sign = 1.0;
    if (int(face) % 2 == 1) sign = -1.0;
    vec2 l = 2.0 * ab - 1.0;
    if (axis == 0) d = vec3(sign, l.x, l.y);
    else if (axis == 1) d = vec3(l.y, sign, l.x);
    else d = vec3(l.x, l.y, sign);
    return normalize(d);
}

// Direction x's face, its face coordinates (in [0, 1]), and its depth along the face's axis (waveDirection's inverse).
int waveFaceOf(vec3 x, out vec2 ab, out float along) {
    vec3 a = abs(x);
    int axis = 2;
    if (a.x >= a.y && a.x >= a.z) axis = 0;
    else if (a.y >= a.z) axis = 1;
    int face = 2 * axis;
    if (x[axis] < 0.0) face += 1;
    vec2 l;
    if (axis == 0) l = vec2(x.y, x.z);
    else if (axis == 1) l = vec2(x.z, x.x);
    else l = vec2(x.x, x.y);
    along = max(a[axis], 1e-12);
    ab = (l / along + 1.0) * 0.5;
    return face;
}

// Sphere k's radius (k may be fractional), and distance r's place among them.
float waveSphereRadius(float k) {
    return WAVE_NEAR * exp(log(WaveReach / WAVE_NEAR) * k / float(WAVE_SPHERES - 1));
}
float waveSphereAt(float r) {
    return log(max(r, 1e-6) / WAVE_NEAR) / log(WaveReach / WAVE_NEAR) * float(WAVE_SPHERES - 1);
}

// A direction's tangent basis (the same wherever it's asked for).
void waveTangentBasis(vec3 n, out vec3 e1, out vec3 e2) {
    vec3 helper = vec3(0.0, 1.0, 0.0);
    if (abs(n.y) > 0.9) helper = vec3(1.0, 0.0, 0.0);
    e1 = normalize(cross(helper, n));
    e2 = cross(n, e1);
}

vec2 waveOctEncode(vec3 v) {
    vec3 n = v / max(abs(v.x) + abs(v.y) + abs(v.z), 1e-20);
    vec2 e = n.xy;
    if (n.z < 0.0) e = (1.0 - abs(n.yx)) * (step(vec2(0.0), n.xy) * 2.0 - 1.0);
    return e;
}
vec3 waveOctDecode(vec2 e) {
    vec3 v = vec3(e, 1.0 - abs(e.x) - abs(e.y));
    float t = max(-v.z, 0.0);
    v.xy -= t * (step(vec2(0.0), v.xy) * 2.0 - 1.0);
    return normalize(v);
}

// A crossing's meta: its sphere (bits 0-5), outward (bit 6), image order (bits 8-9), ordinal (bits 12-17).
uint waveCrossingMeta(int sphere, bool outward, int order, int ordinal) {
    uint way = 0u;
    if (outward) way = 1u;
    return uint(sphere) | (way << 6u) | (uint(min(order, 3)) << 8u) | (uint(min(ordinal, 63)) << 12u);
}
int waveMetaSphere(uint meta) { return int(meta & 63u); }
int waveMetaOrder(uint meta) { return int((meta >> 8u) & 3u); }

void waveStoreCrossing(uint slot, int n, vec3 dir, vec2 da, vec2 db, uint meta, vec3 heading, mat3 byCamera) {
    int at = WAVE_CROSS_STRIDE * (int(slot) * WAVE_CROSSINGS + n);
    vec2 e = waveOctEncode(dir);
    waveCrossings[at] = floatBitsToUint(e.x);
    waveCrossings[at + 1] = floatBitsToUint(e.y);
    // (Half floats top out at 65504: clamped.)
    waveCrossings[at + 2] = packHalf2x16(clamp(da, vec2(-65000.0), vec2(65000.0)));
    waveCrossings[at + 3] = packHalf2x16(clamp(db, vec2(-65000.0), vec2(65000.0)));
    waveCrossings[at + 4] = meta;
    waveCrossings[at + 5] = packSnorm2x16(waveOctEncode(heading));
    mat3 m = mat3(clamp(byCamera[0], vec3(-65000.0), vec3(65000.0)), clamp(byCamera[1], vec3(-65000.0), vec3(65000.0)), clamp(byCamera[2], vec3(-65000.0), vec3(65000.0)));
    waveCrossings[at + 6] = packHalf2x16(m[0].xy);
    waveCrossings[at + 7] = packHalf2x16(vec2(m[0].z, m[1].x));
    waveCrossings[at + 8] = packHalf2x16(m[1].yz);
    waveCrossings[at + 9] = packHalf2x16(m[2].xy);
    waveCrossings[at + 10] = packHalf2x16(vec2(m[2].z, 0.0));
}

// A crossing's direction for the camera moved by its shift: the light's place there moved by its derivatives by the
// camera's place (it moves smoothly; first order), then slid along the light's heading onto the sphere round where the
// camera is now, exactly (a small sphere's crossing moves far from linear).
vec3 waveShifted(vec3 dir, int at, uint slot) {
    vec3 shift = WaveCameraShift - waveRayOrigin(slot);
    if (shift == vec3(0.0)) return dir;
    vec2 p = unpackHalf2x16(waveCrossings[at + 6]);
    vec2 q = unpackHalf2x16(waveCrossings[at + 7]);
    vec2 s = unpackHalf2x16(waveCrossings[at + 8]);
    vec2 t = unpackHalf2x16(waveCrossings[at + 9]);
    vec2 w = unpackHalf2x16(waveCrossings[at + 10]);
    mat3 byCamera = mat3(vec3(p, q.x), vec3(q.y, s), vec3(t, w.x));
    float r = waveSphereRadius(float(waveMetaSphere(waveCrossings[at + 4])));
    vec3 u = waveOctDecode(unpackSnorm2x16(waveCrossings[at + 5]));
    vec3 y = r * dir + byCamera * shift;
    // (|y + sigma u| = r, the root nearest 0.)
    float b = dot(y, u);
    float c = dot(y, y) - r * r;
    float disc = b * b - c;
    if (disc < 0.0) return normalize(y);
    float root = sqrt(disc);
    float sigma = -b + root;
    if (abs(-b - root) < abs(sigma)) sigma = -b - root;
    return normalize(y + sigma * u);
}

// Crossing n of ray slot: its direction alone.
vec3 waveCrossingDirection(uint slot, int n) {
    int at = WAVE_CROSS_STRIDE * (int(slot) * WAVE_CROSSINGS + n);
    vec3 dir = waveOctDecode(vec2(uintBitsToFloat(waveCrossings[at]), uintBitsToFloat(waveCrossings[at + 1])));
    return waveShifted(dir, at, slot);
}

// Crossing n of ray slot: the light's heading there.
vec3 waveCrossingHeading(uint slot, int n) {
    return waveOctDecode(unpackSnorm2x16(waveCrossings[WAVE_CROSS_STRIDE * (int(slot) * WAVE_CROSSINGS + n) + 5]));
}

uint waveCrossingMetaAt(uint slot, int n) {
    return waveCrossings[WAVE_CROSS_STRIDE * (int(slot) * WAVE_CROSSINGS + n) + 4];
}

// Crossing n of ray slot: its direction, and its derivatives by a and b as tangent vectors (radians per unit).
void waveCrossingAt(uint slot, int n, out vec3 dir, out vec3 da, out vec3 db) {
    int at = WAVE_CROSS_STRIDE * (int(slot) * WAVE_CROSSINGS + n);
    dir = waveOctDecode(vec2(uintBitsToFloat(waveCrossings[at]), uintBitsToFloat(waveCrossings[at + 1])));
    vec2 a = unpackHalf2x16(waveCrossings[at + 2]);
    vec2 b = unpackHalf2x16(waveCrossings[at + 3]);
    vec3 e1;
    vec3 e2;
    waveTangentBasis(dir, e1, e2);
    da = a.x * e1 + a.y * e2;
    db = b.x * e1 + b.y * e2;
    dir = waveShifted(dir, at, slot);
}

// What matches between neighbouring rays' crossings: sphere and way (not the ordinal: light looping by a source crosses
// a sphere a different number of times on neighbouring rays, and the nearest in sequence is the same light; nor the
// image order: neighbouring rays' winding passes pi at different places along them, the same light labelled apart).
const uint WAVE_MATCH = 0x7Fu;

// Ray slot's crossing matching [meta] (WAVE_MATCH), -1 if it has none: the nearest in sequence to [hint], searched
// outward from it (neighbouring rays' crossings come in nearly the same order).
int waveFindCrossing(uint slot, uint meta, int hint) {
    int count = int(waveHeads[slot].y);
    meta &= WAVE_MATCH;
    for (int step = 0; step < 2 * WAVE_CROSSINGS; step += 1) {
        int n = hint + (step + 1) / 2;
        if (step % 2 == 1) n = hint - (step + 1) / 2;
        if (n >= 0 && n < count && (waveCrossingMetaAt(slot, n) & WAVE_MATCH) == meta) return n;
        if (hint - (step + 1) / 2 < 0 && hint + (step + 1) / 2 >= count) break;
    }
    return -1;
}

// The corners' (00, 10, 01, 11) cubic Hermite weights at (u, v) across a cell: their values' (value), their a and b
// derivatives' per unit of cell (du, dv). The twist taken as 0.
void waveHermite(vec2 uv, out vec4 value, out vec4 du, out vec4 dv) {
    vec2 t = uv;
    vec2 t2 = t * t;
    vec2 t3 = t2 * t;
    vec2 h0 = 2.0 * t3 - 3.0 * t2 + 1.0;
    vec2 h1 = -2.0 * t3 + 3.0 * t2;
    vec2 g0 = t3 - 2.0 * t2 + t;
    vec2 g1 = t3 - t2;
    value = vec4(h0.x * h0.y, h1.x * h0.y, h0.x * h1.y, h1.x * h1.y);
    du = vec4(g0.x * h0.y, g1.x * h0.y, g0.x * h1.y, g1.x * h1.y);
    dv = vec4(h0.x * g0.y, h1.x * g0.y, h0.x * g1.y, h1.x * g1.y);
}

// A cell's patch on a sphere: its corners' crossings (directions n, derivatives a, b), the cell's size in face units.
struct WavePatch {
    vec3 n0; vec3 n1; vec3 n2; vec3 n3;
    vec3 a0; vec3 a1; vec3 a2; vec3 a3;
    vec3 b0; vec3 b1; vec3 b2; vec3 b3;
    float size;
    // (The corner without the crossing, filled in from the other three (a parallelogram); -1 if none. The patch then
    // holds only the other three's triangle.)
    int missing;
};

// The patch's direction at (u, v) (cell units).
vec3 wavePatchAt(WavePatch p, vec2 uv) {
    vec4 hv;
    vec4 hu;
    vec4 hw;
    waveHermite(uv, hv, hu, hw);
    vec3 d = hv.x * p.n0 + hv.y * p.n1 + hv.z * p.n2 + hv.w * p.n3
        + p.size * (hu.x * p.a0 + hu.y * p.a1 + hu.z * p.a2 + hu.w * p.a3 + hw.x * p.b0 + hw.y * p.b1 + hw.z * p.b2 + hw.w * p.b3);
    return normalize(d);
}

// The corners' indices of their crossings with [meta] (searched from [hint]): false if a corner hasn't one.
bool waveCrossingIndices(uvec4 s, uint meta, int hint, out ivec4 k) {
    k = ivec4(waveFindCrossing(s.x, meta, hint), waveFindCrossing(s.y, meta, hint), waveFindCrossing(s.z, meta, hint), waveFindCrossing(s.w, meta, hint));
    return all(greaterThanEqual(k, ivec4(0)));
}

// The patch of a cell (its corners' slots s, its size in face units) on their crossings k.
WavePatch wavePatchAtCrossings(uvec4 s, float size, ivec4 k) {
    WavePatch p;
    p.size = size;
    p.missing = -1;
    waveCrossingAt(s.x, k.x, p.n0, p.a0, p.b0);
    waveCrossingAt(s.y, k.y, p.n1, p.a1, p.b1);
    waveCrossingAt(s.z, k.z, p.n2, p.a2, p.b2);
    waveCrossingAt(s.w, k.w, p.n3, p.a3, p.b3);
    return p;
}

// The leaf holding launch (face, ab): the hash's leaf keys (wavefront_judge.comp), deepest level first. WAVE_EMPTY if none.
uint waveLeafAt(int face, vec2 ab) {
    for (int level = 12; level >= 3; level -= 1) {
        float n = float(1 << level);
        uvec2 at = uvec2(clamp(floor(ab * n), vec2(0.0), vec2(n - 1.0)));
        uint leaf = waveFind(waveLeafKey(uint(face), uint(level), at));
        if (leaf != WAVE_EMPTY) return leaf;
    }
    return WAVE_EMPTY;
}

// Leaf c's corners' ray slots (00, 10, 01, 11); false if any has none.
bool waveCorners(uvec4 c, out uvec4 s) {
    s = uvec4(waveFind(waveKey(c.x, c.y, c.z)), waveFind(waveKey(c.x, c.y + c.w, c.z)),
        waveFind(waveKey(c.x, c.y, c.z + c.w)), waveFind(waveKey(c.x, c.y + c.w, c.z + c.w)));
    return all(notEqual(s, uvec4(WAVE_EMPTY)));
}

// The patch of a cell (its corners' slots s, its size in face units) on their crossings with [meta] (searched from
// [hint]): false if a corner hasn't one (a change of topology).
bool wavePatchOf(uvec4 s, float size, uint meta, int hint, out WavePatch p) {
    p.n0 = vec3(0.0); p.n1 = vec3(0.0); p.n2 = vec3(0.0); p.n3 = vec3(0.0);
    p.a0 = vec3(0.0); p.a1 = vec3(0.0); p.a2 = vec3(0.0); p.a3 = vec3(0.0);
    p.b0 = vec3(0.0); p.b1 = vec3(0.0); p.b2 = vec3(0.0); p.b3 = vec3(0.0);
    p.size = size;
    p.missing = -1;
    uint s0 = s.x;
    uint s1 = s.y;
    uint s2 = s.z;
    uint s3 = s.w;
    int k0 = waveFindCrossing(s0, meta, hint);
    int k1 = waveFindCrossing(s1, meta, hint);
    int k2 = waveFindCrossing(s2, meta, hint);
    int k3 = waveFindCrossing(s3, meta, hint);
    int lacking = 0;
    if (k0 < 0) { lacking += 1; p.missing = 0; }
    if (k1 < 0) { lacking += 1; p.missing = 1; }
    if (k2 < 0) { lacking += 1; p.missing = 2; }
    if (k3 < 0) { lacking += 1; p.missing = 3; }
    if (lacking > 1) return false;
    if (k0 >= 0) waveCrossingAt(s0, k0, p.n0, p.a0, p.b0);
    if (k1 >= 0) waveCrossingAt(s1, k1, p.n1, p.a1, p.b1);
    if (k2 >= 0) waveCrossingAt(s2, k2, p.n2, p.a2, p.b2);
    if (k3 >= 0) waveCrossingAt(s3, k3, p.n3, p.a3, p.b3);
    // (One lacking: filled in from its two neighbours less the opposite corner.)
    if (p.missing == 0) { p.n0 = normalize(p.n1 + p.n2 - p.n3); p.a0 = p.a1 + p.a2 - p.a3; p.b0 = p.b1 + p.b2 - p.b3; }
    else if (p.missing == 1) { p.n1 = normalize(p.n0 + p.n3 - p.n2); p.a1 = p.a0 + p.a3 - p.a2; p.b1 = p.b0 + p.b3 - p.b2; }
    else if (p.missing == 2) { p.n2 = normalize(p.n0 + p.n3 - p.n1); p.a2 = p.a0 + p.a3 - p.a1; p.b2 = p.b0 + p.b3 - p.b1; }
    else if (p.missing == 3) { p.n3 = normalize(p.n1 + p.n2 - p.n0); p.a3 = p.a1 + p.a2 - p.a0; p.b3 = p.b1 + p.b2 - p.b0; }
    return true;
}

// Whether (u, v) is in what patch p holds: the cell, or (a corner missing) the other three's triangle.
bool waveInPatch(WavePatch p, vec2 uv, float slack) {
    if (any(lessThan(uv, vec2(-slack))) || any(greaterThan(uv, vec2(1.0 + slack)))) return false;
    if (p.missing == 0) return uv.x + uv.y >= 1.0 - slack;
    if (p.missing == 1) return uv.y >= uv.x - slack;
    if (p.missing == 2) return uv.x >= uv.y - slack;
    if (p.missing == 3) return uv.x + uv.y <= 1.0 + slack;
    return true;
}
