// A star nearly as small as its horizon, a neutron star (CompactModule): light bent round it, by Schwarzschild's bending
// in powers of M/b, the fifth fitted for all past it (at its edge, the most bent, within 0.02 of 1.21 radians), and its surface, seen a good way round its
// far side: from where light leaves it at angle a from straight up, the place it left is psi round from the one under the
// camera, 1 - cos a = (1 - cos psi) (1 - r_s/R) (Beloborodov's, true to a hundredth from 2 r_s out). Its poles shine
// hotter; round it, its glare, its beams (a pulsar's) and its field's loops (a magnetar's).
//
// Its record: 0 centre, 3 M, 4 radius, 5 colour, 8 the way its magnetic pole points, 11 how bright its glare is, 12 how wide (radians),
// 13 its beams: how bright, 14 how long, 15 how wide for each block out; 16 its field's loops: how bright, 17 how far out.

void compact_solve(int at, int globals, inout LensRay ray) {
    vec3 centre = lensVec3(at);
    float m = lensData(at + 3);
    float size = lensData(at + 4);
    vec3 colour = lensVec3(at + 5);
    vec3 toward = centre - ray.eye;
    float far = length(toward);
    // (Something of the frame's before it: that's all that's seen.)
    if (ray.sceneAt < far) return;
    float t0 = dot(toward, ray.dir);
    vec3 off = ray.dir * t0 - toward;
    float b = length(off);
    float inside = 1.0 - 2.0 * m / size;
    float edge = size / sqrt(inside);
    float soft = far * pixelAngle();
    if (t0 > 0.0) {
        float wide = lensData(at + 12);
        float round = b / (far * wide);
        float glare = exp(-6.0 * round * round) + 0.6 * exp(-40.0 * round * round);
        if (glare > 0.002) lensGlow(ray, colour * glare * lensData(at + 11));
        float beams = lensData(at + 13);
        if (beams > 0.0) {
            float along;
            float light = beam_light(ray.dir, toward, lensVec3(at + 8), lensData(at + 14), size + soft, lensData(at + 15), along);
            lensGlow(ray, mix(colour, vec3(0.55, 0.7, 1.0), 0.6) * light * beams);
        }
        float loops = lensData(at + 16);
        if (loops > 0.0) {
            // (Its field's lines, a dipole's, r = L sin^2: which one passes where the line of sight's nearest it, in shells.)
            vec3 pole = lensVec3(at + 8);
            float up = dot(off, pole) / max(b, 1e-6);
            float line = b / max(1.0 - up * up, 1e-3) / lensData(at + 17);
            float shells = 0.5 + 0.5 * cos(line * 18.85);
            float light = pow(shells, 6.0) * smoothstep(1.1, 0.9, line) * smoothstep(edge, 3.0 * edge, b);
            lensGlow(ray, vec3(0.65, 0.35, 1.0) * light * loops);
        }
        if (b < edge + soft) {
            float s = min(b / edge, 1.0);
            float up = sqrt(1.0 - s * s);
            float c = 1.0 - (1.0 - up) / inside;
            vec3 out_ = -toward / far * c;
            if (b > 1e-6) out_ += off / b * sqrt(max(1.0 - c * c, 0.0));
            float pole = smoothstep(0.93, 0.97, abs(dot(out_, lensVec3(at + 8))));
            vec3 seen = mix(colour * 0.8, vec3(1.0), pole) * (0.45 + 0.55 * up);
            lensEmit(ray, seen, clamp((edge + soft - b) / (2.0 * soft), 0.0, 1.0), far);
        }
    }
    float x = m / max(b, edge);
    float bend = x * (4.0 + x * (11.781 + x * (42.667 + x * (170.09 + x * 1900.0)))) * clamp(massShare(-t0, 1e6, max(b, edge)), 0.0, 1.0);
    if (bend < ray.least || b < 1e-6) return;
    lensBend(ray, -off / b, bend, ray.eye + ray.dir * max(t0, 0.0));
}
