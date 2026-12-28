// Light along a thin cone both ways out of a point (a pulsar's beams, a black hole's jets), nothing followed through it: by
// how near the line of sight passes its axis.

// How bright one is along [dir] from the eye, out of [centre] (from the eye) both ways along [axis] (unit), [reach] long,
// [start] wide there and [spread] wider for each block out; [at]: how far out along it (of its reach, signed) it's passed.
float beam_light(vec3 dir, vec3 centre, vec3 axis, float reach, float start, float spread, out float at) {
    at = 0.0;
    float b = dot(dir, axis);
    float square = max(1.0 - b * b, 1e-4);
    float dc = dot(dir, centre);
    float ac = dot(axis, centre);
    float t = (dc - b * ac) / square;
    float s = clamp(t * b - ac, -reach, reach);
    // (Nearest the axis's end, if it's past it.)
    t = dc + s * b;
    if (t <= 0.0) return 0.0;
    float away = length(dir * t - centre - axis * s);
    float wide = start + abs(s) * spread;
    float q = away / wide;
    if (q > 3.0) return 0.0;
    at = s / reach;
    // (More of it's looked through the nearer the line of sight runs along it.)
    return exp(-q * q) * exp(-3.0 * abs(at)) * smoothstep(1.0, 0.8, abs(at)) * min(inversesqrt(square), 3.0);
}
