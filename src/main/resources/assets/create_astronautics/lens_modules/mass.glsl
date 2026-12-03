// A weak-field mass (MassModule), alone: light bent 4M/b (softened inside the body) toward it, away from a negative
// one; the share of it picked up before the frame's met. Its record: 0 centre, 3 mass, 4 softening.

void mass_solve(int at, int globals, inout LensRay ray) {
    vec3 centre = lensVec3(at);
    float m = lensData(at + 3);
    float soft = lensData(at + 4);
    float t0 = dot(centre - ray.eye, ray.dir);
    float tEnd = min(ray.sceneAt, 1e6);
    if (tEnd <= 0.0) return;
    vec3 off = ray.eye + ray.dir * t0 - centre;
    float b = length(off);
    float bend = 4.0 * m * b / (b * b + soft * soft) * clamp(massShare(-t0, tEnd - t0, max(b, soft)), 0.0, 1.0);
    if (abs(bend) < ray.least || b < 1e-6) return;
    lensBend(ray, -off / b, bend, ray.eye + ray.dir * clamp(t0 + pivotAlong(-t0, tEnd - t0, max(b, soft)), 0.0, tEnd));
}
