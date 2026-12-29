// A tear in space (RiftModule): a flat sheet with a jagged edge (RiftShape: how far within it each place in its plane is, in
// its reach). A line of sight through it goes straight on from the same place by its other end, in what's round that (its
// view's far capture). Light glows along its edge, added up on the way past, so it's seen edge-on too.
//
// Its record: 0 centre, 3 across, 6 up, 9 normal, 12 reach, 13 slot (-1: not seen through), 14 how far past it (from the
// camera) a ship partway through sticks out, 15 whether the camera's just gone through it, 16 where each face of its view
// was seen from, from its middle (by the eye, so what's seen is just what was drawn, but for how far that's moved since).

// How far within its edge (blocks; less than nothing: outside) the place in its plane ([x], [y]) is.
float rift_within(vec2 at, float reach) {
    vec2 q = at / (reach * RIFT_MARGIN);
    vec2 held = clamp(q, -0.998, 0.998);
    float within = textureLod(RiftShape, 0.5 * held + 0.5, 0.0).r;
    return within * reach - length(q - held) * reach * RIFT_MARGIN;
}

// Where the face of its view that [dir] is on was seen from.
vec3 rift_seenFrom(int at, vec3 dir) {
    vec3 a = abs(dir);
    int face = 0;
    if (a.x >= a.y && a.x >= a.z) {
        if (dir.x < 0.0) face = 1;
    } else if (a.y >= a.z) {
        face = 2;
        if (dir.y < 0.0) face = 3;
    } else {
        face = 4;
        if (dir.z < 0.0) face = 5;
    }
    return lensVec3(at + 16 + 3 * face);
}

void rift_solve(int at, int globals, inout LensRay ray) {
    vec3 centre = lensVec3(at);
    vec3 across = lensVec3(at + 3);
    vec3 up = lensVec3(at + 6);
    vec3 normal = lensVec3(at + 9);
    float reach = lensData(at + 12);
    int slot = int(lensData(at + 13));
    float past = lensData(at + 14);
    float through = lensData(at + 15);
    vec3 rel = ray.eye - centre;
    vec3 dir = ray.dir;
    float off = dot(rel, normal);
    float toward = dot(dir, normal);
    float hit = -1.0;
    if (abs(toward) > 1e-6) hit = -off / toward;
    bool open = false;
    if (hit > 0.0) {
        vec3 on = rel + dir * hit;
        open = rift_within(vec2(dot(on, across), dot(on, up)), reach) > 0.0;
    }
    if (through > 0.5) {
        // (Its other side already, all but what's on this one: back through it, and the ship it's in.)
        if (!open && slot >= 0 && ray.sceneAt > max(past, 64.0)) lensLook(ray, 0.0, LOOK_CAPTURE, CAPTURE_FAR + slot, rel - rift_seenFrom(at, dir), dir);
        return;
    }
    float glow = 0.012 * reach;
    float t0 = -dot(rel, dir);
    float h = length(rel + dir * t0);
    float ball = reach + 6.0 * glow;
    if (h >= ball) return;
    float chord = sqrt(ball * ball - h * h);
    if (t0 + chord <= 0.0) return;
    if (open && (ray.sceneAt - hit) * abs(toward) > past) {
        vec3 on = rel + dir * hit;
        if (slot >= 0) lensLook(ray, hit, LOOK_CAPTURE, CAPTURE_FAR + slot, on - rift_seenFrom(at, dir), dir);
        else lensView(ray, vec3(0.05, 0.03, 0.08), hit);
    }
    // The light along its edge: walked past it, as far each time as there's sure to be none.
    float t = max(t0 - chord, 0.0);
    float end = min(t0 + chord, ray.sceneAt);
    if (open) end = min(end, hit + past);
    float light = 0.0;
    for (int i = 0; i < lensLoops(56); i++) {
        if (t >= end) break;
        vec3 p = rel + dir * t;
        float within = rift_within(vec2(dot(p, across), dot(p, up)), reach);
        float away = length(vec2(within, dot(p, normal)));
        float stride = max(0.7 * away, 0.4 * glow);
        light += exp(-away / glow) * min(stride, end - t);
        t += stride;
    }
    light /= 2.0 * glow;
    if (LensStylized > 0) {
        vec3 near = rel + dir * clamp(t0, 0.0, 1e6);
        light *= 0.85 + 0.15 * sin(1.7 * LensTime + 0.09 * dot(near, up) + 0.13 * dot(near, across));
    }
    light = 1.0 - exp(-1.3 * light);
    if (light > 0.004) lensGlow(ray, vec3(0.42, 0.16, 0.85) * light + vec3(0.55, 0.6, 0.25) * light * light * light);
}
