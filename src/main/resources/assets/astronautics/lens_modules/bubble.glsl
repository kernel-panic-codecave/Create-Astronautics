// A warp bubble (BubbleModule), alone: Alcubierre's, its wall as soft as the mod has it (physics-core's WarpBubble,
// CompactWarpBubble), light through it as Hamilton has it (lens_core's lensWarp*): straight to its wall, stepped through
// it (RK4), straight across its uniform inside, stepped out again (or turned back, a few times at most), and on from
// where it leaves (lensOnward); seen from inside it, from the camera. What's drawn along its way (a ship inside) is met
// there. Its wall glowing toward its outline as seen edge-on (wallGlow), blue ahead and red behind, in the stylized look
// only.
//
// Its record: 0 centre, 3 speed (of c, signed), 4 its axes over their lengths squared (3 x 3), 13 the way it pushes,
// 16 its flat inside's radius (0: a tanh wall), 17 its wall's sharpness.

// [p] (from the camera) in its unit sphere's frame.
vec3 bubble_unit(int at, vec3 p) {
    vec3 rel = p - lensVec3(at);
    return vec3(dot(rel, lensVec3(at + 4)), dot(rel, lensVec3(at + 7)), dot(rel, lensVec3(at + 10)));
}

// Where along [dir] from [from] the line leaves its sphere of (unit-frame) radius [r]: -1 if it never meets it.
float bubble_leaves(int at, vec3 from, vec3 dir, float r) {
    vec3 u = bubble_unit(at, from);
    vec3 d = bubble_unit(at, from + dir) - u;
    float qa = dot(d, d);
    float qb = dot(u, d);
    float disc = qb * qb - qa * (dot(u, u) - r * r);
    if (disc < 0.0) return -1.0;
    return (-qb + sqrt(disc)) / qa;
}

// Light at [x] with momentum [p]: the way it goes (dH/dp), and dp/dlambda.
vec3 bubble_flow(int at, vec3 x, vec3 p, out vec3 dp) {
    vec3 u = bubble_unit(at, x);
    float s = max(length(u), 1e-6);
    vec3 grad = (lensVec3(at + 4) * u.x + lensVec3(at + 7) * u.y + lensVec3(at + 10) * u.z) / s;
    float rate;
    float f = lensWarpProfile(s, lensData(at + 17), lensData(at + 16), rate);
    vec3 dg;
    vec3 g = lensWarpMetric(WARP_ALCUBIERRE, f, lensData(at + 3), dg);
    float dHdf;
    vec3 flow = lensWarpFlow(g, dg, normalize(lensVec3(at + 13)), p, dHdf);
    dp = -dHdf * rate * grad;
    return flow;
}

void bubble_solve(int at, int globals, inout LensRay ray) {
    vec3 from = ray.eye;
    vec3 dir = ray.dir;
    // In the unit sphere's frame: the line from unitFrom along unitRay.
    vec3 unitFrom = bubble_unit(at, from);
    vec3 unitRay = bubble_unit(at, from + dir) - unitFrom;
    float qa = dot(unitRay, unitRay);
    float qb = dot(unitFrom, unitRay);
    float inner = lensData(at + 16);
    float sigma = lensData(at + 17);
    vec2 band = lensWarpBand(sigma, inner);
    if (LensStylized == 1) {
        // (Its glow isn't strictly real: stylized only.)
        float tMiddle = -qb / qa;
        float q = length(unitFrom + unitRay * max(tMiddle, 0.0));
        if (tMiddle > 0.0 && q < HALO && ray.sceneAt > tMiddle) {
            float speed = 1.0 - exp(-abs(lensData(at + 3)));
            vec3 wall = unitFrom + unitRay * tMiddle;
            vec3 way3 = lensVec3(at + 13);
            vec3 way = normalize(vec3(dot(way3, lensVec3(at + 4)), dot(way3, lensVec3(at + 7)), dot(way3, lensVec3(at + 10))));
            float ahead = dot(normalize(wall + vec3(1e-6)), way);
            vec3 tint = mix(vec3(1.0, 0.35, 0.15), vec3(0.3, 0.6, 1.0), 0.5 + 0.5 * ahead);
            float shimmer = 0.7 + 0.3 * valueNoise(vec2(atan(wall.y, wall.x) * 5.0, wall.z * 5.0 + LensTime * 1.5));
            lensGlow(ray, tint * wallGlow(q) * shimmer * (0.12 + 0.4 * speed));
        }
    }
    // Where its field starts along the line (the band's outside); none, or behind, or behind what's drawn: nothing.
    float disc = qb * qb - qa * (dot(unitFrom, unitFrom) - band.y * band.y);
    if (disc <= 0.0) return;
    float tFar = (-qb + sqrt(disc)) / qa;
    if (tFar <= 0.0) return;
    float tEnter = max((-qb - sqrt(disc)) / qa, 0.0);
    if (ray.sceneAt < tEnter) return;
    vec3 x = from + dir * tEnter;
    vec3 p = dir;
    vec3 a = normalize(lensVec3(at + 13));
    float v = lensData(at + 3);
    if (tEnter <= 0.0) {
        // (Seen from inside its field: the camera's light, as there.)
        float rate;
        vec3 dg;
        p = lensWarpSeen(lensWarpMetric(WARP_ALCUBIERRE, lensWarpProfile(length(unitFrom), sigma, inner, rate), v, dg), a, dir, false);
    }
    // Its scale: a step's about its wall's thickness (its shortest axis over its sharpness), in blocks.
    float shortest = 1.0 / max(max(length(lensVec3(at + 4)), length(lensVec3(at + 7))), length(lensVec3(at + 10)));
    float ds = shortest * (band.y - band.x) / 8.0;
    bool gone = false;
    bool met = false;
    bool horizon = false;
    bool wasPast = false;
    vec3 hit = x;
    // (At most 64 steps through its wall, and a few jumps across its inside.)
    int steps = 0;
    for (int i = 0; i < lensLoops(80); i++) {
        if (steps >= 64) break;
        float s = length(bubble_unit(at, x));
        vec3 before = x;
        if (s >= band.y) {
            // (Out of its field: gone, if it's heading away; else on to its band, straight.)
            float back = bubble_leaves(at, x, normalize(p), band.y);
            if (i > 0 || back <= 1e-4) {
                gone = true;
                break;
            }
        }
        if (s <= band.x) {
            // Its uniform inside: straight across, to its band again.
            vec3 dp;
            vec3 u = normalize(bubble_flow(at, x, p, dp));
            x += u * (max(bubble_leaves(at, x, u, band.x), 0.0) + 1e-3 * ds);
        } else {
            // Through its wall: a step of RK4 along Hamilton's equations, its length ds whatever the momentum.
            steps += 1;
            vec3 dp1;
            vec3 dx1 = bubble_flow(at, x, p, dp1);
            float h = ds / max(length(dx1), 1e-6);
            vec3 dp2;
            vec3 dx2 = bubble_flow(at, x + 0.5 * h * dx1, p + 0.5 * h * dp1, dp2);
            vec3 dp3;
            vec3 dx3 = bubble_flow(at, x + 0.5 * h * dx2, p + 0.5 * h * dp2, dp3);
            vec3 dp4;
            vec3 dx4 = bubble_flow(at, x + h * dx3, p + h * dp3, dp4);
            x += h / 6.0 * (dx1 + 2.0 * dx2 + 2.0 * dx3 + dx4);
            p += h / 6.0 * (dp1 + 2.0 * dp2 + 2.0 * dp3 + dp4);
        }
        // (Run off to a horizon: its momentum without bound.)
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
    // Out where it was going in, near enough: as drawn.
    vec3 onward = normalize(p);
    float shifted = length(cross(x - from, dir)) / max(length(x - from), 1e-6);
    if (acos(clamp(dot(onward, dir), -1.0, 1.0)) < ray.least && shifted < ray.least) return;
    if (ray.mayGoOn) lensOnward(ray, at, tEnter, x, onward);
    else lensLook(ray, tEnter, LOOK_NEAR, -1, x, onward);
}
