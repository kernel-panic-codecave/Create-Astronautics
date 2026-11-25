// The wavefront's lookup (after wavefront.glsl): a world point's images, the launch directions whose light passes it.
// The index (wavefront_index.comp): every leaf's piece of light from one sphere to the next (its corners' crossings
// there), a row in the piece table, listed under that interval of spheres in the buckets of the direction cube it sweeps,
// on the bucket grid of its own size (level L: 2^L buckets a face side), so a fine cell's thin piece and a ring cell's
// fanned out across the sky each take a handful. Buckets of every level and interval in one hash, each a linked list.
// A point: its direction's buckets on its interval, each piece passed by its cap, then by the quad its light makes at
// the point's distance, then solved (3D Newton on the light between the spheres, hopping to neighbouring leaves).

// The buckets: (key, its list's first entry + 1), open addressing (key WAVE_EMPTY: none).
layout(std430, binding = 16) buffer WaveBuckets { uvec2 waveBuckets[]; };
// The entries: (its piece, next + 1, its piece's cap: centre (octahedral, 2 snorm16), its radius as a chord (float
// bits)). The cap lets a lookup pass most entries by with one read.
layout(std430, binding = 17) buffer WaveEntries { uvec4 waveEntries[]; };
// Counts: entries, refused; (debug) pieces indexed, unmatched (a corner without the crossings), torn; pieces.
layout(std430, binding = 18) buffer WaveEntryCounts { uint waveEntryCount; uint waveEntryRefused; uint waveIndexed; uint waveUnmatched; uint waveTorn; uint wavePieceCount; uint waveEntryPad[2]; };
// The pieces: their corners' ray slots, then (leaf, the corners' crossings on the first sphere (8 bits each), the
// meta, the bulge's float bits).
layout(std430, binding = 21) buffer WavePieces { uvec4 wavePieces[]; };

const int WAVE_GRID_DEEPEST = 9; // the finest bucket grid: 512 a face side

// A bucket's key: its grid level, face, cell, and interval between spheres.
uint waveBucketKey(int level, int face, int u, int v, int sub) {
    return (uint(level) << 28u) | (uint(face) << 25u) | (uint(sub) << 18u) | (uint(v) << 9u) | uint(u);
}

uint waveBucketHash(uint key) {
    uint h = key * 2246822519u;
    h ^= h >> 13u;
    h *= 3266489917u;
    h ^= h >> 16u;
    return h & uint(WAVE_BUCKET_HASH - 1);
}

// Bucket key's list's first entry + 1, 0 if none.
uint waveBucketFind(uint key) {
    uint h = waveBucketHash(key);
    for (int probe = 0; probe < 64; probe += 1) {
        uint k = waveBuckets[h].x;
        if (k == key) return waveBuckets[h].y;
        if (k == WAVE_EMPTY) return 0u;
        h = (h + 1u) & uint(WAVE_BUCKET_HASH - 1);
    }
    return 0u;
}

// Leaf c's light between two spheres, read once: its patches on both, its corners' headings at each, the radii.
struct WaveSpan {
    WavePatch pa;
    WavePatch pb;
    vec3 ha0; vec3 ha1; vec3 ha2; vec3 ha3;
    vec3 hb0; vec3 hb1; vec3 hb2; vec3 hb3;
    float ra;
    float rb;
};

// The span of a cell (its corners' slots s) between its crossings ka (on sphere ra, patch pa) and kb (rb, pb).
WaveSpan waveSpanOf(uvec4 s, WavePatch pa, WavePatch pb, ivec4 ka, ivec4 kb, float ra, float rb) {
    WaveSpan w;
    w.pa = pa;
    w.pb = pb;
    w.ha0 = waveCrossingHeading(s.x, ka.x); w.ha1 = waveCrossingHeading(s.y, ka.y);
    w.ha2 = waveCrossingHeading(s.z, ka.z); w.ha3 = waveCrossingHeading(s.w, ka.w);
    w.hb0 = waveCrossingHeading(s.x, kb.x); w.hb1 = waveCrossingHeading(s.y, kb.y);
    w.hb2 = waveCrossingHeading(s.z, kb.z); w.hb3 = waveCrossingHeading(s.w, kb.w);
    w.ra = ra;
    w.rb = rb;
    return w;
}

// The span's light at (u, v, t): the cubic from the one patch's point to the other's along their headings (the corners'
// headings, bilinear across the cell).
vec3 waveSpanAt(WaveSpan sp, vec3 uvt) {
    vec3 a = sp.ra * wavePatchAt(sp.pa, uvt.xy);
    vec3 b = sp.rb * wavePatchAt(sp.pb, uvt.xy);
    vec2 w = uvt.xy;
    vec4 bw = vec4((1.0 - w.x) * (1.0 - w.y), w.x * (1.0 - w.y), (1.0 - w.x) * w.y, w.x * w.y);
    vec3 ha = normalize(bw.x * sp.ha0 + bw.y * sp.ha1 + bw.z * sp.ha2 + bw.w * sp.ha3);
    vec3 hb = normalize(bw.x * sp.hb0 + bw.y * sp.hb1 + bw.z * sp.hb2 + bw.w * sp.hb3);
    float len = length(b - a);
    float t = uvt.z;
    float t2 = t * t;
    float t3 = t2 * t;
    return (2.0 * t3 - 3.0 * t2 + 1.0) * a + (t3 - 2.0 * t2 + t) * len * ha + (-2.0 * t3 + 3.0 * t2) * b + (t3 - t2) * len * hb;
}

// (Counters, for the cost: solves begun, Newton steps taken.)
int waveSolves = 0;
int waveNewtonSteps = 0;

// Each corner's crossing right after ka, if it's of the next sphere along the light the same way (ka's meta): false if a
// corner's light turns back first (its next crossing is of the same sphere) or ends.
bool waveNextCrossings(uvec4 s, ivec4 ka, uint meta, out ivec4 kb) {
    int sphere = waveMetaSphere(meta);
    bool outward = ((meta >> 6u) & 1u) == 1u;
    int nextSphere = sphere - 1;
    if (outward) nextSphere = sphere + 1;
    kb = ka + 1;
    for (int q = 0; q < 4; q += 1) {
        if (kb[q] >= int(waveHeads[s[q]].y)) return false;
        uint other = waveCrossingMetaAt(s[q], kb[q]);
        if (waveMetaSphere(other) != nextSphere || ((other >> 6u) & 1u) != ((meta >> 6u) & 1u)) return false;
    }
    return true;
}

// Point x on leaf c's light between its crossings with [meta] (the image found there at (u, v) = uv) and the next ones
// along it (the next sphere out if it's going out, in if in): 3D Newton on (u, v, t). True and the launch's (u, v) if it
// converged inside the cell; false (keep the found image) if the light turns back first, or it didn't.
bool waveSolveBetweenIn(uvec4 c, uvec4 s, uint meta, int hint, vec3 x, vec2 uv, float t0, out vec3 landed, out ivec4 ka) {
    landed = vec3(uv, 0.0);
    if (!waveCrossingIndices(s, meta, hint, ka)) return false;
    int sphere = waveMetaSphere(meta);
    bool outward = ((meta >> 6u) & 1u) == 1u;
    int nextSphere = sphere - 1;
    if (outward) nextSphere = sphere + 1;
    if (nextSphere < 0 || nextSphere >= WAVE_SPHERES) return false;
    ivec4 kb;
    if (!waveNextCrossings(s, ka, meta, kb)) return false;
    float size = float(c.w) / float(WAVE_UNIT);
    float ra = waveSphereRadius(float(sphere));
    float rb = waveSphereRadius(float(nextSphere));
    WaveSpan sp = waveSpanOf(s, wavePatchAtCrossings(s, size, ka), wavePatchAtCrossings(s, size, kb), ka, kb, ra, rb);
    waveSolves += 1;
    // (t's start: given (a cached one), or by x's distance between the spheres.)
    float t = t0;
    if (t < 0.0) t = clamp((length(x) - ra) / (rb - ra), 0.0, 1.0);
    vec3 uvt = vec3(uv, t);
    for (int iteration = 0; iteration < 8 + LensZero; iteration += 1) {
        waveNewtonSteps += 1;
        vec3 p = waveSpanAt(sp, uvt);
        vec3 r = x - p;
        if (length(r) < 1e-5 * max(1.0, length(x))) break;
        float e = 1e-3;
        vec3 cu = (waveSpanAt(sp, uvt + vec3(e, 0.0, 0.0)) - p) / e;
        vec3 cv = (waveSpanAt(sp, uvt + vec3(0.0, e, 0.0)) - p) / e;
        vec3 cw = (waveSpanAt(sp, uvt + vec3(0.0, 0.0, e)) - p) / e;
        float det = dot(cu, cross(cv, cw));
        if (abs(det) < 1e-24) return false;
        uvt += vec3(dot(r, cross(cv, cw)), dot(cu, cross(r, cw)), dot(cu, cross(cv, r))) / det;
        if (any(greaterThan(abs(uvt - 0.5), vec3(2.0)))) return false;
    }
    if (length(x - waveSpanAt(sp, uvt)) > 1e-4 * max(1.0, length(x))) return false;
    landed = uvt;
    return true;
}

// An image's track (a cached place to polish it from): its leaf (float bits), (u, v), and its leaf's corner 00's
// crossing with t (16 bits) packed (float bits).
vec4 waveTrack(uint leaf, vec3 uvt, int crossing) {
    uint tAndCrossing = uint(crossing) | (uint(clamp(uvt.z, 0.0, 1.0) * 65535.0 + 0.5) << 8u);
    return vec4(uintBitsToFloat(leaf), uvt.xy, uintBitsToFloat(tAndCrossing));
}

// The same, hopping: landing outside the cell (the image is in a neighbour's light between the spheres), on to the leaf
// holding where it landed (found by launch), its crossings of the same sphere the same way, at most WAVE_HOPS times.
// True and the launch if it lands inside a cell, and its track: the leaf it's in ([leaf] the one it starts in), its
// (u, v, t) there, and that leaf's corner 00's crossing it's from (for a later frame's polish to start at: [t0] its t,
// or -1 for one by distance).
const int WAVE_HOPS = 8;
bool waveSolveBetween(uvec4 c, uvec4 s, uint meta, int hint, vec3 x, vec2 uv, float t0, inout uint leaf, out vec3 launch, out vec4 track) {
    launch = vec3(0.0);
    track = vec4(0.0);
    float slack = 0.02;
    for (int hop = 0; hop <= WAVE_HOPS; hop += 1) {
        vec3 uvt;
        ivec4 ka;
        if (!waveSolveBetweenIn(c, s, meta, hint, x, uv, t0, uvt, ka)) return false;
        if (uvt.z < -slack || uvt.z > 1.0 + slack) return false;
        vec2 ab = (vec2(c.yz) + uvt.xy * float(c.w)) / float(WAVE_UNIT);
        if (all(greaterThanEqual(uvt.xy, vec2(-slack))) && all(lessThanEqual(uvt.xy, vec2(1.0 + slack)))) {
            launch = waveDirection(c.x, ab);
            track = waveTrack(leaf, uvt, ka.x);
            return true;
        }
        t0 = -1.0;
        if (hop == WAVE_HOPS || any(lessThan(ab, vec2(0.0))) || any(greaterThan(ab, vec2(1.0)))) return false;
        leaf = waveLeafAt(int(c.x), ab);
        if (leaf == WAVE_EMPTY) return false;
        uvec4 next = waveLeaves[leaf];
        if (all(equal(next, c))) return false;
        c = next;
        if (!waveCorners(c, s)) return false;
        uv = clamp((ab * float(WAVE_UNIT) - vec2(c.yz)) / float(c.w), vec2(0.0), vec2(1.0));
    }
    return false;
}

// Direction n's (u, v) in patch p (cell units): 2D Newton on the sphere (the residual in n's tangent plane). True if it
// converged inside the cell (with a little slack).
vec3 waveInvertLast = vec3(0.0); // (debug: the last inversion's (u, v) and residual)
bool waveInvert(WavePatch p, vec3 n, out vec2 uv) {
    vec3 e1;
    vec3 e2;
    waveTangentBasis(n, e1, e2);
    uv = vec2(0.5);
    for (int iteration = 0; iteration < 8 + LensZero; iteration += 1) {
        vec3 d = wavePatchAt(p, uv) - n;
        vec2 f = vec2(dot(d, e1), dot(d, e2));
        if (length(f) < 1e-7) break;
        float e = 1e-3;
        vec3 du = (wavePatchAt(p, uv + vec2(e, 0.0)) - n - d) / e;
        vec3 dv = (wavePatchAt(p, uv + vec2(0.0, e)) - n - d) / e;
        mat2 j = mat2(dot(du, e1), dot(du, e2), dot(dv, e1), dot(dv, e2));
        float det = determinant(j);
        if (abs(det) < 1e-20) return false;
        uv -= inverse(j) * f;
        if (any(greaterThan(abs(uv - 0.5), vec2(2.0)))) return false;
    }
    vec3 d = wavePatchAt(p, uv) - n;
    waveInvertLast = vec3(uv, length(d));
    if (length(d) > 1e-5) return false;
    return waveInPatch(p, uv, 1e-3);
}
