// A warp bubble (BubbleModule), alone: Alcubierre's, its wall made sharp (physics-core's WarpBubble), so light through
// it exactly: inside, space carried along at its speed v the way it pushes, n (g^tt -1, g^ti -v n, g^ij delta - v^2 n n),
// light's refracted going in through the wall (lensCross), straight across, and refracted out (or turned back off the
// wall inside, a few times at most): out parallel to where it went in, but shifted, and turned where the wall's curved.
// What's past it is seen from where light leaves, the way it goes on (lensOnward); something inside it (the frame's,
// along the line of sight, before its far wall), along the way light goes in. Its wall glowing toward its outline as
// seen edge-on (wallGlow), blue ahead and red behind, in the stylized look only.
//
// Its record: 0 centre, 3 speed (of c, signed), 4 its axes over their lengths squared (3 x 3), 13 the way it pushes.

// [p] (from the camera) in its unit sphere's frame.
vec3 bubble_unit(int at, vec3 p) {
    vec3 rel = p - lensVec3(at);
    return vec3(dot(rel, lensVec3(at + 4)), dot(rel, lensVec3(at + 7)), dot(rel, lensVec3(at + 10)));
}

// Where along [dir] from [from] (on or inside its wall) the line leaves it.
float bubble_leaves(int at, vec3 from, vec3 dir) {
    vec3 u = bubble_unit(at, from);
    vec3 d = bubble_unit(at, from + dir) - u;
    float qa = dot(d, d);
    float qb = dot(u, d);
    float qc = dot(u, u) - 1.0;
    return (-qb + sqrt(max(qb * qb - qa * qc, 0.0))) / qa;
}

// Its wall's outward normal at [p] (on it): its unit sphere's, s^2's gradient back in the world.
vec3 bubble_normal(int at, vec3 p) {
    vec3 u = bubble_unit(at, p);
    return normalize(lensVec3(at + 4) * u.x + lensVec3(at + 7) * u.y + lensVec3(at + 10) * u.z);
}

void bubble_solve(int at, int globals, inout LensRay ray) {
    vec3 centre = lensVec3(at);
    vec3 from = ray.eye;
    vec3 dir = ray.dir;
    // In the unit sphere's frame: the line from unitFrom along unitRay.
    vec3 unitFrom = bubble_unit(at, from);
    vec3 unitRay = bubble_unit(at, from + dir) - unitFrom;
    float qa = dot(unitRay, unitRay);
    float qb = dot(unitFrom, unitRay);
    // How near the line passes its middle (0) to grazing its wall (1), or past it.
    float tMiddle = -qb / qa;
    if (tMiddle <= 0.0) return;
    float q = length(unitFrom + unitRay * tMiddle);
    if (q >= HALO) return;
    float disc = qb * qb - qa * (dot(unitFrom, unitFrom) - 1.0);
    float root = sqrt(max(disc, 0.0));
    float t1 = (-qb - root) / qa;
    float t2 = (-qb + root) / qa;
    // (Where it meets the wall, along the line (blocks: the line's unit); grazing past it, the nearest point.)
    float tWall = tMiddle;
    if (disc > 0.0) {
        tWall = t2;
        if (t1 > 0.0) tWall = t1;
    }
    if (ray.sceneAt < tWall) return;
    float v = lensData(at + 3);
    vec3 n = normalize(lensVec3(at + 13));
    if (LensStylized == 1) {
        // (Its glow isn't strictly real: stylized only.)
        float speed = 1.0 - exp(-abs(v));
        vec3 wall = unitFrom + unitRay * tWall;
        vec3 way3 = lensVec3(at + 13);
        vec3 way = normalize(vec3(dot(way3, lensVec3(at + 4)), dot(way3, lensVec3(at + 7)), dot(way3, lensVec3(at + 10))));
        float ahead = dot(normalize(wall), way);
        vec3 tint = mix(vec3(1.0, 0.35, 0.15), vec3(0.3, 0.6, 1.0), 0.5 + 0.5 * ahead);
        float shimmer = 0.7 + 0.3 * valueNoise(vec2(atan(wall.y, wall.x) * 5.0, wall.z * 5.0 + LensTime * 1.5));
        lensGlow(ray, tint * wallGlow(q) * shimmer * (0.12 + 0.4 * speed));
    }
    // Through it (from outside: from inside, the crew's view's as it is).
    if (disc <= 0.0 || t1 <= 0.0) return;
    // Its inside, followed back (time turned round: g^ti +v n).
    vec3 ti = v * n;
    float c = -v * v;
    // Across its wall, a crossing at a time: in (the first), then out, or back in off it inside, a few times at most.
    // (One crossing in the loop, not one before it and one in it: each is a lensWall, and each copy costs registers.)
    vec3 here = from + dir * t1;
    vec3 p = dir;
    bool inside = false;
    bool gone = false;
    for (int k = 0; k < lensLoops(5); k++) {
        vec3 m = bubble_normal(at, here);
        // (A horizon in the wall: what's seen that way comes from it. Black.)
        int wall = lensWall(p, m, ti, n, c, !inside);
        if (wall == WALL_HORIZON) break;
        // (Into the side it's going to: its inside going in, flat going out.)
        float mtt = -1.0;
        vec3 mti = ti;
        float mc = c;
        if (inside) {
            mtt = -1.0;
            mti = vec3(0.0);
            mc = 0.0;
        }
        vec3 next;
        bool crossed = wall == WALL_THROUGH && lensCross(p, m, mtt, mti, n, mc, !inside, next);
        if (crossed && inside) {
            p = next;
            gone = true;
            break;
        }
        if (crossed) {
            p = next;
            inside = true;
            // (Something of the frame's inside it: along the way light goes in, from where it does.)
            if (ray.sceneAt < t2) {
                lensLook(ray, t1, LOOK_NEAR, -1, here, lensVelocity(p, ti, n, c));
                return;
            }
        } else if (!inside) {
            // (Turned back off it going in: reflected, outside.)
            p = reflect(p, m);
            gone = true;
            break;
        } else {
            // (Turned back off it inside: in again, the other root.)
            if (!lensCross(p, m, -1.0, ti, n, c, true, next)) break;
            p = next;
        }
        vec3 way = lensVelocity(p, ti, n, c);
        here += way * bubble_leaves(at, here, way);
    }
    if (!gone) {
        // (Kept in, or from a horizon: nothing of outside reaches the camera that way.)
        lensView(ray, vec3(0.0), t1);
        return;
    }
    // Out where it was going in, near enough (slow, or square to its push): as drawn.
    vec3 onward = normalize(p);
    float shifted = length(cross(here - from, dir)) / max(length(here - from), 1e-6);
    if (acos(clamp(dot(onward, dir), -1.0, 1.0)) < ray.least && shifted < ray.least) return;
    if (ray.mayGoOn) lensOnward(ray, at, t1, here, onward);
    else lensLook(ray, t1, LOOK_NEAR, -1, here, onward);
}
