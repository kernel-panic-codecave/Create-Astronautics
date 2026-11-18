// Black holes (lens HoleField): each its full Kerr metric in Kerr-Schild form (fieldH, fieldVelocity, fieldForce: its
// spin and all; spin 0 is Schwarzschild exactly), added to the field's Hamiltonian as the physics adds them.
// Light inside its horizon (r+ = M + sqrt(M^2 - a^2), on its spheroidal radius) is lost.
// Data (HoleField): [2i] hole i: xyz its centre (view space), w its mass M (blocks); [2i + 1] xyz its spin a (blocks,
// along its axis), view space.

vec3 fieldSpin(int i) { return fieldData(2 * i + 1).xyz; }

// Hole i's spheroidal radius at x (Kerr-Schild's r: the distance without spin).
float fieldRadius(int i, vec3 x) {
    vec3 rel = x - fieldData(2 * i).xyz;
    vec3 s = fieldSpin(i);
    float a = length(s);
    if (a < 1e-6) return length(rel);
    float z = dot(rel, s / a);
    float w = dot(rel, rel) - a * a;
    return sqrt(0.5 * w + sqrt(0.25 * w * w + a * a * z * z));
}

void fieldSample(vec3 x, inout LensFieldSample s) {
    int holes = fieldCount();
    for (int i = 0; i < holes; i += 1) {
        float m = fieldData(2 * i).w;
        float a = min(length(fieldSpin(i)), m);
        float horizon = m + sqrt(m * m - a * a);
        float r = fieldRadius(i, x);
        if (r <= horizon) lensFieldAbsorb(s);
        // (A tenth of the way to the horizon: the bend is gentle on that scale, sharp near it.)
        lensFieldStep(s, max(0.1 * (r - horizon), 0.02));
    }
}

// Whether light at x heading v is past saving: inside a hole's innermost photon orbit (on its spheroidal radius:
// 2 M (1 + cos(2/3 acos(-a / M))), 3 M without spin) heading in. The march stops it there, as if absorbed: followed on, it
// crawls to the horizon in ever smaller steps.
bool fieldDoomed(vec3 x, vec3 v) {
    for (int i = 0; i < fieldCount(); i += 1) {
        vec3 rel = x - fieldData(2 * i).xyz;
        if (dot(rel, v) >= 0.0) continue;
        float m = fieldData(2 * i).w;
        float a = min(length(fieldSpin(i)), m);
        float orbit = 2.0 * m * (1.0 + cos(2.0 / 3.0 * acos(-a / m)));
        if (fieldRadius(i, x) <= orbit) return true;
    }
    return false;
}

// Dual numbers (x the value, yzw its gradient), for Kerr's field and its derivatives at once.
vec4 fieldDMul(vec4 a, vec4 b) { return vec4(a.x * b.x, a.yzw * b.x + a.x * b.yzw); }
vec4 fieldDDiv(vec4 a, vec4 b) { return vec4(a.x / b.x, (a.yzw * b.x - a.x * b.yzw) / (b.x * b.x)); }
vec4 fieldDSqrt(vec4 a) {
    float r = sqrt(max(a.x, 0.0));
    return vec4(r, a.yzw * (0.5 / max(r, 1e-20)));
}

// Hole i's Kerr-Schild scalar h and null vector l (spatial part; l_t 1) at x, each with its gradient (dual numbers:
// h.yzw, and l's components' as the columns of jac), in world (view) axes: computed in the hole's own frame (its spin
// along +z) and turned back.
void fieldKerrSchild(int i, vec3 x, out vec4 h, out vec3 l, out mat3 jac) {
    vec3 d = x - fieldData(2 * i).xyz;
    float m = fieldData(2 * i).w;
    vec3 s = fieldSpin(i);
    float a = length(s);
    vec3 e3 = vec3(0.0, 0.0, 1.0);
    if (a > 1e-6) e3 = s / a;
    vec3 helper = vec3(0.0, 0.0, 1.0);
    if (abs(e3.z) > 0.9) helper = vec3(1.0, 0.0, 0.0);
    vec3 e1 = normalize(cross(helper, e3));
    vec3 e2 = cross(e3, e1);
    mat3 frame = mat3(e1, e2, e3);
    vec3 q = transpose(frame) * d;
    vec4 px = vec4(q.x, 1.0, 0.0, 0.0);
    vec4 py = vec4(q.y, 0.0, 1.0, 0.0);
    vec4 pz = vec4(q.z, 0.0, 0.0, 1.0);
    float a2 = a * a;
    vec4 zz = fieldDMul(pz, pz) * a2;
    vec4 w0 = fieldDMul(px, px) + fieldDMul(py, py) + fieldDMul(pz, pz) - vec4(a2, 0.0, 0.0, 0.0);
    vec4 r2 = 0.5 * w0 + fieldDSqrt(0.25 * fieldDMul(w0, w0) + zz);
    vec4 r = fieldDSqrt(r2);
    vec4 denom = r2 + vec4(a2, 0.0, 0.0, 0.0);
    vec4 hl = fieldDDiv(2.0 * m * fieldDMul(r, r2), fieldDMul(r2, r2) + zz);
    vec4 lx = fieldDDiv(fieldDMul(r, px) + a * py, denom);
    vec4 ly = fieldDDiv(fieldDMul(r, py) - a * px, denom);
    vec4 lz = fieldDDiv(pz, r);
    // (Back to world axes: values and gradients alike turned by the frame; l's Jacobian on both sides.)
    h = vec4(hl.x, frame * hl.yzw);
    l = frame * vec3(lx.x, ly.x, lz.x);
    jac = frame * mat3(lx.yzw, ly.yzw, lz.yzw) * transpose(frame);
}

// Each hole's Kerr metric in Kerr-Schild form, g^uv = eta^uv - h l^u l^v (l^u = (-1, l)): for light of energy 1 its
// Hamiltonian term -h (1 + l.p)^2 / 2, added to the field's (holes superposed as the physics' ComposedSpacetime adds
// its KerrSources). Its velocity, dH/dp = -h (1 + l.p) l; its force, -dH/dx = (1 + l.p)^2 grad h / 2 + h (1 + l.p) J p
// ((J p)_i = sum_j d_i l_j p_j). Spin 0 is Schwarzschild exactly (in Kerr-Schild's coordinates: Schwarzschild's space).
float fieldH(vec3 x, vec3 p) {
    float total = 0.0;
    for (int i = 0; i < fieldCount(); i += 1) {
        vec4 h;
        vec3 l;
        mat3 jac;
        fieldKerrSchild(i, x, h, l, jac);
        float k = 1.0 + dot(l, p);
        total -= 0.5 * h.x * k * k;
    }
    return total;
}

vec3 fieldVelocity(vec3 x, vec3 p) {
    vec3 total = vec3(0.0);
    for (int i = 0; i < fieldCount(); i += 1) {
        vec4 h;
        vec3 l;
        mat3 jac;
        fieldKerrSchild(i, x, h, l, jac);
        total -= h.x * (1.0 + dot(l, p)) * l;
    }
    return total;
}

vec3 fieldForce(vec3 x, vec3 p) {
    vec3 total = vec3(0.0);
    for (int i = 0; i < fieldCount(); i += 1) {
        vec4 h;
        vec3 l;
        mat3 jac;
        fieldKerrSchild(i, x, h, l, jac);
        float k = 1.0 + dot(l, p);
        total += 0.5 * k * k * h.yzw + h.x * k * (jac * p);
    }
    return total;
}

// ---- Splitting (the tessellation stage): where an edge's curve can't be told from three of its points ----
// Near a hole (within 8 r_s of it: 48 / distance pieces, by its shadow's edge), and round each hole's
// camera-hole axis, both ways (the primary images' Einstein ring behind the hole, the secondary images' behind the
// camera): pieces small against the distance from the axis, K = 33 (2 r_s / D)^(1/4), within K / 2 blocks of it.
const float fieldMost = 32.0;


// The least distance from the centre of the line of sight to view-space point p (or of p itself from it).
float fieldSightline(vec3 p, vec3 centre) {
    vec3 d = normalize(p);
    return min(length(centre - d * max(dot(centre, d), 0.0)), length(p - centre));
}

// About how far (radians) the image of edge a, b strays off straight, bent by the source of r_s rs at centre: its bend
// 2 r_s / b (b by fieldSightline) falls as 1 / theta, theta the angle off the centre, so an edge spanning angle L strays
// by about bend (L / theta)^2 / 4; twice that, to be safe.
const float fieldMeasured = 0.125; // pixels: beyond this the bend's measured (fieldNear)
float fieldCurve(vec3 a, vec3 b, vec3 centre, float rs) {
    float least = max(min(fieldSightline(a, centre), fieldSightline(b, centre)), rs);
    float span = acos(clamp(dot(normalize(a), normalize(b)), -1.0, 1.0));
    float theta = least / max(length(centre), rs);
    return 0.5 * (2.0 * rs / least) * (span / theta) * (span / theta);
}

float fieldPieces(vec3 a, vec3 b) {
    vec3 m = 0.5 * (a + b);
    float edge = length(b - a);
    float pieces = 1.0;
    for (int i = 0; i < fieldCount(); i += 1) {
        float rs = 2.0 * fieldData(2 * i).w;
        float distance = length(m - fieldData(2 * i).xyz);
        if (distance < 8.0 * rs) pieces = max(pieces, ceil(48.0 / max(distance, 1e-3)));
    }
    // (Round every hole's own camera-hole axis, not the nearest's alone: each has its Einstein ring, and with several
    // holes each one's arcs need it.)
    for (int k = 0; k < fieldCount(); k += 1) {
        vec3 c = fieldData(2 * k).xyz;
        float rs = 2.0 * fieldData(2 * k).w;
        float D = max(length(c), rs);
        float K = 33.0 * sqrt(sqrt(min(2.0 * rs / D, 1.0)));
        vec3 u = c / max(length(c), 1e-6);
        float t = dot(m - c, u);
        if (t > -(D + 1e4) && t < 1e4) {
            float off = length(m - c - t * u);
            if (off < 0.5 * K) pieces = max(pieces, ceil(K * edge / max(off, 1e-3)));
        }
    }
    return min(pieces, fieldMost);
}

// Whether the tessellation stage must measure triangle a, b, c's bend (lens its edges' midpoints): an edge's image
// straying more than fieldMeasured pixels off straight by fieldCurve, or the triangle magnified by the Einstein ring.
// (Bending alone needs no more vertices, only its change across the triangle.)
bool fieldNear(vec3 a, vec3 b, vec3 c) {
    float pixel = RelativityLensData[11].x;
    for (int i = 0; i < fieldCount(); i += 1) {
        vec3 centre = fieldData(2 * i).xyz;
        float rs = 2.0 * fieldData(2 * i).w;
        if (rs <= 0.0) continue;
        if (max(fieldCurve(a, b, centre, rs), max(fieldCurve(b, c, centre, rs), fieldCurve(c, a, centre, rs))) > fieldMeasured * pixel) return true;
        // (Near the Einstein ring, where the triangle's magnified 1 / |1 - (theta_E / theta)^4| (theta_E^2 at most
        // 2 r_s / D): measured if it could come out 8 pixels across.)
        float least = min(fieldSightline(a, centre), min(fieldSightline(b, centre), fieldSightline(c, centre)));
        float span = max(acos(clamp(dot(normalize(a), normalize(b)), -1.0, 1.0)), max(acos(clamp(dot(normalize(b), normalize(c)), -1.0, 1.0)), acos(clamp(dot(normalize(c), normalize(a)), -1.0, 1.0))));
        float far = max(length(centre), rs);
        float theta = max(least, rs) / far;
        float ring = 2.0 * rs / far / (theta * theta);
        if (span / max(abs(1.0 - ring * ring), 1e-3) > 8.0 * pixel) return true;
    }
    return false;
}
