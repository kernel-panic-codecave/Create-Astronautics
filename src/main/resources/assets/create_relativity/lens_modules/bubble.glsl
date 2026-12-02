// A warp bubble (BubbleModule), alone: ray and ellipsoid met in its unit sphere's frame; its wall glowing toward its
// outline as seen edge-on (wallGlow), blue ahead and red behind by its speed; what's seen through it bent a little
// outward. Its record: 0 centre, 3 speed, 4 its axes over their lengths squared (3 x 3), 13 the way it moves.

void bubble_solve(int at, int globals, inout LensRay ray) {
    vec3 centre = lensVec3(at);
    vec3 a0 = lensVec3(at + 4);
    vec3 a1 = lensVec3(at + 7);
    vec3 a2 = lensVec3(at + 10);
    vec3 from = ray.eye;
    vec3 dir = ray.dir;
    // In the unit sphere's frame: the line from unitFrom along unitRay.
    vec3 rel = from - centre;
    vec3 unitFrom = vec3(dot(rel, a0), dot(rel, a1), dot(rel, a2));
    vec3 unitRay = vec3(dot(dir, a0), dot(dir, a1), dot(dir, a2));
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
    float speed = 1.0 - exp(-abs(lensData(at + 3)));
    vec3 wall = unitFrom + unitRay * tWall;
    vec3 way3 = lensVec3(at + 13);
    vec3 way = normalize(vec3(dot(way3, a0), dot(way3, a1), dot(way3, a2)));
    float ahead = dot(normalize(wall), way);
    vec3 tint = mix(vec3(1.0, 0.35, 0.15), vec3(0.3, 0.6, 1.0), 0.5 + 0.5 * ahead);
    float shimmer = 0.7 + 0.3 * valueNoise(vec2(atan(wall.y, wall.x) * 5.0, wall.z * 5.0 + LensTime * 1.5));
    // (Its glow isn't strictly real: stylized only.)
    if (LensStylized == 1) lensGlow(ray, tint * wallGlow(q) * shimmer * (0.12 + 0.4 * speed));
    float bend = 0.06 * speed * q * sqrt(max(1.0 - q * q, 0.0));
    if (q < 1.0 && bend > ray.least) {
        vec3 near = from + dir * dot(centre - from, dir);
        vec3 off = near - centre;
        float b = length(off);
        if (b > 1e-6) lensBend(ray, off / b, bend, near);
    }
}
