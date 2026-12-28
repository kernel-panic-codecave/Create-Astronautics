// Light round a Kerr hole, exactly (physics-core KerrLight, in floats): the closed forms; the cheap escape test the
// main pass uses; the camera's place round a hole; the layout of the hole's table (hole_table.fsh). And light round an
// Ellis throat, by the same elliptic functions (at the end). Its own: it needs nothing ahead of it (Veil puts includes
// in an order of its own).
// --- Kerr light
// Light round a spinning hole, exactly (physics-core KerrLight, in floats; Gralla & Lupsasca's closed forms): lengths
// in M, spin a, Boyer-Lindquist (r, theta, phi), the spin along theta = 0. Light seen by a camera at rest with respect
// to the hole's rotation is followed back from it in Mino time s: its radial potential's roots say whether it turns
// and escapes or falls in; r(s) and cos theta(s) are Jacobi elliptic functions; phi(s) is its potential integrated
// along them (the angular part by Pi, the radial part by Gauss-Legendre). Where it crosses the equator are cos
// theta's zeros.

// (Never set: 0, but the compiler can't tell.)
uniform int KerrNever;

const float KERR_PI = 3.14159265358979;

// [n], as the compiler can't tell (KerrNever is 0): its loops kept loops. Unrolled and inlined, the nested
// ones here (R_J's R_C, the quadratures' elliptic functions) grow past what a driver links in any time.
int kerr_most(int n) {
    return n + min(KerrNever, 0);
}

// Carlson's R_F(x, y, z), by duplication.
float kerr_rf(float x0, float y0, float z0) {
    float x = x0;
    float y = y0;
    float z = z0;
    for (int i = 0; i < kerr_most(16); i++) {
        float mu = (x + y + z) / 3.0;
        float dx = 1.0 - x / mu;
        float dy = 1.0 - y / mu;
        float dz = 1.0 - z / mu;
        if (max(abs(dx), max(abs(dy), abs(dz))) < 0.02) {
            float e2 = dx * dy - dz * dz;
            float e3 = dx * dy * dz;
            return (1.0 - e2 / 10.0 + e3 / 14.0 + e2 * e2 / 24.0 - 3.0 * e2 * e3 / 44.0) / sqrt(mu);
        }
        float l = sqrt(x * y) + sqrt(y * z) + sqrt(z * x);
        x = 0.25 * (x + l);
        y = 0.25 * (y + l);
        z = 0.25 * (z + l);
    }
    return 1.0 / sqrt((x + y + z) / 3.0);
}

// Carlson's R_C(x, y) (y > 0), in closed form: acos(sqrt(x/y)) / sqrt(y - x) below, acosh(sqrt(x/y)) / sqrt(x - y)
// above, 1/sqrt(y) between (its series where they're 0/0).
float kerr_rc(float x, float y) {
    float d = (x - y) / y;
    if (abs(d) < 1e-3) return (1.0 - d / 6.0 + 3.0 * d * d / 40.0) / sqrt(y);
    if (x < y) return acos(clamp(sqrt(x / y), 0.0, 1.0)) / sqrt(y - x);
    float q = sqrt(x / y);
    return log(q + sqrt(q * q - 1.0)) / sqrt(x - y);
}

// Carlson's R_J(x, y, z, p) (p > 0), by duplication.
float kerr_rj(float x0, float y0, float z0, float p0) {
    float x = x0;
    float y = y0;
    float z = z0;
    float p = p0;
    float sum = 0.0;
    float factor = 1.0;
    for (int i = 0; i < kerr_most(16); i++) {
        float mu = 0.2 * (x + y + z + 2.0 * p);
        float dx = (mu - x) / mu;
        float dy = (mu - y) / mu;
        float dz = (mu - z) / mu;
        float dp = (mu - p) / mu;
        if (max(max(abs(dx), abs(dy)), max(abs(dz), abs(dp))) < 0.02) {
            float ea = dx * (dy + dz) + dy * dz;
            float eb = dx * dy * dz;
            float ec = dp * dp;
            float ed = ea - 3.0 * ec;
            float ee = eb + 2.0 * dp * (ea - ec);
            float series = 1.0 + ed * (-3.0 / 14.0 + 9.0 / 88.0 * ed - 4.5 / 26.0 * ee) + eb * (1.0 / 6.0 + dp * (-9.0 / 22.0 + dp * 3.0 / 26.0))
                + dp * ea * (1.0 / 3.0 - dp * 3.0 / 22.0) - dp * ec / 3.0;
            return 3.0 * sum + factor * series / (mu * sqrt(mu));
        }
        float sx = sqrt(x);
        float sy = sqrt(y);
        float sz = sqrt(z);
        float l = sx * sy + sy * sz + sz * sx;
        float q = p * (sx + sy + sz) + sx * sy * sz;
        sum += factor * kerr_rc(q * q, p * (p + l) * (p + l));
        factor *= 0.25;
        x = 0.25 * (x + l);
        y = 0.25 * (y + l);
        z = 0.25 * (z + l);
        p = 0.25 * (p + l);
    }
    return 3.0 * sum;
}

// K(m), the complete integral of the first kind (m < 1).
float kerr_k(float m) {
    return kerr_rf(0.0, 1.0 - m, 1.0);
}

// F(phi | m), any real phi (past +-pi/2 by K's periods).
float kerr_f(float phi, float m) {
    float n = floor(phi / KERR_PI + 0.5);
    float rest = phi - n * KERR_PI;
    float s = sin(rest);
    float c = cos(rest);
    return s * kerr_rf(c * c, 1.0 - m * s * s, 1.0) + 2.0 * n * kerr_k(m);
}

// Pi(n; phi | m), any real phi, given [gap] = 1 - n as well, exactly: with n near 1, 1 - n sin^2 phi = cos^2 phi + gap
// sin^2 phi taken from it, not by a subtraction that would leave nothing in floats.
float kerr_pi(float n, float gap, float phi, float m) {
    float j = floor(phi / KERR_PI + 0.5);
    float rest = phi - j * KERR_PI;
    float s = sin(rest);
    float c = cos(rest);
    float part = s * kerr_rf(c * c, 1.0 - m * s * s, 1.0) + n / 3.0 * s * s * s * kerr_rj(c * c, 1.0 - m * s * s, 1.0, max(c * c + gap * s * s, 1e-30));
    if (j == 0.0) return part;
    return part + 2.0 * j * (kerr_k(m) + n / 3.0 * kerr_rj(0.0, 1.0 - m, 1.0, max(gap, 1e-30)));
}

// sn, cn, dn of u at m (0 <= m < 1), by the AGM (Abramowitz & Stegun 16.4).
vec3 kerr_scdAgm(float u, float m) {
    if (m < 1e-7) return vec3(sin(u), cos(u), 1.0);
    // Six steps of the AGM, always: in floats it's settled by then for any m light here meets (a step past that changes
    // nothing: c is 0, and each step back halves what the step forward doubled). Each in a place of its own: an array
    // indexed as the steps go is kept in memory, not registers, and it's in every elliptic function.
    float b = sqrt(1.0 - m);
    float a1 = 0.5 * (1.0 + b);
    float r1 = 0.5 * (1.0 - b) / a1;
    b = sqrt(b);
    float a2 = 0.5 * (a1 + b);
    float r2 = 0.5 * (a1 - b) / a2;
    b = sqrt(a1 * b);
    float a3 = 0.5 * (a2 + b);
    float r3 = 0.5 * (a2 - b) / a3;
    b = sqrt(a2 * b);
    float a4 = 0.5 * (a3 + b);
    float r4 = 0.5 * (a3 - b) / a4;
    b = sqrt(a3 * b);
    float a5 = 0.5 * (a4 + b);
    float r5 = 0.5 * (a4 - b) / a5;
    b = sqrt(a4 * b);
    float a6 = 0.5 * (a5 + b);
    float r6 = 0.5 * (a5 - b) / a6;
    float phi = 64.0 * a6 * u;
    phi = 0.5 * (phi + asin(clamp(r6 * sin(phi), -1.0, 1.0)));
    phi = 0.5 * (phi + asin(clamp(r5 * sin(phi), -1.0, 1.0)));
    phi = 0.5 * (phi + asin(clamp(r4 * sin(phi), -1.0, 1.0)));
    phi = 0.5 * (phi + asin(clamp(r3 * sin(phi), -1.0, 1.0)));
    phi = 0.5 * (phi + asin(clamp(r2 * sin(phi), -1.0, 1.0)));
    phi = 0.5 * (phi + asin(clamp(r1 * sin(phi), -1.0, 1.0)));
    float sn = sin(phi);
    return vec3(sn, cos(phi), sqrt(max(1.0 - m * sn * sn, 0.0)));
}

// sn, cn, dn of u at m (m < 1; negative by the imaginary modulus transformation).
vec3 kerr_scd(float u, float m) {
    if (m >= 0.0) return kerr_scdAgm(u, m);
    float mu = -m / (1.0 - m);
    float root = sqrt(1.0 - m);
    vec3 t = kerr_scdAgm(u * root, mu);
    return vec3(t.x / (root * t.z), t.y / t.z, 1.0 / t.z);
}

// am(u | m), continuous in u (pi more each 2K).
float kerr_am(float u, float m) {
    float k2 = 2.0 * kerr_k(m);
    float j = floor((u + 0.5 * k2) / k2);
    return j * KERR_PI + asin(clamp(kerr_scd(u - j * k2, m).x, -1.0, 1.0));
}

// The 5-point Gauss-Legendre nodes and weights.
float kerr_node(int q) {
    if (q == 0) return -0.9061798459;
    if (q == 1) return -0.5384693101;
    if (q == 2) return 0.0;
    if (q == 3) return 0.5384693101;
    return 0.9061798459;
}

float kerr_weight(int q) {
    if (q == 0 || q == 4) return 0.2369268851;
    if (q == 1 || q == 3) return 0.4786286705;
    return 0.5688888889;
}

struct KerrPath {
    float a;
    float lambda;
    float eta;
    float r0;
    float u0;
    bool outward;
    float sigma;
    // (The camera's energy for light of energy 1 far off.)
    float seenEnergy;
    float horizon;
    // 0: four real roots; 1: two real and a complex pair; 2: none real.
    int kind;
    bool turns;
    bool escapes;
    float r1;
    float r2;
    float r3;
    float r4;
    // (Kind 1: the pair's distances from r2 and r1.)
    float ca;
    float cb;
    // Along the way I = c F(x | k), x its amplitude; i0 at the camera, iFar far off.
    float c;
    float k;
    float i0;
    float iFar;
    float span;
    // Its angular motion: u = cos theta, u+ and u-, the parameter m, the rate w, the start fo, the side h; and 1 - u+.
    bool vortical;
    float up;
    float gap;
    float m;
    float w;
    float fo;
    float h;
};

// The radial integral I at r (kinds 0 and 1).
float kerr_i(KerrPath p, float r) {
    if (p.kind == 0) {
        float x = (p.r3 - p.r1) * (r - p.r4) / ((p.r4 - p.r1) * (r - p.r3));
        return p.c * kerr_f(asin(sqrt(clamp(x, 0.0, 1.0))), p.k);
    }
    float y = (p.ca * (r - p.r1) - p.cb * (r - p.r2)) / (p.ca * (r - p.r1) + p.cb * (r - p.r2));
    return p.c * kerr_f(acos(clamp(y, -1.0, 1.0)), p.k);
}

// r at amplitude x (sin x = sn, cos x = cn).
float kerr_rAtX(KerrPath p, float x) {
    if (p.kind == 0) {
        float s2 = sin(x) * sin(x);
        return (p.r4 * (p.r3 - p.r1) - p.r3 * (p.r4 - p.r1) * s2) / ((p.r3 - p.r1) - (p.r4 - p.r1) * s2);
    }
    float cx = cos(x);
    return ((p.cb * p.r2 - p.ca * p.r1) + (p.cb * p.r2 + p.ca * p.r1) * cx) / ((p.cb - p.ca) + (p.cb + p.ca) * cx);
}

// Light seen from (r, theta) along the unit direction d = (toward r, theta, phi growing) in the camera's frame.
KerrPath kerr_seen(float a, float r, float theta, vec3 d) {
    KerrPath p;
    float c = cos(theta);
    float s = sin(theta);
    float sigma = r * r + a * a * c * c;
    float delta = r * r - 2.0 * r + a * a;
    float big = (r * r + a * a) * (r * r + a * a) - a * a * delta * s * s;
    float omega = 2.0 * a * r / big;
    float alpha = sqrt(sigma * delta / big);
    // The light arriving moves along -d: p_phi = -d_phi sin theta sqrt(A / Sigma), p_theta = -d_theta sqrt(Sigma); E = alpha + omega L.
    float l = -d.z * s * sqrt(big / sigma);
    float e = alpha + omega * l;
    p.a = a;
    p.lambda = l / e;
    float pt = -d.y * sqrt(sigma) / e;
    p.eta = pt * pt - a * a * c * c + p.lambda * p.lambda * c * c / (s * s);
    p.r0 = r;
    p.u0 = c;
    p.outward = d.x > 0.0;
    p.sigma = 1.0;
    if (d.y < 0.0) p.sigma = -1.0;
    p.seenEnergy = 1.0 / e;
    p.horizon = 1.0 + sqrt(max(1.0 - a * a, 0.0));
    float lambda = p.lambda;
    float eta = p.eta;

    // The radial roots: R(r) = r^4 + A r^2 + B r + C, by its resolvent cubic.
    float bigA = a * a - eta - lambda * lambda;
    float bigB = 2.0 * (eta + (lambda - a) * (lambda - a));
    float bigC = -a * a * eta;
    float pp = -bigA * bigA / 12.0 - bigC;
    float qq = -bigA / 3.0 * ((bigA / 6.0) * (bigA / 6.0) - bigC) - bigB * bigB / 8.0;
    float disc = (pp / 3.0) * (pp / 3.0) * (pp / 3.0) + (qq / 2.0) * (qq / 2.0);
    float sum;
    if (disc >= 0.0) {
        float wp = -qq / 2.0 + sqrt(disc);
        float wm = -qq / 2.0 - sqrt(disc);
        sum = 0.5 * (sign(wp) * pow(abs(wp), 1.0 / 3.0) + sign(wm) * pow(abs(wm), 1.0 / 3.0));
    } else {
        // (Complex conjugates: their cube roots' real part.)
        float size = pow(sqrt(-disc + qq * qq / 4.0), 1.0 / 3.0);
        sum = size * cos(atan(sqrt(-disc), -qq / 2.0) / 3.0);
    }
    float z = sqrt(max(sum - bigA / 6.0, 1e-12));
    float arg1 = -bigA / 2.0 - z * z + bigB / (4.0 * z);
    float arg2 = -bigA / 2.0 - z * z - bigB / (4.0 * z);
    p.kind = 2;
    if (arg1 >= 0.0) p.kind = 1;
    if (arg1 >= 0.0 && arg2 >= 0.0) p.kind = 0;
    p.r1 = -z - sqrt(max(arg1, 0.0));
    p.r2 = -z + sqrt(max(arg1, 0.0));
    p.r3 = z - sqrt(max(arg2, 0.0));
    p.r4 = z + sqrt(max(arg2, 0.0));
    p.turns = p.kind == 0 && p.r4 > p.horizon && !p.outward;
    p.escapes = p.outward || (p.kind == 0 && p.r4 > p.horizon);
    p.ca = 0.0;
    p.cb = 0.0;
    p.c = 0.0;
    p.k = 0.0;
    p.i0 = 0.0;
    p.iFar = 0.0;
    p.span = 0.0;
    if (p.kind == 0) {
        p.k = (p.r3 - p.r2) * (p.r4 - p.r1) / ((p.r3 - p.r1) * (p.r4 - p.r2));
        p.c = 2.0 / sqrt((p.r3 - p.r1) * (p.r4 - p.r2));
        p.iFar = p.c * kerr_f(asin(sqrt(clamp((p.r3 - p.r1) / (p.r4 - p.r1), 0.0, 1.0))), p.k);
    } else if (p.kind == 1) {
        p.ca = sqrt((p.r3 - p.r2) * (p.r3 - p.r2) - arg2);
        p.cb = sqrt((p.r3 - p.r1) * (p.r3 - p.r1) - arg2);
        p.k = clamp(((p.ca + p.cb) * (p.ca + p.cb) - (p.r2 - p.r1) * (p.r2 - p.r1)) / (4.0 * p.ca * p.cb), 0.0, 1.0);
        p.c = 1.0 / sqrt(p.ca * p.cb);
        p.iFar = p.c * kerr_f(acos(clamp((p.ca - p.cb) / (p.ca + p.cb), -1.0, 1.0)), p.k);
    }
    if (p.kind < 2) {
        p.i0 = kerr_i(p, r);
        if (p.outward) p.span = p.iFar - p.i0;
        else if (p.turns) p.span = p.iFar + p.i0;
        else p.span = p.i0 - kerr_i(p, p.horizon);
    } else if (p.outward) {
        // (None real: in v = 1/r, ds = dv / sqrt(Q), Q = 1 + A v^2 + B v^3 + C v^4.)
        float v1 = 1.0 / r;
        for (int q = 0; q < kerr_most(10); q++) {
            float v = v1 * (float(q / 5) + 0.5 + 0.5 * kerr_node(q - 5 * (q / 5))) * 0.5;
            p.span += kerr_weight(q - 5 * (q / 5)) * 0.25 * v1 / sqrt(max(1.0 + v * v * (bigA + v * (bigB + v * bigC)), 1e-12));
        }
    }

    // The angular motion, in u = cos theta: (du/ds)^2 = a^2 (u+ - u^2)(u^2 - u-).
    float etaSafe = eta;
    if (abs(eta) < 1e-7) etaSafe = 1e-7;
    float dtheta = 0.5 * (1.0 - (etaSafe + lambda * lambda) / (a * a));
    float root = sqrt(max(dtheta * dtheta + etaSafe / (a * a), 0.0));
    if (dtheta >= 0.0) {
        p.up = dtheta + root;
        p.m = -etaSafe / (a * a) / (dtheta + root);
    } else {
        p.up = -etaSafe / (a * a) / (dtheta - root);
        p.m = dtheta - root;
    }
    float um = p.m;
    // (1 - u+ from a^2 (1 - u+)(1 - u-) = lambda^2, the quartic's value at u = 1: by the axis u+ is all but 1, and
    // 1 - u+ left to a subtraction would be nothing.)
    p.gap = lambda * lambda / (a * a * (1.0 - um));
    p.vortical = etaSafe < 0.0;
    p.h = 1.0;
    if (c < 0.0) p.h = -1.0;
    if (p.vortical) {
        // u = h sqrt(u+) dn(w s + fo | m), m = 1 - u-/u+, w = |a| sqrt(u+).
        p.m = 1.0 - um / p.up;
        p.w = abs(a) * sqrt(p.up);
        p.fo = p.sigma * p.h * kerr_f(asin(sqrt(clamp((1.0 - c * c / p.up) / p.m, 0.0, 1.0))), p.m);
    } else {
        // u = -sigma sqrt(u+) sn(w s - sigma fo | m), m = u+/u- (< 0), w = sqrt(-u- a^2).
        p.m = p.up / um;
        p.w = sqrt(-um * a * a);
        p.fo = kerr_f(asin(clamp(c / sqrt(p.up), -1.0, 1.0)), p.m);
    }
    return p;
}

// Its radius s back from the camera (kinds 0 and 1).
float kerr_r(KerrPath p, float s) {
    float i = p.i0 - s;
    if (p.outward) i = p.i0 + s;
    else if (p.turns) i = abs(p.i0 - s);
    vec3 t = kerr_scd(i / p.c, p.k);
    if (p.kind == 0) return kerr_rAtX(p, asin(clamp(t.x, -1.0, 1.0)));
    return kerr_rAtX(p, acos(clamp(t.y, -1.0, 1.0)));
}

// Its cos theta s back from the camera.
float kerr_cosTheta(KerrPath p, float s) {
    if (p.vortical) return p.h * sqrt(p.up) * kerr_scd(p.w * s + p.fo, p.m).z;
    return -p.sigma * sqrt(p.up) * kerr_scd(p.w * s - p.sigma * p.fo, p.m).x;
}

// Its [n]th crossing of the equator (0 first): s back from the camera, or -1 (none, or past its length).
float kerr_crossing(KerrPath p, int n) {
    if (p.vortical || p.kind == 2) return -1.0;
    float period = 2.0 * kerr_k(p.m);
    float j = floor(-p.sigma * p.fo / period) + 1.0;
    float s = (p.sigma * p.fo + period * j) / p.w;
    if (s <= 1e-6) j += 1.0;
    s = (p.sigma * p.fo + period * (j + float(n))) / p.w;
    if (s >= p.span) return -1.0;
    return s;
}

// The radial part of phi's rate, a(2r - a lambda)/Delta.
float kerr_rate(KerrPath p, float r) {
    return p.a * (2.0 * r - p.a * p.lambda) / (r * r - 2.0 * r + p.a * p.a);
}

// The radial part of phi over its first s, [rs] its radius there: over up to two pieces (in to the turn, back out),
// each in a variable it's smooth in. Four real roots or two: the amplitude x of I = c F(x | k) (ds = c dx / sqrt(1 -
// k sin^2 x), r rational in sin x or cos x); none real (heading out): v = 1/r (ds = dv / sqrt(Q)); falling in:
// t = ln(r - r+), as by the horizon the rate runs up as 1/(r - r+). (One loop for all: each call's inlined.)
float kerr_radialPhi(KerrPath p, float s, float rs, int pieces) {
    float a = p.a;
    int mode = 0;
    float ends[4];
    ends[0] = 0.0;
    ends[1] = 0.0;
    ends[2] = 0.0;
    ends[3] = 0.0;
    if (p.kind == 2) {
        mode = 1;
        ends[0] = min(1.0 / p.r0, 1.0 / rs);
        ends[1] = max(1.0 / p.r0, 1.0 / rs);
    } else if (p.outward) {
        ends[0] = p.i0;
        ends[1] = p.i0 + s;
    } else if (p.turns) {
        if (s > p.i0) {
            ends[1] = p.i0;
            ends[3] = s - p.i0;
        } else {
            ends[0] = p.i0 - s;
            ends[1] = p.i0;
        }
    } else {
        mode = 2;
        ends[0] = log(max(rs - p.horizon, 1e-6));
        ends[1] = log(p.r0 - p.horizon);
    }
    if (mode == 0) {
        for (int e = 0; e < kerr_most(4); e++) {
            if (ends[e] != 0.0) ends[e] = kerr_am(ends[e] / p.c, p.k);
        }
    }
    float inner = 1.0 - sqrt(max(1.0 - a * a, 0.0));
    float sum = 0.0;
    for (int g = 0; g < kerr_most(2); g++) {
        float lo = ends[2 * g];
        float step = (ends[2 * g + 1] - lo) / float(pieces);
        if (step == 0.0) continue;
        float part = 0.0;
        for (int n = 0; n < kerr_most(5 * pieces); n++) {
            int q = n - 5 * (n / 5);
            float t = lo + step * (float(n / 5) + 0.5 + 0.5 * kerr_node(q));
            float f;
            if (mode == 0) {
                float sx = sin(t);
                f = kerr_rate(p, kerr_rAtX(p, t)) * p.c / sqrt(max(1.0 - p.k * sx * sx, 1e-12));
            } else if (mode == 1) {
                float qv = 1.0 + t * t * ((a * a - p.eta - p.lambda * p.lambda) + t * (2.0 * (p.eta + (p.lambda - a) * (p.lambda - a)) - t * a * a * p.eta));
                f = kerr_rate(p, 1.0 / t) / sqrt(max(qv, 1e-12));
            } else {
                float r = p.horizon + exp(t);
                float big = r * r * r * r + (a * a - p.eta - p.lambda * p.lambda) * r * r + 2.0 * (p.eta + (p.lambda - a) * (p.lambda - a)) * r - a * a * p.eta;
                f = a * (2.0 * r - a * p.lambda) / ((r - inner) * sqrt(max(big, 1e-20)));
            }
            part += kerr_weight(q) * f;
        }
        sum += part * 0.5 * step;
    }
    return sum;
}

// The angular part of phi over its first s: the integral of lambda / (1 - u^2), by Pi at its two ends (one loop: each
// call's inlined).
float kerr_angularPhi(KerrPath p, float s) {
    float n;
    float gap;
    float scale;
    float v0;
    float straight = 0.0;
    if (p.vortical) {
        if (p.gap < 1e-12) {
            // (Through the axis (lambda -> 0): phi jumps by pi each time it's passed.)
            float period = 2.0 * kerr_k(p.m);
            return KERR_PI * max(0.0, floor((p.w * s + p.fo) / period) - floor(p.fo / period));
        }
        // A quarter period on, v' = v + K: dn v = sqrt(1 - m) / dn v', so 1 / (1 - u^2) = 1 + (u- / (1 - u-)) /
        // (1 - N sn^2 v'), N = m / (1 - u-), 1 - N = u- gap / (u+ (1 - u-)). (Taken at v, Pi's n = -u+ m / gap runs off
        // to -infinity by the axis, and Pi is what's left of two near-equal terms: nothing, in floats.)
        float um = p.up * (1.0 - p.m);
        n = p.m / (1.0 - um);
        gap = um * p.gap / (p.up * (1.0 - um));
        scale = p.lambda / p.w * um / (1.0 - um);
        v0 = p.fo + kerr_k(p.m);
        straight = p.lambda * s;
    } else {
        v0 = -p.sigma * p.fo;
        if (p.gap < 1e-12) {
            float k = kerr_k(p.m);
            float first = floor((v0 / k - 1.0) / 2.0) + 1.0;
            float last = floor(((p.w * s + v0) / k - 1.0) / 2.0);
            return KERR_PI * max(0.0, last - first + 1.0);
        }
        n = p.up;
        gap = p.gap;
        scale = p.lambda / p.w;
    }
    float sum = 0.0;
    for (int e = 0; e < kerr_most(2); e++) {
        float v = v0;
        float way = -1.0;
        if (e == 1) {
            v = p.w * s + v0;
            way = 1.0;
        }
        sum += way * kerr_pi(n, gap, kerr_am(v, p.m), p.m);
    }
    return straight + scale * sum;
}

// Its phi s back from the camera (from the camera's, 0), [rs] its radius there.
float kerr_phi(KerrPath p, float s, float rs, int pieces) {
    if (s <= 0.0) return 0.0;
    return -(kerr_angularPhi(p, s) + kerr_radialPhi(p, s, rs, pieces));
}

// The cheap part alone: whether light seen from (r, theta) along [d] (as kerr_seen) escapes, by its radial roots (no
// elliptic functions: the main pass's own test, sharp at the shadow's edge, the rest read from the hole's table).
bool kerr_escapes(float a, float r, float theta, vec3 d) {
    if (d.x > 0.0) return true;
    float c = cos(theta);
    float s = sin(theta);
    float sigma = r * r + a * a * c * c;
    float delta = r * r - 2.0 * r + a * a;
    float big = (r * r + a * a) * (r * r + a * a) - a * a * delta * s * s;
    float omega = 2.0 * a * r / big;
    float alpha = sqrt(sigma * delta / big);
    float l = -d.z * s * sqrt(big / sigma);
    float e = alpha + omega * l;
    float lambda = l / e;
    float pt = -d.y * sqrt(sigma) / e;
    float eta = pt * pt - a * a * c * c + lambda * lambda * c * c / (s * s);
    // (Passing far wider than any hole's edge, 7 M at the most: the sums below are past a float's digits out there.)
    if (r > 50.0 && eta + lambda * lambda > 400.0) return true;
    float bigA = a * a - eta - lambda * lambda;
    float bigB = 2.0 * (eta + (lambda - a) * (lambda - a));
    float bigC = -a * a * eta;
    float pp = -bigA * bigA / 12.0 - bigC;
    float qq = -bigA / 3.0 * ((bigA / 6.0) * (bigA / 6.0) - bigC) - bigB * bigB / 8.0;
    float disc = (pp / 3.0) * (pp / 3.0) * (pp / 3.0) + (qq / 2.0) * (qq / 2.0);
    float sum;
    if (disc >= 0.0) {
        float wp = -qq / 2.0 + sqrt(disc);
        float wm = -qq / 2.0 - sqrt(disc);
        sum = 0.5 * (sign(wp) * pow(abs(wp), 1.0 / 3.0) + sign(wm) * pow(abs(wm), 1.0 / 3.0));
    } else {
        float size = pow(sqrt(-disc + qq * qq / 4.0), 1.0 / 3.0);
        sum = size * cos(atan(sqrt(-disc), -qq / 2.0) / 3.0);
    }
    float z = sqrt(max(sum - bigA / 6.0, 1e-12));
    float arg1 = -bigA / 2.0 - z * z + bigB / (4.0 * z);
    float arg2 = -bigA / 2.0 - z * z - bigB / (4.0 * z);
    // (Turns outside the horizon: four real roots, the largest past it.)
    return arg1 >= 0.0 && arg2 >= 0.0 && z + sqrt(arg2) > 1.0 + sqrt(max(1.0 - a * a, 0.0));
}

// A camera's place round a spinning hole, Boyer-Lindquist ([rel]: the camera from the hole, M; spin along +y, phi from
// +x toward -z): r from the spheroids (x^2 + z^2)/(r^2 + a^2) + y^2/r^2 = 1, kept a little outside the horizon; theta;
// phi; and its frame's directions (toward r, theta, phi growing), as [er], [et], [ep].
vec3 kerr_place(float a, vec3 rel, out vec3 er, out vec3 et, out vec3 ep) {
    float spread = dot(rel, rel) - a * a;
    float horizon = 1.0 + sqrt(max(1.0 - a * a, 0.0));
    float r = max(sqrt(0.5 * (spread + sqrt(spread * spread + 4.0 * a * a * rel.y * rel.y))), 1.1 * horizon);
    float theta = clamp(acos(clamp(rel.y / r, -1.0, 1.0)), 1e-3, KERR_PI - 1e-3);
    float phi = atan(-rel.z, rel.x);
    float st = sin(theta);
    float ct = cos(theta);
    er = vec3(st * cos(phi), ct, -st * sin(phi));
    et = vec3(ct * cos(phi), -st, -ct * sin(phi));
    ep = vec3(-sin(phi), 0.0, -cos(phi));
    return vec3(r, theta, phi);
}

// A hole's table (lens_tables/hole.glsl, read by lens_modules/hole.glsl): its rows round the hole as the camera sees
// it (chi, from its alpha toward its beta, 0 to 2pi, first and last row alike) by its columns out from it (psi, the
// angle from its centre: inside the shadow's edge psi_c the left half, outside the right, closer together by the edge).

// Round the hole as the camera sees it ([h] toward its centre): its record's alpha (across the spin axis) squared up to
// [h], and beta, a quarter turn on from it ([a1], [b1]; the same in the table and the pass that reads it).
void kerr_axes(vec3 h, vec3 alpha, out vec3 a1, out vec3 b1) {
    a1 = normalize(alpha - h * dot(alpha, h));
    b1 = cross(a1, h);
}

// How far round a hole (M) light's followed along its own path, the world met there (its table): out past its disk
// ([outer], M), and at least 10.
float kerr_reach(float outer) {
    return max(1.5 * outer, 10.0);
}

// psi at the table's place [u] (0 to 1) for an edge at [pc]; and back.
float kerr_psiOf(float u, float pc) {
    if (u < 0.5) {
        float w = (0.5 - u) * 2.0;
        return pc * (1.0 - w * w);
    }
    float w = (u - 0.5) * 2.0;
    return pc / (1.0 - (1.0 - pc / KERR_PI) * w * w);
}

float kerr_uOf(float psi, float pc) {
    if (psi < pc) return 0.5 - 0.5 * sqrt(clamp(1.0 - psi / pc, 0.0, 1.0));
    return 0.5 + 0.5 * sqrt(clamp((1.0 - pc / psi) / (1.0 - pc / KERR_PI), 0.0, 1.0));
}
// --- Kerr light end

// --- Ellis light
// Light round a wormhole's Ellis throat, exactly (physics-core Throat, in floats): its paths in closed form, for a
// mouth's table (lens_tables/mouth.glsl) and its pass (lens_modules/mouth.glsl), by the elliptic functions above. (Here,
// not an include of its own: Veil doesn't put an include's own includes ahead of it.)
//
// Space round a throat of radius b0 is a neck: each sphere round it of (areal) radius r = sqrt(s^2 + b0^2) at s along
// it, past a tunnel of radius b0 in the middle; the world round a mouth is taken as that flare, all the way out. Light
// keeps its impact parameter h = r^2 dpsi/dlambda, sweeping an angle psi round the throat as it goes:
//     dpsi/dr = h / sqrt((r^2 - b0^2)(r^2 - h^2)),
// an elliptic integral. Swept from far off in to r:
//     h < b0 (it gets through): (h/b0) F(asin(b0/r) | h^2/b0^2), K's worth by the tunnel's mouth (r = b0);
//     h >= b0 (it turns back): F(asin(h/r) | b0^2/h^2), K's worth where it turns (r = h).
// So with u = F(asin(c/r) | m) (c b0 or h, the turning or narrowest radius), r = c / sn(u | m): a whole path, one
// parameter, u from 0 (far off, coming in) through K (the throat's foot, or where it turns) to 2K (far off again,
// leaving: on the far side, through). Psi is f u, f = h/b0 through, else 1; the tunnel adds T h / (b0 sqrt(b0^2-h^2)).

// A path round a throat, seen from a camera: its sn's scale and modulus, its sweep per u, K, and u where the camera is.
struct EllisPath {
    float c;
    float m;
    float f;
    float k;
    float uc;
};

// u at radius [r] on [p]'s way in (on its way out, 2K less it).
float ellis_u(EllisPath p, float r) {
    return kerr_f(asin(clamp(p.c / r, 0.0, 1.0)), p.m);
}

// Light at impact parameter [h] round a throat [b0], seen from [rc] out, heading in ([inward]) or out.
EllisPath ellis_seen(float h, float b0, float rc, bool inward) {
    EllisPath p;
    if (h < b0) {
        p.c = b0;
        p.m = h * h / (b0 * b0);
        p.f = h / b0;
    } else {
        p.c = h;
        p.m = b0 * b0 / (h * h);
        p.f = 1.0;
    }
    // (Right at the ring, h = b0, it winds round without end: held just short.)
    p.m = min(p.m, 1.0 - 1e-6);
    p.k = kerr_k(p.m);
    p.uc = ellis_u(p, rc);
    if (!inward) p.uc = 2.0 * p.k - p.uc;
    return p;
}

// Its radius at [u].
float ellis_r(EllisPath p, float u) {
    return p.c / max(abs(kerr_scd(u, p.m).x), 1e-6);
}

// The angle it's swept round the throat at [u], from where the camera is.
float ellis_sweep(EllisPath p, float u) {
    return p.f * (u - p.uc);
}

// How far round a mouth of radius [mouth], throat [b0], its light's followed exactly (its table's neighbourhood):
// past it, light's bent less than ~pi/(4 (reach/b0)^2), by then a few hundredths of a radian at most.
float ellis_reach(float b0, float mouth) {
    return max(3.0 * mouth, 8.0 * b0);
}

// The axes round the line from the camera to a mouth ([h], unit) its table's laid out by: [a1] square to it, as near
// up as may be, and [b1].
void ellis_axes(vec3 h, out vec3 a1, out vec3 b1) {
    vec3 up = vec3(0.0, 1.0, 0.0);
    if (abs(h.y) > 0.9) up = vec3(1.0, 0.0, 0.0);
    a1 = normalize(up - h * dot(up, h));
    b1 = cross(a1, h);
}
