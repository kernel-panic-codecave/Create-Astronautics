// A tube (TubeModule: warp, Krasnikov), alone: each stretch of its spine a capsule, its wall as soft as the mod has it
// (physics-core's WarpTubeSegment, KrasnikovSegment: a union, the nearest stretch's), light through it as Hamilton has
// it, as through a bubble (bubble.glsl, lensWarp*): inside a warp tube space carried along its spine at its speed,
// inside a Krasnikov tube light's cones tipped along it by its tilt there. Seen from inside it, from the camera. The
// strongest edge-on glow along its walls (wallGlow) in its tint, stylized only.
//
// Its record: 0 tint, 3 radius, 4 strength (a warp tube's speed, signed; a Krasnikov tube's k), 5 how many points,
// 6 its kind (0 warp, 1 Krasnikov), 7 its wall's sharpness (over its radius), 8 the points (each 3, and its tilt).

// Point [k]'s place and tilt.
vec4 tube_point(int at, int k) {
    return vec4(lensVec3(at + 8 + 4 * k), lensData(at + 11 + 4 * k));
}

// Where [x] is in its field: s (its distance from the spine over its radius) by the nearest stretch round [seg] (it
// and its neighbours; [seg] moved to it), that stretch's way [axis] and tilt there [tilt], and s's gradient [grad].
float tube_where(int at, vec3 x, inout int seg, out vec3 grad, out vec3 axis, out float tilt) {
    int points = int(lensData(at + 5));
    float radius = lensData(at + 3);
    float best = 1e30;
    int bestSeg = seg;
    grad = vec3(0.0, 1.0, 0.0);
    axis = vec3(1.0, 0.0, 0.0);
    tilt = 1.0;
    for (int d = -1; d <= 1; d += 1) {
        int k = seg + d;
        if (k < 0 || k > points - 2) continue;
        vec4 a0 = tube_point(at, k);
        vec4 a1 = tube_point(at, k + 1);
        vec3 v = a1.xyz - a0.xyz;
        float u = clamp(dot(x - a0.xyz, v) / max(dot(v, v), 1e-9), 0.0, 1.0);
        vec3 off = x - a0.xyz - v * u;
        float rho = length(off);
        if (rho < best) {
            best = rho;
            bestSeg = k;
            grad = off / max(rho, 1e-6) / radius;
            axis = normalize(v);
            tilt = mix(a0.w, a1.w, u);
        }
    }
    seg = bestSeg;
    return best / radius;
}

// Light at [x] with momentum [p]: the way it goes (dH/dp), and dp/dlambda.
vec3 tube_flow(int at, vec3 x, vec3 p, inout int seg, out vec3 dp) {
    vec3 grad;
    vec3 axis;
    float tilt;
    float s = tube_where(at, x, seg, grad, axis, tilt);
    float rate;
    float f = lensWarpProfile(s, lensData(at + 7), 0.0, rate);
    int kind = int(lensData(at + 6));
    float strength = lensData(at + 4);
    if (kind == WARP_KRASNIKOV) strength = tilt;
    vec3 dg;
    vec3 g = lensWarpMetric(kind, f, strength, dg);
    float dHdf;
    vec3 flow = lensWarpFlow(g, dg, axis, p, dHdf);
    dp = -dHdf * rate * grad;
    return flow;
}

void tube_solve(int at, int globals, inout LensRay ray) {
    vec3 tint = lensVec3(at);
    float radius = lensData(at + 3);
    float strength = lensData(at + 4);
    int points = int(lensData(at + 5));
    float sigma = lensData(at + 7);
    vec2 band = lensWarpBand(sigma, 0.0);
    vec3 from = ray.eye;
    vec3 dir = ray.dir;
    float bestRim = 0.0;
    float bestT = 0.0;
    // The stretch whose field the line meets first, and where (0: it starts in it).
    int first = -1;
    float tEnter = 1e30;
    for (int k = 0; k < points - 1; k++) {
        vec3 p0 = tube_point(at, k).xyz;
        vec3 v = tube_point(at, k + 1).xyz - p0;
        float vv = max(dot(v, v), 1e-9);
        vec3 w0 = from - p0;
        if (length(w0 - v * clamp(dot(w0, v) / vv, 0.0, 1.0)) < radius * band.y) {
            first = k;
            tEnter = 0.0;
        }
        // The line's and the spine's nearest points: on the line at sc (ahead), on the spine at tc (within it).
        float rv = dot(dir, v);
        float den = vv - rv * rv;
        float tc = 0.0;
        if (den > 1e-9) tc = (dot(v, w0) - rv * dot(dir, w0)) / den;
        tc = clamp(tc, 0.0, 1.0);
        float sc = max(dot(p0 + v * tc - from, dir), 0.0);
        tc = clamp(dot(from + dir * sc - p0, v) / vv, 0.0, 1.0);
        float gap = length(from + dir * sc - p0 - v * tc);
        if (gap >= max(HALO, band.y) * radius) continue;
        float tIn = lensCapsule(from, dir, p0, p0 + v, radius * band.y);
        if (tIn > 0.0 && tIn < tEnter) {
            tEnter = tIn;
            first = k;
        }
        if (ray.sceneAt < sc - radius) continue;
        float rim = wallGlow(gap / radius);
        if (rim <= bestRim) continue;
        bestRim = rim;
        bestT = sc;
    }
    if (bestRim > 0.0 && LensStylized == 1) {
        // (Its glow isn't strictly real: stylized only.)
        float shimmer = 0.75 + 0.25 * valueNoise(vec2(bestT * 0.5, LensTime * 2.0));
        lensGlow(ray, tint * (0.12 + 0.4 * (1.0 - exp(-0.5 * abs(strength)))) * bestRim * shimmer);
    }
    if (first < 0 || ray.sceneAt < tEnter) return;
    int seg = first;
    vec3 x = from + dir * tEnter;
    vec3 p = dir;
    if (tEnter <= 0.0) {
        // (Seen from inside its field: the camera's light, as there: carried along a warp tube, standing in a Krasnikov one.)
        vec3 grad;
        vec3 axis;
        float tilt;
        float s = tube_where(at, x, seg, grad, axis, tilt);
        int kind = int(lensData(at + 6));
        float k = strength;
        if (kind == WARP_KRASNIKOV) k = tilt;
        float rate;
        vec3 dg;
        p = lensWarpSeen(lensWarpMetric(kind, lensWarpProfile(s, sigma, 0.0, rate), k, dg), axis, dir, kind == WARP_KRASNIKOV);
    }
    // A step's about its wall's thickness.
    float ds = radius * (band.y - band.x) / 8.0;
    bool gone = false;
    bool met = false;
    bool horizon = false;
    bool wasPast = false;
    vec3 hit = x;
    // (At most 64 steps through its wall, and its stretches' insides crossed, one jump each, along it.)
    int steps = 0;
    for (int i = 0; i < lensLoops(160); i++) {
        if (steps >= 64) break;
        vec3 grad;
        vec3 axis;
        float tilt;
        float s = tube_where(at, x, seg, grad, axis, tilt);
        vec3 before = x;
        // (Out of its field heading away (past its first step): gone.)
        if (s >= band.y && i > 0) {
            gone = true;
            break;
        }
        if (s <= band.x) {
            // Its uniform inside: straight across this stretch, to its band again (or the next stretch's).
            vec3 dp;
            vec3 u = normalize(tube_flow(at, x, p, seg, dp));
            vec3 p0 = tube_point(at, seg).xyz;
            vec3 p1 = tube_point(at, seg + 1).xyz;
            float far = 2.0 * (length(p1 - p0) + 2.0 * radius);
            float back = lensCapsule(x + u * far, -u, p0, p1, radius * band.x);
            x += u * (max(far - max(back, 0.0), 0.0) + 1e-3 * ds);
        } else {
            // Through its wall: a step of RK4 along Hamilton's equations.
            steps += 1;
            vec3 dp1;
            vec3 dx1 = tube_flow(at, x, p, seg, dp1);
            float h = ds / max(length(dx1), 1e-6);
            vec3 dp2;
            vec3 dx2 = tube_flow(at, x + 0.5 * h * dx1, p + 0.5 * h * dp1, seg, dp2);
            vec3 dp3;
            vec3 dx3 = tube_flow(at, x + 0.5 * h * dx2, p + 0.5 * h * dp2, seg, dp3);
            vec3 dp4;
            vec3 dx4 = tube_flow(at, x + h * dx3, p + h * dp3, seg, dp4);
            x += h / 6.0 * (dx1 + 2.0 * dx2 + 2.0 * dx3 + dx4);
            p += h / 6.0 * (dp1 + 2.0 * dp2 + 2.0 * dp3 + dp4);
        }
        // (Run off to a horizon: its momentum without bound.)
        if (dot(p, p) > 1e6) {
            horizon = true;
            break;
        }
        if (lensMeets(before, x, wasPast, hit)) {
            met = true;
            break;
        }
    }
    if (met) {
        lensLook(ray, tEnter, LOOK_POINT, -1, hit, dir);
        return;
    }
    if (horizon) {
        // (From a horizon: nothing of outside reaches the camera that way.)
        lensView(ray, vec3(0.0), tEnter);
        return;
    }
    // (Not out of it after every step (carried along its wall, round it): on from there, its momentum's way, near
    // enough the way it's going.)
    vec3 onward = normalize(p);
    float shifted = length(cross(x - from, dir)) / max(length(x - from), 1e-6);
    if (acos(clamp(dot(onward, dir), -1.0, 1.0)) < ray.least && shifted < ray.least) return;
    if (ray.mayGoOn) lensOnward(ray, at, tEnter, x, onward);
    else lensLook(ray, tEnter, LOOK_NEAR, -1, x, onward);
}
