// The lens's lookup (after lens_table.glsl): where a world point (camera-relative, the world's axes) is seen in image
// slot s. Seeded by the inverse map on the spheres either side of it, then Newton on the light's path between them (the
// cubic through its two crossings along their headings, as the table found them), by the crossings' stored derivatives.
// Self-checking: the result carries its residual (radians between where its light truly goes and the point).
// Rules: GLSL 1.50 safe (vanilla programs include it), no ?: in expressions, no bare return in void functions, repeated
// work in runtime-bounded loops (LensZero, 0, keeps Mesa from inlining every copy).

uniform sampler2DArray LensCrossings;
uniform usampler2DArray LensFlags;
uniform sampler2DArray LensDerivs;
uniform usampler2DArray LensInverse;
uniform usampler2D LensTiles;
uniform sampler2DArray LensCameraDerivs;
uniform sampler2D LensBlocks;
uniform vec3 LensCamera; // the camera's place against the table's anchor (lens_table.glsl's blocks)
uniform sampler2DArray LensDetailCrossings;
uniform usampler2DArray LensDetailFlags;
uniform sampler2DArray LensDetailDerivs;
uniform float LensNear;
uniform float LensFar;
uniform int LensZero;

// Newton's most steps from a seed; the residual (radians) it stops at (a tenth of a pixel or so), and the most an image
// may have and still be drawn (half a pixel at 70 degrees over 1080 rows); how many seeds are tried.
const int LENS_POLISH = 8;
const float LENS_SETTLED = 2e-4;
const float LENS_RESIDUAL_MOST = 5.5e-4;
const int LENS_SEEDS = 3;

// A crossing read at a fractional grid position: its direction, heading, derivatives (3D, by grid u and v), and whether
// all four rays round it crossed whole with the one label.
struct LensCrossing {
    vec3 dir;
    vec3 heading;
    vec3 du;
    vec3 dv;
    bool whole;
    uint label;
};

// Sphere index (fractional) at radius r.
float lensShellOf(float r) {
    return float(LENS_SHELLS - 1) * log(max(r, 1e-6) / LensNear) / log(LensFar / LensNear);
}

// Face f's grid position g (the strip's x) clamped to where its four rays are all on the face's grid.
vec2 lensClampGrid(vec2 g, int f) {
    float x0 = float(f * LENS_GRID) + 0.5;
    return clamp(g, vec2(x0, 0.5), vec2(x0 + float(LENS_GRID - 1) - 0.001, float(LENS_GRID) - 0.501));
}

// The cubic Hermite basis on [0, 1] (value at 0 and 1, slope at 0 and 1) at t, and its derivatives.
vec4 lensHermite(float t) {
    float t2 = t * t;
    float t3 = t2 * t;
    return vec4(2.0 * t3 - 3.0 * t2 + 1.0, t3 - 2.0 * t2 + t, -2.0 * t3 + 3.0 * t2, t3 - t2);
}
vec4 lensHermiteSlope(float t) {
    float t2 = t * t;
    return vec4(6.0 * t2 - 6.0 * t, 3.0 * t2 - 4.0 * t + 1.0, -6.0 * t2 + 6.0 * t, 3.0 * t2 - 2.0 * t);
}

// Sphere k's crossing at grid position g (face f): the bicubic Hermite patch through its four rays' crossings (on the
// sphere, in blocks) with their exact derivatives (the Jacobi fields'; no twist), so its error falls as the cell's size
// to the fourth; its derivatives the patch's own, by g (what Newton steps by). Heading blended. A cell with detail is
// read from its tile: the four of its rays round g, the sub-cell LENS_DETAIL times smaller.
LensCrossing lensCrossingAt(vec2 g, int f, int k) {
    vec2 at = lensClampGrid(g, f) - 0.5;
    ivec2 base = ivec2(floor(at));
    vec2 w = at - vec2(base);
    uint tile = texelFetch(LensTiles, base, 0).r;
    bool detail = tile != 0u;
    float size = 1.0;
    if (detail) {
        vec2 sub = clamp(w * float(LENS_DETAIL), vec2(0.0), vec2(float(LENS_DETAIL) - 0.001));
        ivec2 si = ivec2(floor(sub));
        w = sub - vec2(si);
        base = lensTileOrigin(int(tile) - 1) + si;
        size = 1.0 / float(LENS_DETAIL);
    }
    float r = lensShellRadius(float(k), LensNear, LensFar);
    vec4 hx = lensHermite(w.x);
    vec4 hy = lensHermite(w.y);
    vec4 sx = lensHermiteSlope(w.x);
    vec4 sy = lensHermiteSlope(w.y);
    LensCrossing c;
    vec3 x = vec3(0.0);
    c.heading = vec3(0.0);
    c.du = vec3(0.0);
    c.dv = vec3(0.0);
    c.whole = true;
    c.label = 0u;
    for (int i = 0; i < 4 + LensZero; i += 1) {
        ivec2 o = ivec2(i % 2, i / 2);
        ivec3 texel = ivec3(base + o, k);
        uint flags;
        vec4 e;
        vec4 d;
        if (detail) {
            flags = texelFetch(LensDetailFlags, texel, 0).r;
            e = texelFetch(LensDetailCrossings, texel, 0);
            d = texelFetch(LensDetailDerivs, texel, 0);
        } else {
            flags = texelFetch(LensFlags, texel, 0).r;
            e = texelFetch(LensCrossings, texel, 0);
            d = texelFetch(LensDerivs, texel, 0);
        }
        if (lensFlagState(flags) != 1u) c.whole = false;
        if (i == 0) c.label = lensFlagLabel(flags);
        else if (lensFlagLabel(flags) != c.label) c.whole = false;
        vec3 n = lensFromFace(lensOctDecode(e.xy), f);
        vec3 e1;
        vec3 e2;
        lensTangentBasis(n, e1, e2);
        vec3 du = size * (d.x * e1 + d.y * e2);
        vec3 dv = size * (d.z * e1 + d.w * e2);
        // (This corner's basis: value and slope functions, by which end of the cell it's at.)
        float bx = mix(hx.x, hx.z, float(o.x));
        float tx = mix(hx.y, hx.w, float(o.x));
        float by = mix(hy.x, hy.z, float(o.y));
        float ty = mix(hy.y, hy.w, float(o.y));
        float bxs = mix(sx.x, sx.z, float(o.x));
        float txs = mix(sx.y, sx.w, float(o.x));
        float bys = mix(sy.x, sy.z, float(o.y));
        float tys = mix(sy.y, sy.w, float(o.y));
        vec3 corner = r * n;
        // (Its block marched from elsewhere: moved to where the camera is now, to first order.)
        if (!detail) {
            vec3 delta = LensCamera - texelFetch(LensBlocks, texel.xy / LENS_BLOCK, 0).xyz;
            vec2 shift = lensCameraShift(texelFetch(LensCameraDerivs, ivec3(texel.xy, 2 * k), 0), texelFetch(LensCameraDerivs, ivec3(texel.xy, 2 * k + 1), 0), delta);
            corner += shift.x * e1 + shift.y * e2;
        }
        x += bx * by * corner + tx * by * du + bx * ty * dv;
        c.du += bxs * by * corner + txs * by * du + bxs * ty * dv;
        c.dv += bx * bys * corner + tx * bys * du + bx * tys * dv;
        float weight = mix(1.0 - w.x, w.x, float(o.x)) * mix(1.0 - w.y, w.y, float(o.y));
        c.heading += weight * lensFromFace(lensOctDecode(e.zw), f);
    }
    // (The patch's slopes are by its own corners' spacing; Newton steps by base grid texels.)
    c.du /= size;
    c.dv /= size;
    c.dir = normalize(x);
    c.heading = normalize(c.heading);
    return c;
}

// A seed: the inverse map's grid position for direction d on sphere k, slot s, from the [rank]th nearest (0 or 1) of
// its four texels round d that has one; false if there's no such.
bool lensSeed(vec3 d, int k, int slot, int rank, out vec2 g) {
    int f = lensFaceOf(d);
    vec2 p;
    lensInverseOf(d, f, p);
    vec2 at = p - 0.5;
    ivec2 base = ivec2(floor(at));
    vec2 w = at - vec2(base);
    g = vec2(0.0);
    vec2 first = vec2(0.0);
    vec2 second = vec2(0.0);
    float best = 1e9;
    float next = 1e9;
    for (int i = 0; i < 4 + LensZero; i += 1) {
        ivec2 o = ivec2(i % 2, i / 2);
        ivec2 t = clamp(base + o, ivec2(0), ivec2(LENS_INVERSE - 1));
        uint key = texelFetch(LensInverse, ivec3(f * LENS_INVERSE + t.x, t.y, k * LENS_SLOTS + slot), 0).r;
        float gap = length(vec2(o) - w);
        if (!lensInverseValid(key)) continue;
        if (gap < best) {
            next = best;
            second = first;
            best = gap;
            first = lensInverseUnpack(key);
        } else if (gap < next) {
            next = gap;
            second = lensInverseUnpack(key);
        }
    }
    g = first;
    bool found = best < 1e8;
    if (rank == 1) {
        g = second;
        found = next < 1e8;
    }
    return found;
}

// Where the light from grid position g (face f) is when it's r from the camera, between spheres k and k + 1 (on its
// cubic), and its derivatives there by g; false unless both crossings are whole with one label (label set to it).
bool lensPathAt(vec2 g, int f, int k, float r, out vec3 x, out vec3 du, out vec3 dv, out uint label) {
    LensCrossing a = lensCrossingAt(g, f, k);
    LensCrossing b = lensCrossingAt(g, f, k + 1);
    float ra = lensShellRadius(float(k), LensNear, LensFar);
    float rb = lensShellRadius(float(k + 1), LensNear, LensFar);
    vec3 xa = ra * a.dir;
    vec3 xb = rb * b.dir;
    float len = length(xb - xa);
    vec3 ta = a.heading * len;
    vec3 tb = b.heading * len;
    float s = clamp((r - ra) / max(rb - ra, 1e-6), 0.0, 1.0);
    for (int n = 0; n < 4 + LensZero; n += 1) {
        float s2 = s * s;
        float s3 = s2 * s;
        vec3 p = (2.0 * s3 - 3.0 * s2 + 1.0) * xa + (s3 - 2.0 * s2 + s) * ta + (-2.0 * s3 + 3.0 * s2) * xb + (s3 - s2) * tb;
        vec3 dp = (6.0 * s2 - 6.0 * s) * xa + (3.0 * s2 - 4.0 * s + 1.0) * ta + (-6.0 * s2 + 6.0 * s) * xb + (3.0 * s2 - 2.0 * s) * tb;
        float df = 2.0 * dot(p, dp);
        if (abs(df) > 1e-12) s = clamp(s - (dot(p, p) - r * r) / df, 0.0, 1.0);
    }
    float s2 = s * s;
    float s3 = s2 * s;
    x = (2.0 * s3 - 3.0 * s2 + 1.0) * xa + (s3 - 2.0 * s2 + s) * ta + (-2.0 * s3 + 3.0 * s2) * xb + (s3 - s2) * tb;
    du = mix(a.du, b.du, s);
    dv = mix(a.dv, b.dv, s);
    label = a.label;
    return a.whole && b.whole && a.label == b.label;
}

// Newton from seed g (face f) for point p (r from the camera, direction d, between spheres k and k + 1) in slot s: g
// moved to where its light reaches p; its residual (radians) returned, 1e9 if its light isn't the slot's there.
float lensPolish(inout vec2 g, int f, int k, float r, vec3 d, int slot) {
    vec3 e1;
    vec3 e2;
    lensTangentBasis(d, e1, e2);
    float miss = 1e9;
    vec2 move = vec2(0.0);
    for (int n = 0; n < LENS_POLISH + 1 + LensZero; n += 1) {
        vec3 x;
        vec3 du;
        vec3 dv;
        uint label;
        bool valid = lensPathAt(g, f, k, r, x, du, dv, label) && lensSlot(label) == slot;
        vec3 at = normalize(x);
        vec3 res = d - at;
        float now = length(res);
        if (!valid) now = 1e9;
        // (Damped: a step that made it worse is halved back.)
        if (now > miss && n > 0) {
            move *= 0.5;
            g = lensClampGrid(g - move, f);
            continue;
        }
        miss = now;
        if (miss < LENS_SETTLED || n == LENS_POLISH || !valid) break;
        // (The direction's derivatives by g: the path's, less their part along it, over its distance.)
        vec3 nu = (du - at * dot(at, du)) / r;
        vec3 nv = (dv - at * dot(at, dv)) / r;
        float a11 = dot(e1, nu);
        float a12 = dot(e1, nv);
        float a21 = dot(e2, nu);
        float a22 = dot(e2, nv);
        float det = a11 * a22 - a12 * a21;
        if (abs(det) < 1e-12) break;
        vec2 m = vec2(dot(e1, res), dot(e2, res));
        move = vec2(a22 * m.x - a12 * m.y, -a21 * m.x + a11 * m.y) / det;
        float most = length(move);
        if (most > 2.0) move *= 2.0 / most;
        vec2 before = g;
        g = lensClampGrid(g + move, f);
        move = g - before;
    }
    return miss;
}

// Where world point p (camera-relative) is seen in image slot s: the unit direction its light arrives along (the world's
// axes), and the residual (radians: where that light goes, at p's distance, against p's direction; negative if there's
// no image of p in that slot to within LENS_RESIDUAL_MOST). Seeds tried in turn (the inverse map's nearest on the
// sphere below, then above, then its next nearest below), each polished, the best kept. A point nearer than the first
// sphere is seen straight.
vec3 lensImage(vec3 p, int slot, out float residual) {
    float r = length(p);
    vec3 d = p / max(r, 1e-6);
    residual = -1.0;
    if (r < LensNear) {
        residual = 0.0;
        if (slot != 0) residual = -1.0;
        return d;
    }
    float kf = clamp(lensShellOf(r), 0.0, float(LENS_SHELLS - 1) - 0.001);
    int k = int(floor(kf));
    float best = 1e9;
    vec2 chosen = vec2(0.0);
    int face = 0;
    for (int i = 0; i < LENS_SEEDS + LensZero; i += 1) {
        if (best < LENS_SETTLED) break;
        vec2 g;
        bool seeded = false;
        if (i == 0) seeded = lensSeed(d, k, slot, 0, g);
        else if (i == 1) seeded = lensSeed(d, k + 1, slot, 0, g);
        else seeded = lensSeed(d, k, slot, 1, g);
        if (!seeded) continue;
        int f = int(floor(g.x / float(LENS_GRID)));
        float miss = lensPolish(g, f, k, r, d, slot);
        if (miss < best) {
            best = miss;
            chosen = g;
            face = f;
        }
    }
    if (best > LENS_RESIDUAL_MOST) return d;
    residual = best;
    return lensGridDirection(face, chosen - vec2(float(face * LENS_GRID), 0.0));
}
