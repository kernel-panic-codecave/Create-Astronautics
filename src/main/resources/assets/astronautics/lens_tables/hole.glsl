// A spinning hole's table (HoleModule.table; read by lens_modules/hole.glsl): its light round it, exactly (Kerr,
// kerr.glsl), worked out once a frame at HOLE_TABLE_COLS by HOLE_TABLE_ROWS places round it as the camera sees it, not
// at every pixel. Its row's shadow edge (bisected on the escape test the pass uses itself); and at each place, where
// the light goes far off and where it crosses the disk's plane (up to three times), with the disk's light's shift
// there and the gas's speed toward the camera. 0: where it goes (world, unit; the line of sight itself if it falls
// in), and the edge psi_c; 1-3: each crossing, (x, z) from the centre in the disk's plane (M), its shift, the gas's
// speed toward the camera (of c) there, lit: its light (tone-mapped, premultiplied) and cover, nothing for none; 5: how
// far each is. 4: where it meets the world (from the camera; w 1, else
// 0): followed along its own path through the hole's neighbourhood (kerr_reach), past what's there by the frame's
// depth (or what's round the hole, captured, where the frame has nothing), then on straight the way it leaves; the
// disk's crossings past that dropped.

// (kerr.glsl: the lens's own include has it, once for every module.)

// The scheme's colour at [heat] (1 hottest, 0 coolest).
vec3 hole_gradient(int globals, float heat) {
    float x = clamp(1.0 - heat, 0.0, 1.0) * 7.0;
    int k = int(min(floor(x), 6.0));
    return mix(lensVec3(globals + 1 + 3 * k), lensVec3(globals + 1 + 3 * (k + 1)), x - float(k));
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

// The disk's light at [rel] (from the centre, in its plane; [r] out), [shift]ed (seen over emitted) and its gas coming
// toward the camera at [approach] (of c): rgb, and cover (a).
vec4 hole_diskLight(int at, int globals, vec3 rel, float r, float shift, float approach) {
    float brightness0 = lensData(at + 10);
    float inner = lensData(at + 11);
    float outer = lensData(at + 12);
    float sense = lensData(at + 13);
    float m = lensData(at + 3);
    float heat = hole_temperature(at, r);
    // The gas's turbulence, turning with it (worked out at the table's places: splotchy, as it's liked).
    float angle = atan(rel.z, rel.x) - sense * sqrt(m / (r * r * r)) * lensData(at + 16 + SHADOW_BINS + DISK_SAMPLES);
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


// Where (from the camera) a place on light's way round the hole at [centre] (M [m]) is: its radius [r], cos theta [u],
// phi [phi] (Boyer-Lindquist; spin along +y, phi from +x toward -z).
vec3 hole_place(KerrPath p, float r, float u, float phi, vec3 centre, float m) {
    float across = sqrt(max(r * r + p.a * p.a, 0.0) * max(1.0 - u * u, 0.0));
    return centre + vec3(across * cos(phi), r * u, -across * sin(phi)) * m;
}

// phi's rate along the way at radius [r], cos theta [u].
float hole_phiRate(KerrPath p, float r, float u) {
    float a = p.a;
    return -(a * (r * r + a * a - a * p.lambda) / (r * r - 2.0 * r + a * a) - a + p.lambda / max(1.0 - u * u, 1e-4));
}

void hole_table(int at, int globals, ivec2 cell, inout vec4 Table0, inout vec4 Table1, inout vec4 Table2, inout vec4 Table3, inout vec4 Table4, inout vec4 Table5) {
    vec4 none = vec4(0.0);
    Table0 = vec4(0.0, 0.0, 1.0, 0.0);
    Table1 = none;
    Table2 = none;
    Table3 = none;
    Table5 = vec4(0.0);
    float a = lensData(at + 14 + SHADOW_BINS + DISK_SAMPLES);
    vec3 centre = lensVec3(at);
    float m = lensData(at + 3);
    vec3 eye = eyeOffset();
    vec3 toHole = centre - eye;
    vec3 h = normalize(toHole);
    vec3 a1;
    vec3 b1;
    kerr_axes(h, lensVec3(at + 4), a1, b1);
    vec3 er;
    vec3 et;
    vec3 ep;
    vec3 place = kerr_place(a, -toHole / m, er, et, ep);
    float r = place.x;
    float theta = place.y;
    float phiC = place.z;
    float chi = 2.0 * PI * float(cell.y) / float(HOLE_TABLE_ROWS - 1);
    vec3 across = cos(chi) * a1 + sin(chi) * b1;
    // Its row's shadow edge: from the centre (falling in) out to square across (heading out: away), halved in on.
    float lo = 0.0;
    float hi = 0.5 * PI;
    for (int i = 0; i < kerr_most(24); i++) {
        float mid = 0.5 * (lo + hi);
        vec3 d = cos(mid) * h + sin(mid) * across;
        if (kerr_escapes(a, r, theta, vec3(dot(d, er), dot(d, et), dot(d, ep)))) hi = mid;
        else lo = mid;
    }
    float pc = hi;
    float psi = kerr_psiOf(float(cell.x) / float(HOLE_TABLE_COLS - 1), pc);
    vec3 dir = cos(psi) * h + sin(psi) * across;
    KerrPath p = kerr_seen(a, r, theta, vec3(dot(dir, er), dot(dir, et), dot(dir, ep)));
    float outer = lensData(at + 12);
    float sense = lensData(at + 13);
    // (Light that keeps outside the disk's outer edge can't meet it: its nearest, about its impact parameter
    // sqrt(lambda^2 + eta), a little less where it's bent hard: its crossings aren't looked for.)
    bool looking = lensData(at + 10) > 0.0 && sqrt(p.lambda * p.lambda + max(p.eta, 0.0)) < 1.1 * outer / m + 2.0;
    vec3 away = dir;
    vec3 crossingAt = vec3(1e30);
    // Each crossing in turn, then where it goes far off: one loop, one phi (each call's inlined).
    for (int k = 0; k < kerr_most(4); k++) {
        float s = p.span;
        float rs = 1e30;
        if (k < 3) {
            if (!looking) continue;
            s = kerr_crossing(p, k);
            if (s < 0.0) {
                looking = false;
                continue;
            }
            rs = kerr_r(p, s);
        } else if (!p.escapes) {
            break;
        }
        float phiW = phiC + kerr_phi(p, s, rs, 6);
        if (k == 3) {
            float u = kerr_cosTheta(p, p.span);
            float sf = sqrt(max(1.0 - u * u, 0.0));
            away = vec3(sf * cos(phiW), u, -sf * sin(phiW));
            break;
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
        float lapse = rs * sqrt(max(delta, 1e-6) / big);
        float arm = sqrt(big) / rs;
        float speed = (omega - drag) * arm / lapse;
        float along = p.lambda * lapse / (arm * (1.0 - drag * p.lambda));
        // Its light (tone-mapped, it can be far brighter than the frame; opaque, as a thin disk is however faint, but
        // where it's not there, inside its innermost orbit or out past its edge), its cover, premultiplied; and how far
        // it is.
        vec3 point = vec3(cos(phiW), 0.0, -sin(phiW)) * sqrt(rs * rs + a * a) * m;
        vec4 crossing = vec4(0.0);
        if (rs * m >= lensData(at + 11) && rs * m <= outer) {
            vec4 hit = hole_diskLight(at, globals, point, rs * m, max(shift, 1e-4), speed * along);
            float cover = clamp(hit.a, 0.0, 1.0);
            crossing = vec4((vec3(1.0) - exp(-hit.rgb)) * cover, cover);
        }
        float far = length(centre + point - eye);
        if (k == 0) {
            Table1 = crossing;
            Table5.x = far;
            crossingAt.x = s;
        } else if (k == 1) {
            Table2 = crossing;
            Table5.y = far;
            crossingAt.y = s;
        } else {
            Table3 = crossing;
            Table5.z = far;
            crossingAt.z = s;
        }
    }
    Table0 = vec4(away, pc);
    Table4 = vec4(0.0);
    // Where it meets the world: along its path through the neighbourhood (kerr_reach), from where it comes in (or the
    // camera, if that's in it) to where it goes out (or falls in), in steps of Mino time (close by the hole, where it
    // bends), each from the last as a chord; phi stepped along (its rate at each), its ends exact.
    if (p.kind == 2) return;
    float reach = kerr_reach(outer / m);
    // (Four real roots: kept outside the turn, r4.)
    float iReach = kerr_i(p, reach);
    if (p.kind == 0) iReach = kerr_i(p, max(reach, p.r4 + 1e-3));
    float sIn = 0.0;
    float sOut = p.span;
    if (p.outward) sOut = max(iReach - p.i0, 0.0);
    else {
        if (r > reach) sIn = p.i0 - iReach;
        if (p.turns) sOut = p.i0 + iReach;
    }
    if (sOut <= sIn) return;
    float ds = (sOut - sIn) / 24.0;
    // Its radius and cos theta at each step, and phi stepped along by its rate; the steps' drift then taken out evenly,
    // where the far end's phi is known exactly (not by the horizon).
    float rs[25];
    float us[25];
    float phis[25];
    float phiIn = phiC + kerr_phi(p, sIn, kerr_r(p, sIn), 6);
    for (int i = 0; i < kerr_most(25); i++) {
        float sNow = sIn + ds * float(i);
        rs[i] = kerr_r(p, sNow);
        us[i] = kerr_cosTheta(p, sNow);
        phis[i] = phiIn;
        if (i > 0) phis[i] = phis[i - 1] + 0.5 * (hole_phiRate(p, rs[i - 1], us[i - 1]) + hole_phiRate(p, rs[i], us[i])) * ds;
    }
    if (p.escapes) {
        float drift = phiC + kerr_phi(p, sOut, rs[24], 6) - phis[24];
        for (int i = 1; i < kerr_most(25); i++) phis[i] += drift * float(i) / 24.0;
    }
    vec3 before = hole_place(p, rs[0], us[0], phis[0], centre, m);
    bool known;
    bool wasPast = lensPast(before, known);
    for (int i = 1; i < kerr_most(25); i++) {
        float sNow = sIn + ds * float(i);
        vec3 now = hole_place(p, rs[i], us[i], phis[i], centre, m);
        bool past = lensPast(now, known);
        if (past && !wasPast) {
            // Halved in on, along the chord; on what's there (no jump in what's drawn there: not an outline).
            float lo = 0.0;
            float hi = 1.0;
            for (int j = 0; j < kerr_most(10); j++) {
                float mid = 0.5 * (lo + hi);
                if (lensPast(mix(before, now, mid), known)) hi = mid;
                else lo = mid;
            }
            vec3 hit = mix(before, now, hi);
            float sHit = sNow - ds * (1.0 - hi);
            vec3 eye = eyeOffset();
            vec2 screen;
            float gap = frameGap(hit - eye, eye, screen);
            if (gap >= 1e30 || abs(gap) < 0.03 * length(hit - eye) + 0.5) {
                Table4 = vec4(hit, 1.0);
                // (The disk's crossings past it are hidden.)
                if (crossingAt.x > sHit) Table1 = none;
                if (crossingAt.y > sHit) Table2 = none;
                if (crossingAt.z > sHit) Table3 = none;
                return;
            }
        }
        wasPast = past;
        before = now;
    }
    // On out of the neighbourhood, straight the way it leaves: what the frame shows that way, from there.
    if (!p.escapes) return;
    vec3 screenHit = frameTrace(before, away, length(before - eyeOffset()) * 0.1);
    if (screenHit.z > 0.5) {
        float far = sceneDistance(screenHit.xy, rayAt(screenHit.xy));
        if (far < 1e29) Table4 = vec4(eyeOffset() + rayAt(screenHit.xy) * far, 1.0);
    }
}
