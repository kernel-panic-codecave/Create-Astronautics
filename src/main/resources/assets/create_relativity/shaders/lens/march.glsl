// Light marched through the generated field (FieldGlsl's include, before this: relativityFieldH, relativityFieldHessian,
// relativityFieldNearest, relativityFieldCaptured, relativityFieldDoomed), as physics-core's LightPath does it on the CPU.
// Followed back from the camera: with H~(x, q) = H(x, -q), dx/dl = -dH/dp and dq/dl = -dH/dx at p = -q (exact with spin
// or flow, where H isn't even in p). Carries the light's two Jacobi fields too: its derivatives by where it starts (the
// table's u and v), by H's Hessian (symbolic, the field compiler's). Rules: GLSL 1.50 safe, no ?: in expressions, no
// bare return in void functions.

// 0 (a uniform): bounds repeated work at run time, so Mesa compiles each repeated call once instead of inlining every
// copy of the generated field (minutes to compile, otherwise).
uniform int LensZero;

// The flow's rate at (x, q).
void lensMarchRate(vec3 x, vec3 q, out vec3 dx, out vec3 dq) {
    vec3 gx;
    vec3 gp;
    relativityFieldH(x, -q, gx, gp);
    dx = -gp;
    dq = -gx;
}

// The q of light seen at x along unit d (its path, followed back, heads along d): with G = g^ij, b = g^ti, c = g^tt (from
// H and dH/dp at p = 0 and the unit p's), q = G^-1 (k d - b), k^2 = (b.G^-1 b - c) / (d.G^-1 d).
vec3 lensMarchStart(vec3 x, vec3 d) {
    vec3 gx;
    float c = 0.0;
    vec3 b = vec3(0.0);
    vec3 c0 = vec3(0.0);
    vec3 c1 = vec3(0.0);
    vec3 c2 = vec3(0.0);
    // (H at p = 0 and at the unit p's: one runtime-bounded loop, the field compiled once.)
    for (int i = 0; i < 4 + LensZero; i += 1) {
        vec3 p = vec3(0.0);
        if (i > 0) p[i - 1] = 1.0;
        vec3 gp;
        float hv = relativityFieldH(x, p, gx, gp);
        if (i == 0) {
            c = 2.0 * hv;
            b = -gp;
        } else if (i == 1) c0 = gp;
        else if (i == 2) c1 = gp;
        else c2 = gp;
    }
    mat3 inv = inverse(mat3(c0 + b, c1 + b, c2 + b));
    float kappa = sqrt(max((dot(b, inv * b) - c) / dot(d, inv * d), 0.0));
    return inv * (kappa * d - b);
}

// The light's state: place, momentum, and its two Jacobi fields' (u, v) changes of each.
// Its Jacobi fields: the light's derivatives by what it starts from, each a change of place and of momentum, as matrix
// columns (no arrays: Intel's compiler puts indexed arrays in scratch memory): by its grid position u and v (gx, gq: two
// columns), and by the camera's place along x, y, z (cx, cq: three).
struct LensRay {
    vec3 x;
    vec3 q;
    mat2x3 gx;
    mat2x3 gq;
    mat3 cx;
    mat3 cq;
};

// The Jacobi fields carried over a taken step of h from (x, q) to (xb, qb), in place: RK4 on their linear rate by H's
// Hessian at the light's (x, -q), d(vx) = -px vx + hpp vq, d(vq) = -hxx vx + px^T vq, the Hessian at the step's start,
// middle (the ends' blend: a step's short against how fast the Hessian changes) and end, one after another so one is
// live at a time, shared by every field. The three are one runtime-bounded loop (LensZero: 0, a uniform) so Mesa
// compiles the generated Hessian once, not three times (three inlined copies took minutes to compile).
void lensMarchCarry(inout LensRay r, vec3 xb, vec3 qb, float h) {
    mat3 hxx;
    mat3 px;
    mat3 hpp;
    mat2x3 g0x = r.gx;
    mat2x3 g0q = r.gq;
    mat2x3 kgx = mat2x3(0.0);
    mat2x3 kgq = mat2x3(0.0);
    mat2x3 sgx = mat2x3(0.0);
    mat2x3 sgq = mat2x3(0.0);
#if LENS_CAMERA
    mat3 c0x = r.cx;
    mat3 c0q = r.cq;
    mat3 kcx = mat3(0.0);
    mat3 kcq = mat3(0.0);
    mat3 scx = mat3(0.0);
    mat3 scq = mat3(0.0);
#endif
    vec3 x0 = r.x;
    vec3 q0 = r.q;
    for (int at = 0; at < 3 + LensZero; at += 1) {
        // (Where: the start, the middle, the end.)
        vec3 hx = x0;
        vec3 hq = q0;
        if (at == 1) {
            hx = 0.5 * (x0 + xb);
            hq = 0.5 * (q0 + qb);
        } else if (at == 2) {
            hx = xb;
            hq = qb;
        }
        relativityFieldHessian(hx, -hq, hxx, px, hpp);
        mat3 xp = transpose(px);
        // (The stages there: k1 at the start; k2 and k3 at the middle; k4 at the end.)
        for (int stage = 0; stage < 2; stage += 1) {
            if (at != 1 && stage == 1) break;
            float lead = 0.5 * h;
            if (at == 0) lead = 0.0;
            if (at == 2) lead = h;
            mat2x3 ux = g0x + lead * kgx;
            mat2x3 uq = g0q + lead * kgq;
            kgx = -(px * ux) + hpp * uq;
            kgq = -(hxx * ux) + xp * uq;
            float weight = 1.0;
            if (at == 1) weight = 2.0;
            sgx += weight * kgx;
            sgq += weight * kgq;
#if LENS_CAMERA
            mat3 vx = c0x + lead * kcx;
            mat3 vq = c0q + lead * kcq;
            kcx = -(px * vx) + hpp * vq;
            kcq = -(hxx * vx) + xp * vq;
            scx += weight * kcx;
            scq += weight * kcq;
#endif
        }
    }
    r.gx = g0x + h / 6.0 * sgx;
    r.gq = g0q + h / 6.0 * sgq;
#if LENS_CAMERA
    r.cx = c0x + h / 6.0 * scx;
    r.cq = c0q + h / 6.0 * scq;
#endif
}

// One adaptive step of the light from r of up to h (affine parameter), the spatial step held to [hMin, hMax] blocks and
// its error (on x, by the embedded 4th order: Dormand-Prince 5(4)) to tol; if taken, its Jacobi fields carried with it
// (lensMarchCarry). True if taken; h becomes the next step to try either way, taken the step's own h.
bool lensMarchStep(inout LensRay r, inout float h, out float taken, float hMin, float hMax, float tol) {
    vec3 k1x; vec3 k1q;
    lensMarchRate(r.x, r.q, k1x, k1q);
    float speed = max(length(k1x), 1e-9);
    // (A step size gone non-finite (a stage that met the singularity) would stay so: every try rejected, the light never
    // moving, a ray burning its whole budget. Back to the least step.)
    if (isnan(h) || isinf(h) || h <= 0.0) h = hMin / speed;
    if (isnan(speed) || isinf(speed)) return false;
    h = clamp(h, hMin / speed, hMax / speed);
    taken = h;
    vec3 k2x; vec3 k2q;
    lensMarchRate(r.x + h * (0.2 * k1x), r.q + h * (0.2 * k1q), k2x, k2q);
    vec3 k3x; vec3 k3q;
    lensMarchRate(r.x + h * (3.0 / 40.0 * k1x + 9.0 / 40.0 * k2x), r.q + h * (3.0 / 40.0 * k1q + 9.0 / 40.0 * k2q), k3x, k3q);
    vec3 k4x; vec3 k4q;
    lensMarchRate(r.x + h * (44.0 / 45.0 * k1x - 56.0 / 15.0 * k2x + 32.0 / 9.0 * k3x), r.q + h * (44.0 / 45.0 * k1q - 56.0 / 15.0 * k2q + 32.0 / 9.0 * k3q), k4x, k4q);
    vec3 k5x; vec3 k5q;
    lensMarchRate(r.x + h * (19372.0 / 6561.0 * k1x - 25360.0 / 2187.0 * k2x + 64448.0 / 6561.0 * k3x - 212.0 / 729.0 * k4x),
        r.q + h * (19372.0 / 6561.0 * k1q - 25360.0 / 2187.0 * k2q + 64448.0 / 6561.0 * k3q - 212.0 / 729.0 * k4q), k5x, k5q);
    vec3 k6x; vec3 k6q;
    lensMarchRate(r.x + h * (9017.0 / 3168.0 * k1x - 355.0 / 33.0 * k2x + 46732.0 / 5247.0 * k3x + 49.0 / 176.0 * k4x - 5103.0 / 18656.0 * k5x),
        r.q + h * (9017.0 / 3168.0 * k1q - 355.0 / 33.0 * k2q + 46732.0 / 5247.0 * k3q + 49.0 / 176.0 * k4q - 5103.0 / 18656.0 * k5q), k6x, k6q);
    vec3 nx = r.x + h * (35.0 / 384.0 * k1x + 500.0 / 1113.0 * k3x + 125.0 / 192.0 * k4x - 2187.0 / 6784.0 * k5x + 11.0 / 84.0 * k6x);
    vec3 nq = r.q + h * (35.0 / 384.0 * k1q + 500.0 / 1113.0 * k3q + 125.0 / 192.0 * k4q - 2187.0 / 6784.0 * k5q + 11.0 / 84.0 * k6q);
    vec3 k7x; vec3 k7q;
    lensMarchRate(nx, nq, k7x, k7q);
    // (The 4th-order solution's difference on x: the error estimate.)
    vec3 e = h * (71.0 / 57600.0 * k1x - 71.0 / 16695.0 * k3x + 71.0 / 1920.0 * k4x - 17253.0 / 339200.0 * k5x + 22.0 / 525.0 * k6x - 1.0 / 40.0 * k7x);
    float err = length(e) / tol;
    if (isnan(err) || isinf(err)) err = 1e10;
    bool accept = err <= 1.0 || h * speed <= hMin * 1.0001;
    if (accept) {
#if LENS_JACOBI
        lensMarchCarry(r, nx, nq, h);
#endif
        r.x = nx;
        r.q = nq;
    }
    h *= clamp(0.9 * pow(max(err, 1e-10), -0.2), 0.2, 5.0);
    return accept;
}

// The largest spatial step at x: a fifth of the way to the nearest source, at least a block, at most hMost.
float lensMarchReach(vec3 x, float hMost) {
    return clamp(0.2 * relativityFieldNearest(x), 1.0, hMost);
}

// Where the light at (x, q) is heading as it moves (unit): its path followed back moves the other way.
vec3 lensMarchHeadingAt(vec3 x, vec3 q) {
    vec3 dx;
    vec3 dq;
    lensMarchRate(x, q, dx, dq);
    return normalize(dx);
}
vec3 lensMarchHeading(LensRay r) {
    return lensMarchHeadingAt(r.x, r.q);
}

// Whether the light at r is doomed: heading in past a source's last orbit (it falls in within a fraction of an orbit).
bool lensMarchDoomed(LensRay r) {
    vec3 dx;
    vec3 dq;
    lensMarchRate(r.x, r.q, dx, dq);
    return relativityFieldDoomed(r.x, dx);
}

// Whether the light at r is lost to a source: inside its capture surface, doomed (heading in past its last orbit:
// followed on, light traced back slows at the horizon and is only pushed across it by the least step), or no longer
// finite. As physics-core's LightPath decides it. (What's lost: crossings within a source's last orbit, inside its
// shadow; the partial crossing marks where the light was last.)
bool lensMarchLost(LensRay r) {
    bool finite = !(any(isnan(r.x)) || any(isinf(r.x)) || any(isnan(r.q)) || any(isinf(r.q)));
    return !finite || relativityFieldCaptured(r.x) || lensMarchDoomed(r);
}
