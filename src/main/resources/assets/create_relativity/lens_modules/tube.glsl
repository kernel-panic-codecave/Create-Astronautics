// A tube (TubeModule: warp, Krasnikov), alone: each stretch of its spine a capsule; the strongest edge-on glow along
// its walls (wallGlow) in its tint, what's seen through bent a little outward from the spine. Its record: 0 tint,
// 3 radius, 4 strength, 5 how many points, 6 the points.

void tube_solve(int at, int globals, inout LensRay ray) {
    vec3 tint = lensVec3(at);
    float radius = lensData(at + 3);
    float strength = 1.0 - exp(-0.5 * lensData(at + 4));
    int points = int(lensData(at + 5));
    vec3 from = ray.eye;
    vec3 dir = ray.dir;
    float bestRim = 0.0;
    vec3 bestOut = vec3(0.0);
    vec3 bestNear = vec3(0.0);
    float bestQ = 0.0;
    float bestT = 0.0;
    for (int k = 0; k < points - 1; k++) {
        vec3 p0 = lensVec3(at + 6 + 3 * k);
        vec3 v = lensVec3(at + 9 + 3 * k) - p0;
        float vv = max(dot(v, v), 1e-9);
        vec3 w0 = from - p0;
        // The line's and the spine's nearest points: on the line at sc (ahead), on the spine at tc (within it).
        float rv = dot(dir, v);
        float den = vv - rv * rv;
        float tc = 0.0;
        if (den > 1e-9) tc = (dot(v, w0) - rv * dot(dir, w0)) / den;
        tc = clamp(tc, 0.0, 1.0);
        float sc = max(dot(p0 + v * tc - from, dir), 0.0);
        tc = clamp(dot(from + dir * sc - p0, v) / vv, 0.0, 1.0);
        vec3 onLine = from + dir * sc;
        vec3 onSpine = p0 + v * tc;
        float gap = length(onLine - onSpine);
        if (gap >= HALO * radius) continue;
        if (ray.sceneAt < sc - radius) continue;
        float q = gap / radius;
        float rim = wallGlow(q);
        if (rim <= bestRim) continue;
        bestRim = rim;
        bestOut = vec3(0.0);
        if (gap > 1e-6) bestOut = (onLine - onSpine) / gap;
        bestNear = onLine;
        bestQ = q;
        bestT = sc;
    }
    if (bestRim <= 0.0) return;
    float shimmer = 0.75 + 0.25 * valueNoise(vec2(bestT * 0.5, LensTime * 2.0));
    // (Its glow isn't strictly real: stylized only.)
    if (LensStylized == 1) lensGlow(ray, tint * (0.12 + 0.4 * strength) * bestRim * shimmer);
    float bend = 0.015 * strength * bestQ * sqrt(max(1.0 - bestQ * bestQ, 0.0)) * step(bestQ, 1.0);
    if (bend > ray.least && length(bestOut) > 0.5) lensBend(ray, bestOut, bend, bestNear);
}
