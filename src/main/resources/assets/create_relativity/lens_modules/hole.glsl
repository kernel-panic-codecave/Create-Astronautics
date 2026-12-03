// A black hole (HoleModule), alone: within its shadow's edge (Bardeen's Kerr edge) light is captured, black; outside
// it, turned toward the hole by Schwarzschild's exact turn from the camera to far off (hole_turn, SchwarzschildView;
// a spinning hole's at the impact parameter shifted to each side's Kerr edge): without limit at the edge, so what's
// behind wraps round the shadow into an Einstein ring. Its disk is met where the light's own orbit crosses the disk's
// plane (hole_along: the orbit itself, from the tables): the near side, the far side (over the top, under the bottom),
// and light wound round once more, the photon ring; light falling in crosses it too, on its way. Light that meets the
// frame before its nearest is bent by only the share it's built up by then.
//
// A spinning hole's light is Kerr's, exactly (hole_kerr: the closed forms below), but for light passing far off, where
// spin's part is too small to see.
//
// Its record (HoleModule): 0 centre, 3 M, 4 alpha, 7 beta, 10 disk (brightness, inner, outer, sense), 14 shadow's
// edge (SHADOW_BINS), then its disk's temperatures (DISK_SAMPLES), then its spin (a/M). Globals: 0 scheme, 1 the gas's
// clock, 2 colours.

// --- Kerr light
// Light round a spinning hole, exactly (physics-core KerrLight, in floats; Gralla & Lupsasca's closed forms): lengths
// in M, spin a, Boyer-Lindquist (r, theta, phi), the spin along theta = 0. Light seen by a camera at rest with respect
// to the hole's rotation is followed back from it in Mino time s: its radial potential's roots say whether it turns
// and escapes or falls in; r(s) and cos theta(s) are Jacobi elliptic functions; phi(s) is its potential integrated
// along them (the angular part by Pi, the radial part by Gauss-Legendre). Where it crosses the equator are cos
// theta's zeros.

// [n], as the compiler can't tell (LensStylized is 0 or 1): its loops kept loops. Unrolled and inlined, the nested
// ones here (R_J's R_C, the quadratures' elliptic functions) grow past what a driver links in any time.
int kerr_most(int n) {
    return n + min(LensStylized, 0);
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

// Carlson's R_C(x, y) (y > 0).
float kerr_rc(float x0, float y0) {
    float x = x0;
    float y = y0;
    for (int i = 0; i < kerr_most(16); i++) {
        float mu = (x + 2.0 * y) / 3.0;
        float sd = (y - mu) / mu;
        if (abs(sd) < 0.02) return (1.0 + sd * sd * (0.3 + sd * (1.0 / 7.0 + sd * (0.375 + sd * 9.0 / 22.0)))) / sqrt(mu);
        float l = 2.0 * sqrt(x * y) + y;
        x = 0.25 * (x + l);
        y = 0.25 * (y + l);
    }
    return 1.0 / sqrt((x + 2.0 * y) / 3.0);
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
    float n = floor(phi / PI + 0.5);
    float rest = phi - n * PI;
    float s = sin(rest);
    float c = cos(rest);
    return s * kerr_rf(c * c, 1.0 - m * s * s, 1.0) + 2.0 * n * kerr_k(m);
}

// Pi(n; phi | m), any real phi, given [gap] = 1 - n as well, exactly: with n near 1, 1 - n sin^2 phi = cos^2 phi + gap
// sin^2 phi taken from it, not by a subtraction that would leave nothing in floats.
float kerr_pi(float n, float gap, float phi, float m) {
    float j = floor(phi / PI + 0.5);
    float rest = phi - j * PI;
    float s = sin(rest);
    float c = cos(rest);
    float part = s * kerr_rf(c * c, 1.0 - m * s * s, 1.0) + n / 3.0 * s * s * s * kerr_rj(c * c, 1.0 - m * s * s, 1.0, max(c * c + gap * s * s, 1e-30));
    if (j == 0.0) return part;
    return part + 2.0 * j * (kerr_k(m) + n / 3.0 * kerr_rj(0.0, 1.0 - m, 1.0, max(gap, 1e-30)));
}

// sn, cn, dn of u at m (0 <= m < 1), by the AGM (Abramowitz & Stegun 16.4).
vec3 kerr_scdAgm(float u, float m) {
    if (m < 1e-7) return vec3(sin(u), cos(u), 1.0);
    float as[8];
    float cs[8];
    as[0] = 1.0;
    cs[0] = sqrt(m);
    float b = sqrt(1.0 - m);
    int n = 0;
    for (int i = 0; i < kerr_most(7); i++) {
        if (abs(cs[n]) <= 1e-7) break;
        as[n + 1] = 0.5 * (as[n] + b);
        cs[n + 1] = 0.5 * (as[n] - b);
        b = sqrt(as[n] * b);
        n += 1;
    }
    float phi = exp2(float(n)) * as[n] * u;
    for (int back = 0; back < kerr_most(7); back++) {
        int j = 7 - back;
        if (j <= n) phi = 0.5 * (phi + asin(clamp(cs[j] / as[j] * sin(phi), -1.0, 1.0)));
    }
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
    return j * PI + asin(clamp(kerr_scd(u - j * k2, m).x, -1.0, 1.0));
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
            return PI * max(0.0, floor((p.w * s + p.fo) / period) - floor(p.fo / period));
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
            return PI * max(0.0, last - first + 1.0);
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
// --- Kerr light end

const float HOLE_EDGE = 5.19615242;
const float HOLE_KERR = 80.0;

// x's place in the tables (SchwarzschildView.columnOf: closer together by the shadow's edge), 0 to 1.
float hole_column(float x) {
    return 1.0 - sqrt(clamp(1.0 - x, 0.0, 1.0));
}

// The 1D tables at place [t] (0 to 1), between their HOLE_TABLE samples.
float hole_bendAt(float t) {
    float i = clamp(t, 0.0, 1.0) * float(HOLE_TABLE - 1);
    int k = int(min(floor(i), float(HOLE_TABLE - 2)));
    return mix(HOLE_BEND[k], HOLE_BEND[k + 1], i - float(k));
}

float hole_turnAt(float t) {
    float i = clamp(t, 0.0, 1.0) * float(HOLE_TABLE - 1);
    int k = int(min(floor(i), float(HOLE_TABLE - 2)));
    return mix(HOLE_TURN[k], HOLE_TURN[k + 1], i - float(k));
}

float hole_fallAt(float t) {
    float i = clamp(t, 0.0, 1.0) * float(HOLE_TABLE - 1);
    int k = int(min(floor(i), float(HOLE_TABLE - 2)));
    return mix(HOLE_FALL[k], HOLE_FALL[k + 1], i - float(k));
}

// HolePaths at column [t] and row [w] (each 0 to 1).
vec4 hole_paths(float t, float w) {
    vec2 size = vec2(textureSize(HolePaths, 0));
    return texture(HolePaths, (vec2(t, w) * (size - 1.0) + 0.5) / size);
}

// y's place in the camera's rows (SchwarzschildView.rowOf).
float hole_row(float y) {
    return 1.0 - sqrt(clamp(1.0 - y, 0.0, 1.0));
}

// How far light seen from [r] (M) with impact parameter [b] (M, outside the edge heading in), heading [inward] or
// out, is turned toward the hole, out to far off: exactly (SchwarzschildView: its whole sweep, less the camera's part
// when heading in, less a straight line's, pi - psi, psi the line of sight that has that b from there).
float hole_turn(float r, float b, bool inward) {
    float u = 1.0 / r;
    float psi = asin(clamp(b * sqrt(max(1.0 - 2.0 * u, 1e-6)) * u, 0.0, 1.0));
    if (!inward) psi = PI - psi;
    if (b <= HOLE_EDGE) {
        // (Heading out under the edge: it never turns; its sweep is near enough a straight line's.)
        return asin(clamp(b * u, 0.0, 1.0)) - (PI - psi);
    }
    float x = HOLE_EDGE / b;
    float t = hole_column(x);
    float ut = hole_turnAt(t) / b;
    float camera = asin(clamp(b * u, 0.0, 1.0)) + hole_paths(t, hole_row(u / ut)).r;
    float total = camera;
    if (inward) total = PI + (hole_bendAt(t) - log(max(1.0 - x, 1e-7))) - camera;
    return total - (PI - psi);
}

// Where light seen from [r] (M), impact parameter [b] (M), heading [inward] or out, is once it's swept [phi] round
// the hole from the camera (SchwarzschildView.alongTabled): its u, or -1 if it's gone by then (far off, or fallen
// in). [rising]: +1 while it's heading in (u growing), -1 heading out.
float hole_along(float r, float b, bool inward, float phi, out float rising) {
    float u = 1.0 / r;
    rising = -1.0;
    if (inward) rising = 1.0;
    if (b > HOLE_EDGE) {
        float x = HOLE_EDGE / b;
        float t = hole_column(x);
        float ut = hole_turnAt(t) / b;
        float halfSweep = 0.5 * (PI + hole_bendAt(t) - log(max(1.0 - x, 1e-7)));
        float camera = asin(clamp(b * u, 0.0, 1.0)) + hole_paths(t, hole_row(u / ut)).r;
        float s = camera - phi;
        if (inward) {
            s = camera + phi;
            if (s > halfSweep) {
                s = 2.0 * halfSweep - s;
                rising = -1.0;
            }
        }
        if (s < 0.0) return -1.0;
        return ut * hole_paths(t, s / halfSweep).g;
    }
    float xf = b / HOLE_EDGE;
    float tf = hole_column(xf);
    float halfFall = hole_fallAt(tf) - log(max(1.0 - xf, 1e-7));
    float cameraFall = asin(clamp(b * u, 0.0, 1.0)) + hole_paths(tf, 2.0 * u).b;
    float sf = cameraFall - phi;
    if (inward) sf = cameraFall + phi;
    if (sf < 0.0 || sf > halfFall) return -1.0;
    return 0.5 * hole_paths(tf, sf / halfFall).a;
}

// The shadow's edge (M) at angle [phi] (radians from +alpha toward +beta), between its bins.
float hole_shadowEdge(int at, float phi) {
    float x = phi / (2.0 * PI) * float(SHADOW_BINS) - 0.5;
    int k0 = int(floor(x));
    float f = x - float(k0);
    int a = (k0 % SHADOW_BINS + SHADOW_BINS) % SHADOW_BINS;
    int b = (a + 1) % SHADOW_BINS;
    return mix(lensData(at + 14 + a), lensData(at + 14 + b), f);
}

// The scheme's colour at [heat] (1 hottest, 0 coolest).
vec3 hole_gradient(int globals, float heat) {
    float x = clamp(1.0 - heat, 0.0, 1.0) * 7.0;
    int k = int(min(floor(x), 6.0));
    return mix(lensVec3(globals + 2 + 3 * k), lensVec3(globals + 2 + 3 * (k + 1)), x - float(k));
}

// The disk's temperature (of its hottest) at [r] (blocks), between its samples (log-spaced).
float hole_temperature(int at, float r) {
    float inner = lensData(at + 11);
    float outer = lensData(at + 12);
    float x = log(r / inner) / log(outer / inner) * float(DISK_SAMPLES) - 0.5;
    x = clamp(x, 0.0, float(DISK_SAMPLES - 1));
    int k = int(floor(x));
    int k1 = min(k + 1, DISK_SAMPLES - 1);
    int base = at + 14 + SHADOW_BINS;
    return mix(lensData(base + k), lensData(base + k1), x - float(k));
}

// How the disk's light at [rel] (from the centre, in its plane; [r] out) is shifted reaching the camera along [dir]
// (the light's way there, from the camera: it comes back along -dir), Schwarzschild's, and how fast the gas comes
// toward it (of c): its speed along the light's way back.
vec2 hole_diskShift(int at, vec3 rel, float r, vec3 dir) {
    float sense = lensData(at + 13);
    float m = lensData(at + 3);
    // The gas's orbit: Keplerian speed (of c) round the hole, counter-clockwise seen from above for +1.
    float rm = r / m;
    float speed = clamp(sqrt(1.0 / max(rm - 2.0, 1e-3)), 0.0, 0.95);
    vec3 along = sense * normalize(cross(vec3(0.0, 1.0, 0.0), vec3(rel.x, 0.0, rel.z)));
    float toward = dot(along, -dir);
    return vec2(sqrt(max(1.0 - 3.0 / rm, 0.05)) * sqrt(1.0 - speed * speed) / (1.0 - speed * toward), speed * toward);
}

// The disk's light at [rel] (from the centre, in its plane; [r] out), [shift]ed (seen over emitted) and its gas coming
// toward the camera at [approach] (of c): rgb, and cover (a).
vec4 hole_diskLight(int at, int globals, vec3 rel, float r, float shift, float approach) {
    float brightness0 = lensData(at + 10);
    float inner = lensData(at + 11);
    float outer = lensData(at + 12);
    float sense = lensData(at + 13);
    float m = lensData(at + 3);
    float heat = hole_temperature(at, r);
    // The gas's turbulence, turning with it.
    float angle = atan(rel.z, rel.x) - sense * sqrt(m / (r * r * r)) * lensData(globals + 1);
    float swirl = 0.65 + 0.55 * valueNoise(vec2(log(r) * 9.0, angle * 6.0 / PI)) + 0.2 * valueNoise(vec2(log(r) * 23.0, angle * 15.0 / PI));
    float brightness = brightness0 * swirl;
    int scheme = int(lensData(globals));
    vec3 light;
    if (scheme == 1) {
        // The film look: by heat alone, a little brighter coming toward you.
        light = hole_gradient(globals, heat) * heat * heat * 1.6 * brightness * (1.0 + 0.35 * approach);
    } else if (scheme == 2) {
        light = hole_gradient(globals, clamp(heat * shift, 0.0, 1.0)) * pow(heat, 2.5) * pow(shift, 4.0) * 4.0 * brightness;
    } else {
        // Blackbody light at its temperature (the inner edge's ~6500 K at Eddington: white to orange to red outward),
        // shifted, and beamed (g^4); its brightness falling off more gently than T^4, to be seen.
        float kelvin = 6500.0 * pow(brightness0, 0.25) * heat * shift;
        light = blackbody(kelvin) * pow(heat, 2.5) * pow(shift, 4.0) * 4.0 * brightness;
    }
    // (Its outer edge fades out; its inner edge, the ISCO, is sharp.)
    float x = (r - inner) / (outer - inner);
    float cover = 1.0 - smoothstep(0.75, 1.0, x);
    return vec4(light, cover);
}

// The disk where the light's orbit (seen from [r] M, impact parameter [b] M, heading [inward] or out; its plane
// [e1] from the hole to the camera, [e2] the way it goes round) crosses its plane: each crossing in turn, nearest
// first, its light over what's behind; [first]: how far from the camera the first one seen is (blocks).
vec4 hole_disk(int at, int globals, vec3 centre, vec3 from, float r, float b, bool inward, vec3 e1, vec3 e2, float sceneAt, bool reaches, out float first) {
    first = 1e30;
    vec4 disk = vec4(0.0);
    if (lensData(at + 10) <= 0.0) return disk;
    float m = lensData(at + 3);
    float inner = lensData(at + 11);
    float outer = lensData(at + 12);
    // Where the plane's directions, cos phi e1 + sin phi e2, are level: the first after the camera, then each halfSweep turn.
    float phi0 = atan(-e1.y, e2.y);
    if (phi0 <= 0.0) phi0 += PI;
    for (int k = 0; k < 3; k++) {
        float phi = phi0 + float(k) * PI;
        float rising;
        float u = hole_along(r, b, inward, phi, rising);
        if (u <= 0.0) break;
        vec3 n = cos(phi) * e1 + sin(phi) * e2;
        float radius = m / u;
        vec3 point = centre + n * radius;
        float far = length(point - from);
        // (What the frame shows in front hides it: the first crossing if it's past that, the rest unless it reaches the hole.)
        if (far > sceneAt || (k > 0 && !reaches)) break;
        if (radius < inner || radius > outer) continue;
        // The light's way there: along its orbit, du/dphi = rising sqrt(1/b^2 - u^2 + 2u^3), its radial part -du/dphi / u^2 to its across part 1/u.
        float slope = rising * sqrt(max(1.0 / (b * b) - u * u + 2.0 * u * u * u, 0.0));
        vec3 across = -sin(phi) * e1 + cos(phi) * e2;
        vec3 dir = normalize(-slope / (u * u) * n + across / u);
        vec2 shift = hole_diskShift(at, n * radius, radius, dir);
        vec4 hit = hole_diskLight(at, globals, n * radius, radius, shift.x, shift.y);
        if (hit.a <= 0.0) continue;
        if (first > 1e29) first = far;
        disk = vec4(disk.rgb + (1.0 - disk.a) * hit.a * hit.rgb, disk.a + (1.0 - disk.a) * hit.a);
        if (disk.a >= 0.999) break;
    }
    if (disk.a > 0.0) disk.rgb /= disk.a;
    return disk;
}

// The disk's light met along the way ([disk]: its light, rgb, over its cover, a), the first of it [diskAt] along.
void hole_emitDisk(inout LensRay ray, vec4 disk, float diskAt) {
    if (disk.a <= 0.0) return;
    // Glowing gas, its light tone-mapped (it can be far brighter than the frame). It's opaque (a thin disk is, however
    // faint: a receding side dimmed by its beaming still hides what's behind); stylized, as opaque as it is bright, its
    // faint outskirts and dimmed side see-through.
    vec3 light = vec3(1.0) - exp(-disk.rgb);
    float cover = disk.a;
    if (LensStylized == 1) cover *= smoothstep(0.02, 0.45, max(light.r, max(light.g, light.b)));
    lensEmit(ray, light, clamp(cover, 0.0, 1.0), diskAt);
}

// A spinning hole (spin [a], a/M), exactly: the light's own Kerr orbit back from the camera (KerrPath), from a camera
// at rest with respect to the hole's turning. Captured, or turned toward where it goes far off; its disk met where the
// orbit crosses the equator, its light shifted as Kerr has it (the gas on its circular orbit, the camera where it is).
void hole_kerr(int at, int globals, inout LensRay ray, float a) {
    vec3 centre = lensVec3(at);
    float m = lensData(at + 3);
    vec3 from = ray.eye;
    vec3 dir = ray.dir;
    vec3 toHole = centre - from;
    float tEnd = min(ray.sceneAt, 1e6);
    if (tEnd <= 0.0) return;
    float t0 = dot(toHole, dir);
    vec3 off = from + dir * t0 - centre;
    float bLine = length(off);
    bool reaches = t0 > 0.0 && tEnd > t0 - 2.0 * m;
    // The camera's Boyer-Lindquist place (M; spin along +y, phi from +x toward -z, counter-clockwise seen from above):
    // r from the spheroids (x^2 + z^2)/(r^2 + a^2) + y^2/r^2 = 1; kept a little outside the horizon.
    vec3 rel = -toHole / m;
    float spread = dot(rel, rel) - a * a;
    float horizon = 1.0 + sqrt(max(1.0 - a * a, 0.0));
    float r = max(sqrt(0.5 * (spread + sqrt(spread * spread + 4.0 * a * a * rel.y * rel.y))), 1.1 * horizon);
    float theta = clamp(acos(clamp(rel.y / r, -1.0, 1.0)), 1e-3, PI - 1e-3);
    float phiC = atan(-rel.z, rel.x);
    float st = sin(theta);
    float ct = cos(theta);
    vec3 er = vec3(st * cos(phiC), ct, -st * sin(phiC));
    vec3 et = vec3(ct * cos(phiC), -st, -ct * sin(phiC));
    vec3 ep = vec3(-sin(phiC), 0.0, -cos(phiC));
    KerrPath p = kerr_seen(a, r, theta, vec3(dot(dir, er), dot(dir, et), dot(dir, ep)));
    // The disk, where the orbit crosses the equator (each crossing in turn, nearest first), then where it goes far off:
    // one loop, one phi (each call's inlined).
    float inner = lensData(at + 11);
    float outer = lensData(at + 12);
    float sense = lensData(at + 13);
    bool looking = lensData(at + 10) > 0.0;
    vec4 disk = vec4(0.0);
    float first = 1e30;
    float phiF = 0.0;
    for (int k = 0; k < kerr_most(4); k++) {
        float s = p.span;
        float rs = 1e30;
        if (k < 3) {
            if (!looking) continue;
            s = kerr_crossing(p, k);
            if (s < 0.0 || (k > 0 && !reaches)) {
                looking = false;
                continue;
            }
            rs = kerr_r(p, s);
            if (rs * m < inner || rs * m > outer) continue;
        } else if (!p.escapes) {
            break;
        }
        float phiW = phiC + kerr_phi(p, s, rs, 6);
        if (k == 3) {
            phiF = phiW;
            break;
        }
        vec3 point = vec3(cos(phiW), 0.0, -sin(phiW)) * sqrt(rs * rs + a * a) * m;
        float far = length(centre + point - from);
        if (far > ray.sceneAt) {
            looking = false;
            continue;
        }
        // Its light, seen over emitted: the camera's energy over the gas's, u^t (1 - Omega lambda), the gas on its
        // circular orbit (Omega = +-1/(r^3/2 +- a)); and the gas's speed toward the light's way back, in the frame
        // turning with the hole there.
        float r32 = rs * sqrt(rs);
        float spun = sense * a;
        float omega = sense / (r32 + spun);
        float ut = (r32 + spun) / (pow(rs, 0.75) * sqrt(max(r32 - 3.0 * sqrt(rs) + 2.0 * spun, 1e-4)));
        float shift = p.seenEnergy / (ut * (1.0 - omega * p.lambda));
        float delta = rs * rs - 2.0 * rs + a * a;
        float big = (rs * rs + a * a) * (rs * rs + a * a) - a * a * delta;
        float drag = 2.0 * a * rs / big;
        float lapse = rs * sqrt(delta / big);
        float arm = sqrt(big) / rs;
        float speed = (omega - drag) * arm / lapse;
        float along = p.lambda * lapse / (arm * (1.0 - drag * p.lambda));
        vec4 hit = hole_diskLight(at, globals, point, rs * m, shift, speed * along);
        if (hit.a <= 0.0) continue;
        if (first > 1e29) first = far;
        disk = vec4(disk.rgb + (1.0 - disk.a) * hit.a * hit.rgb, disk.a + (1.0 - disk.a) * hit.a);
        if (disk.a >= 0.999) looking = false;
    }
    if (disk.a > 0.0) hole_emitDisk(ray, vec4(disk.rgb / disk.a, disk.a), first);
    if (!p.escapes) {
        if (reaches) lensCapture(ray, t0);
        return;
    }
    // Where it goes far off, and the turn there from the line of sight, by the share of it picked up before what the
    // frame shows.
    float u = kerr_cosTheta(p, p.span);
    float sf = sqrt(max(1.0 - u * u, 0.0));
    vec3 away = vec3(sf * cos(phiF), u, -sf * sin(phiF));
    float turn = acos(clamp(dot(away, dir), -1.0, 1.0));
    float share = clamp(massShare(-t0, tEnd - t0, bLine) / max(massShare(-t0, 1e6, bLine), 1e-6), 0.0, 1.0);
    lensBend(ray, away, turn * share, from + dir * clamp(t0 + pivotAlong(-t0, tEnd - t0, bLine), 0.0, tEnd));
}

void hole_solve(int at, int globals, inout LensRay ray) {
    // (A spinning hole's light passing within HOLE_KERR M: Kerr's, exactly. Further off spin's part, ~a/b^2, is too
    // small to see, and Schwarzschild's below (shifted) is as good.)
    float spin = lensData(at + 14 + SHADOW_BINS + DISK_SAMPLES);
    if (abs(spin) > 0.01) {
        vec3 toCentre = lensVec3(at) - ray.eye;
        float along = dot(toCentre, ray.dir);
        float sight = length(toCentre - ray.dir * along);
        if (sight < HOLE_KERR * lensData(at + 3)) {
            hole_kerr(at, globals, ray, spin);
            return;
        }
    }
    vec3 centre = lensVec3(at);
    float m = lensData(at + 3);
    vec3 from = ray.eye;
    vec3 dir = ray.dir;
    vec3 toHole = centre - from;
    // (The camera kept outside the photon sphere: inside it, the tables don't reach.)
    float r = max(length(toHole), 3.05 * m);
    float t0 = dot(toHole, dir);
    // (How far it goes before what the frame shows: past it, it's bent no more.)
    float tEnd = min(ray.sceneAt, 1e6);
    if (tEnd <= 0.0) return;
    vec3 near = from + dir * t0;
    vec3 off = near - centre;
    float bLine = length(off);
    float phi = atan(dot(off, lensVec3(at + 7)), dot(off, lensVec3(at + 4)));
    if (phi < 0.0) phi += 2.0 * PI;
    float bc = hole_shadowEdge(at, phi) * m;
    // Its impact parameter, a static camera's: r sin psi / sqrt(1 - 2M/r).
    float b = bLine / sqrt(max(1.0 - 2.0 * m / r, 1e-3));
    bool inward = t0 > 0.0;
    // (Whether it gets as far as the hole, nothing drawn nearer: then it can fall in, and pass its disk's far side.)
    bool reaches = inward && tEnd > t0 - 2.0 * m;
    // (Schwarzschild's at the impact parameter shifted by how far this side's shadow edge is from Schwarzschild's: a
    // spinning hole's edge, nearer on the side turning toward the light; full by the edge, fading as (b_c / b)^2 away
    // from it, as spin's part of the bend does.)
    float edgeRatio = bc / max(b, bc);
    float shifted = (b - (bc - HOLE_EDGE * m) * edgeRatio * edgeRatio) / m;
    // The disk, where the light's own orbit crosses it.
    vec3 e1 = -toHole / length(toHole);
    vec3 e2 = dir - e1 * dot(dir, e1);
    if (length(e2) > 1e-6) {
        float diskAt;
        vec4 disk = hole_disk(at, globals, centre, from, r / m, shifted, inward, e1, normalize(e2), ray.sceneAt, reaches, diskAt);
        hole_emitDisk(ray, disk, diskAt);
    }
    if (inward && b <= bc) {
        if (reaches) lensCapture(ray, t0);
        return;
    }
    // Its turn, exactly, from here to far off, by the share of it picked up before what the frame shows.
    float turnAll = hole_turn(r / m, shifted, inward);
    float share = clamp(massShare(-t0, tEnd - t0, bLine) / max(massShare(-t0, 1e6, bLine), 1e-6), 0.0, 1.0);
    if (bLine > 1e-6) lensBend(ray, -off / bLine, turnAll * share, from + dir * clamp(t0 + pivotAlong(-t0, tEnd - t0, bLine), 0.0, tEnd));
}
