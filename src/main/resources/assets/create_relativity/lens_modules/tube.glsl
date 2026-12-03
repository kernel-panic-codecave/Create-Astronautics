// A tube (TubeModule: warp, Krasnikov), alone: each stretch of its spine a capsule, its wall made sharp (physics-core's
// WarpTubeSegment, KrasnikovSegment), so light through it exactly, as through a bubble (bubble.glsl, lensCross): in
// through the wall of the stretch it meets first, straight across it, out (or back off the wall inside, a few times at
// most); inside a warp tube space carried along its spine t at its speed v (g^tt -1, g^ti -v t, g^ij delta - v^2 t t),
// inside a Krasnikov tube light's cones tipped along it by its tilt k there (g^tt -4k/(1+k)^2, g^ti -2(1-k)/(1+k)^2 t,
// g^ij delta + (4/(1+k)^2 - 1) t t). The strongest edge-on glow along its walls (wallGlow) in its tint, stylized only.
//
// Its record: 0 tint, 3 radius, 4 strength (a warp tube's speed, signed; a Krasnikov tube's k), 5 how many points,
// 6 its kind (0 warp, 1 Krasnikov), 7 the points (each 3, and its tilt).

// Point [k]'s place and tilt.
vec4 tube_point(int at, int k) {
    return vec4(lensVec3(at + 7 + 4 * k), lensData(at + 10 + 4 * k));
}

// Stretch [k]'s wall's outward normal at [p] (on it).
vec3 tube_normal(vec3 p, vec3 p0, vec3 p1) {
    vec3 v = p1 - p0;
    float u = clamp(dot(p - p0, v) / max(dot(v, v), 1e-9), 0.0, 1.0);
    return normalize(p - p0 - v * u);
}

// Where along [dir] from [from] (on or inside stretch [p0]-[p1]) the line leaves it: from past it, back.
float tube_leaves(vec3 from, vec3 dir, vec3 p0, vec3 p1, float radius) {
    float far = 2.0 * (length(p1 - p0) + 2.0 * radius);
    float back = lensCapsule(from + dir * far, -dir, p0, p1, radius);
    return max(far - max(back, 0.0), 0.0);
}

void tube_solve(int at, int globals, inout LensRay ray) {
    vec3 tint = lensVec3(at);
    float radius = lensData(at + 3);
    float strength = lensData(at + 4);
    int points = int(lensData(at + 5));
    int kind = int(lensData(at + 6));
    vec3 from = ray.eye;
    vec3 dir = ray.dir;
    float bestRim = 0.0;
    float bestT = 0.0;
    // The stretch it meets first, and where (none if it starts inside one).
    int first = -1;
    float tFirst = 1e30;
    bool within = false;
    for (int k = 0; k < points - 1; k++) {
        vec3 p0 = tube_point(at, k).xyz;
        vec3 v = tube_point(at, k + 1).xyz - p0;
        float vv = max(dot(v, v), 1e-9);
        vec3 w0 = from - p0;
        if (length(w0 - v * clamp(dot(w0, v) / vv, 0.0, 1.0)) < radius) within = true;
        // The line's and the spine's nearest points: on the line at sc (ahead), on the spine at tc (within it).
        float rv = dot(dir, v);
        float den = vv - rv * rv;
        float tc = 0.0;
        if (den > 1e-9) tc = (dot(v, w0) - rv * dot(dir, w0)) / den;
        tc = clamp(tc, 0.0, 1.0);
        float sc = max(dot(p0 + v * tc - from, dir), 0.0);
        tc = clamp(dot(from + dir * sc - p0, v) / vv, 0.0, 1.0);
        float gap = length(from + dir * sc - p0 - v * tc);
        if (gap >= HALO * radius) continue;
        if (ray.sceneAt < sc - radius) continue;
        float tIn = lensCapsule(from, dir, p0, p0 + v, radius);
        if (tIn > 0.0 && tIn < tFirst) {
            tFirst = tIn;
            first = k;
        }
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
    // Through it (from outside: from inside, the view's as it is).
    if (within || first < 0 || ray.sceneAt < tFirst) return;
    vec4 a0 = tube_point(at, first);
    vec4 a1 = tube_point(at, first + 1);
    vec3 p0 = a0.xyz;
    vec3 p1 = a1.xyz;
    vec3 axis = normalize(p1 - p0);
    vec3 enter = from + dir * tFirst;
    // Its inside there, followed back (time turned round: g^ti's sign).
    float tt = -1.0;
    vec3 ti = strength * axis;
    float c = -strength * strength;
    if (kind == 1) {
        float k = mix(a0.w, a1.w, clamp(dot(enter - p0, p1 - p0) / max(dot(p1 - p0, p1 - p0), 1e-9), 0.0, 1.0));
        float q = 1.0 / ((1.0 + k) * (1.0 + k));
        tt = -4.0 * k * q;
        ti = 2.0 * (1.0 - k) * q * axis;
        c = 4.0 * q - 1.0;
    }
    // Across its wall, a crossing at a time: in (the first), then out, or back in off it inside, a few times at most.
    // (One crossing in the loop, not one before it and one in it: each is a lensWall, and each copy costs registers.)
    vec3 here = from + dir * tFirst;
    vec3 p = dir;
    bool inside = false;
    bool gone = false;
    for (int k = 0; k < lensLoops(5); k++) {
        vec3 m = tube_normal(here, p0, p1);
        // (A horizon in the wall: what's seen that way comes from it. Black.)
        int wall = lensWall(p, m, ti, axis, c, !inside);
        if (wall == WALL_HORIZON) break;
        // (Into the side it's going to: its inside going in, flat going out.)
        float mtt = tt;
        vec3 mti = ti;
        float mc = c;
        if (inside) {
            mtt = -1.0;
            mti = vec3(0.0);
            mc = 0.0;
        }
        vec3 next;
        bool crossed = wall == WALL_THROUGH && lensCross(p, m, mtt, mti, axis, mc, !inside, next);
        if (crossed && inside) {
            p = next;
            gone = true;
            break;
        }
        if (crossed) {
            p = next;
            inside = true;
            // (Something of the frame's inside it: along the way light goes in, from where it does.)
            if (ray.sceneAt < tFirst + tube_leaves(enter, dir, p0, p1, radius)) {
                lensLook(ray, tFirst, LOOK_NEAR, -1, here, lensVelocity(p, ti, axis, c));
                return;
            }
        } else if (!inside) {
            // (Turned back off it going in: reflected, outside.)
            p = reflect(p, m);
            gone = true;
            break;
        } else {
            // (Turned back off it inside: in again, the other root.)
            if (!lensCross(p, m, tt, ti, axis, c, true, next)) break;
            p = next;
        }
        vec3 way = lensVelocity(p, ti, axis, c);
        here += way * tube_leaves(here, way, p0, p1, radius);
    }
    if (!gone) {
        // (Kept in, or from a horizon: nothing of outside reaches the camera that way.)
        lensView(ray, vec3(0.0), tFirst);
        return;
    }
    vec3 onward = normalize(p);
    float shifted = length(cross(here - from, dir)) / max(length(here - from), 1e-6);
    if (acos(clamp(dot(onward, dir), -1.0, 1.0)) < ray.least && shifted < ray.least) return;
    if (ray.mayGoOn) lensOnward(ray, at, tFirst, here, onward);
    else lensLook(ray, tFirst, LOOK_NEAR, -1, here, onward);
}
