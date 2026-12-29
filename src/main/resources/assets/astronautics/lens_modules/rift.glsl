// A tear in space (RiftModule): a solid, branching, faceted shape (RiftShape: how far inside it each place round it is, by its
// own axes, in blocks). A line of sight into any of its faces goes straight on from the same place by its other end, in what's
// round that (its view's far capture). Come through, and in it still, the way it went is the place it's come to, and back the way it
// came the one it's from. Light hangs round it, thick where it's seen along
// its faces, and runs along the edges between them. Light going by it is drawn in to its nearest face, step by step along its way,
// harder the nearer it goes, as by a mass spread all through it: what's straight behind it is seen all round it, in a ring along
// its own outline (an Einstein ring, not round, as it isn't), and inside that the sky over again, the other way round.
//
// Its record: 0 centre, 3 across, 6 up, 9 normal, 12 reach, 13 slot (-1: not seen through), 14 how far into it (along a line
// of sight) a ship partway in may be, 15 how the camera is with it (1: just gone in, still to be moved; 2: come through, in it
// still; 3: just come back out the way it went in), 16 where each face of its view was seen from,
// from its middle (by the eye, so what's seen is just what was drawn, but for how far that's moved since), 34 how hard it bends light
// (blocks), 35 how bright its tendrils are, 36 which way the camera went in (by its axes), then each tendril: 0 the middle of a sphere round
// it (from the tear's), 3 its radius, 4 its joints, RIFT_JOINTS of them, root first.

// How far inside it (blocks; less than nothing: outside) [p], by its axes, is.
float rift_within(vec3 p, float reach) {
    return textureLod(RiftShape, 0.5 * p / (reach * RIFT_MARGIN) + 0.5, 0.0).r;
}

// The same (x), and how fast it gets deeper each way there (yzw: 1 long by a facet, less by an edge between two).
vec4 rift_at(vec3 p, float reach) {
    return textureLod(RiftShape, 0.5 * p / (reach * RIFT_MARGIN) + 0.5, 0.0);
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

// The light met over [far] blocks of a way, its depth in it going evenly from [a] to [b] (outside: less than nothing; what's inside
// has none), falling off by [glow]: just how much, so how it's stepped along isn't seen.
float rift_light(float a, float b, float glow, float far) {
    if (a > 0.0 && b > 0.0) return 0.0;
    if (a > 0.0 || b > 0.0) {
        far *= -min(a, b) / abs(b - a);
        a = min(a, 0.0);
        b = min(b, 0.0);
    }
    float x = (b - a) / glow;
    if (abs(x) < 0.01) return exp(0.5 * (a + b) / glow) * far;
    return (exp(b / glow) - exp(a / glow)) / x * far;
}

// Its walls as seen from in it, at [p] by its axes, along [d], as far as [end]: see-through, brighter aslant, with veins along the
// edges between its facets and ripples of light running out from the middle.
vec3 rift_walls(vec3 p, vec3 d, float reach, float end) {
    float t = 0.0;
    vec4 field = rift_at(p, reach);
    for (int i = 0; i < lensLoops(60); i++) {
        if (field.x <= 0.0 || t >= end) break;
        float before = field.x;
        float on = max(0.8 * before, 0.25);
        t += on;
        field = rift_at(p + d * t, reach);
        // (Back to just where it's met.)
        if (field.x < 0.0) {
            t += on * field.x / (before - field.x);
            field = rift_at(p + d * t, reach);
            break;
        }
    }
    if (t >= end || field.x > 0.5) return vec3(0.0);
    vec3 on = p + d * t;
    float len = max(length(field.yzw), 1e-3);
    float rim = 1.0 - clamp(-dot(field.yzw, d) / len, 0.0, 1.0);
    float edge = smoothstep(0.03, 0.3, 1.0 - len);
    float ripple = 0.65 + 0.35 * sin(0.35 * length(on) - 2.0 * LensTime + 2.0 * sin(0.11 * on.y));
    return vec3(0.42, 0.16, 0.85) * (0.06 + 0.4 * rim * rim * ripple + 0.7 * edge * ripple) + vec3(0.4, 0.38, 0.3) * edge * edge * ripple;
}

// The tear itself, all but its tendrils: how far along [ray] it's seen past, to its face (1e30: all the way).
float rift_body(int at, inout LensRay ray) {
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
    if (through > 0.5) {
        // In it, or as good as: the other end's all round, or ahead, or behind (but for the ship it's in), light where they meet.
        vec3 went = lensVec3(at + 36);
        float ahead = dot(vec3(dot(dir, across), dot(dir, up), dot(dir, normal)), went);
        bool other = true;
        if (through < 1.5) other = ahead > 0.0;
        else if (through < 2.5) other = ahead < 0.0;
        if (other && slot >= 0 && ray.sceneAt > max(past, 64.0)) lensLook(ray, 0.0, LOOK_CAPTURE, CAPTURE_FAR + slot, rel - rift_seenFrom(at, dir), dir);
        if (through < 2.5 && ray.sceneAt > max(past, 64.0)) {
            vec3 in_it = vec3(dot(rel, across), dot(rel, up), dot(rel, normal));
            vec3 walls = rift_walls(in_it, vec3(dot(dir, across), dot(dir, up), dot(dir, normal)), reach, ray.sceneAt);
            lensGlow(ray, (walls + vec3(0.42, 0.16, 0.85) * exp(-abs(ahead) / 0.03)) * smoothstep(0.0, 6.0, rift_within(in_it, reach)));
        }
        if (other || through < 1.5) return 0.0;
    }
    float glow = 0.012 * reach;
    float t0 = -dot(rel, dir);
    float h = length(rel + dir * t0);
    float ball = reach * RIFT_MARGIN;
    if (h >= ball) return 1e30;
    float chord = sqrt(ball * ball - h * h);
    if (t0 + chord <= 0.0) return 1e30;
    vec3 p = vec3(dot(rel, across), dot(rel, up), dot(rel, normal));
    vec3 d = vec3(dot(dir, across), dot(dir, up), dot(dir, normal));
    // Walked along its way, bent as it goes, as far each time as there's sure to be none of it, the light by it added up.
    float gone = max(t0 - chord, 0.0);
    vec3 x = p + d * gone;
    vec3 v = d;
    vec3 before = x;
    float hit = -1.0;
    float light = 0.0;
    float was = 1.0;
    float stride = 0.0;
    bool inside = false;
    bool met = false;
    // (Its pull falls off as a mass's from this far under its faces, to nothing at [far].)
    float bends = lensData(at + 34);
    float under = 0.035 * reach;
    float far = 0.3 * reach;
    float none = 1.0 / ((far + under) * (far + under));
    if (gone <= 0.0) {
        // (Not from close by it: going in, what's all round is to stay as it was.)
        float here = rift_within(p, reach);
        inside = here > 0.0;
        bends *= smoothstep(0.0, 24.0, -here);
    }
    vec3 bentAt = vec3(0.0);
    float bent = 0.0;
    for (int i = 0; i < lensLoops(150); i++) {
        if (dot(x, x) > ball * ball * 1.001 && dot(x, v) > 0.0) break;
        if (gone >= ray.sceneAt) {
            met = true;
            break;
        }
        vec4 field = rift_at(x, reach);
        float within = field.x;
        if (i > 0) light += rift_light(was, within, glow, stride);
        if (within > 0.0 && !inside) {
            hit = gone;
            if (i > 0 && was < 0.0) hit -= stride * within / (within - was);
            break;
        }
        was = within;
        before = x;
        if (within > 0.0) {
            stride = max(0.7 * within, 0.5);
        } else {
            inside = false;
            stride = max(-0.7 * within, 0.3 * glow);
            if (bends > 0.0 && -within < far) {
                stride = min(stride, 0.4 * (under - within));
                float much = bends * (1.0 / ((under - within) * (under - within)) - none) * stride;
                v = normalize(v + field.yzw * much);
                bentAt += x * much;
                bent += much;
            }
        }
        stride = min(stride, ray.sceneAt - gone + 1e-3);
        x += v * stride;
        gone += stride;
    }
    vec3 lines = vec3(0.0);
    if (hit < 0.0 && !met && bent > 0.0) {
        // (Which way it's going in the end, and from where on its way as if turned there at once.)
        vec3 aside = v - d * dot(v, d);
        float turn = atan(length(aside), dot(v, d));
        vec3 pivot = x + v * dot(bentAt / bent - x, v);
        if (turn >= ray.least) lensBend(ray, across * aside.x + up * aside.y + normal * aside.z, turn, centre + across * pivot.x + up * pivot.y + normal * pivot.z);
    }
    if (hit >= 0.0) {
        for (int i = 0; i < lensLoops(6); i++) {
            vec3 middle = 0.5 * (before + x);
            if (rift_within(middle, reach) > 0.0) x = middle;
            else before = middle;
        }
        vec3 inward = rift_at(x, reach).yzw;
        if (ray.sceneAt - hit > past) {
            vec3 on = across * v.x + up * v.y + normal * v.z;
            vec3 from = across * x.x + up * x.y + normal * x.z;
            if (slot >= 0) lensLook(ray, hit, LOOK_CAPTURE, CAPTURE_FAR + slot, from - rift_seenFrom(at, on), on);
            else lensView(ray, vec3(0.05, 0.03, 0.08), hit);
            // Its faces told apart: brighter aslant, and along their edges. (None of it close by, so going in is seen to change nothing.)
            float len = max(length(inward), 1e-3);
            float rim = 1.0 - clamp(dot(inward, v) / len, 0.0, 1.0);
            float edge = smoothstep(0.04, 0.3, 1.0 - len);
            float near = smoothstep(2.0, 16.0, hit);
            lines = (vec3(0.42, 0.16, 0.85) * (0.05 + 0.3 * rim * rim + 0.3 * edge) + vec3(0.3, 0.32, 0.15) * edge * edge * 0.4) * near;
        }
    }
    // (Seen square on, there's always this much of it before a face: taken off, so what's through it is clear.)
    light = max(light / (2.0 * glow) - 0.5, 0.0);
    if (hit >= 0.0) light *= 0.6;
    if (LensStylized > 0) {
        vec3 near = p + d * clamp(t0, 0.0, 1e6);
        light *= 0.85 + 0.15 * sin(1.7 * LensTime + 0.09 * near.y + 0.13 * near.x);
    }
    light = 1.0 - exp(-1.3 * light);
    lensGlow(ray, vec3(0.42, 0.16, 0.85) * light + vec3(0.55, 0.6, 0.25) * light * light * light + lines);
    if (hit < 0.0) return 1e30;
    return hit;
}

// The light of its tendrils along [ray], as far as [end]: each a string of straight lengths as fine as can't be told, brightest
// down its middle, dimmer to its tip, with brighter light running out along it.
vec3 rift_tendrils(int at, LensRay ray, float end) {
    vec3 rel = ray.eye - lensVec3(at);
    vec3 dir = ray.dir;
    float thick = 0.016 * lensData(at + 12);
    float pixel = pixelAngle();
    vec3 light = vec3(0.0);
    for (int i = 0; i < lensLoops(RIFT_TENDRILS); i++) {
        int one = at + 39 + i * (4 + 3 * RIFT_JOINTS);
        vec3 middle = lensVec3(one) - rel;
        float round = lensData(one + 3);
        float m = dot(middle, dir);
        if (m < -round || length(middle - dir * m) > round) continue;
        float best = 1e30;
        float bestAt = 0.0;
        float bestAlong = 0.0;
        float bestWide = 1.0;
        vec3 a = lensVec3(one + 4);
        for (int k = 1; k < lensLoops(RIFT_JOINTS); k++) {
            vec3 b = lensVec3(one + 4 + 3 * k);
            vec3 u = b - a;
            vec3 w = rel - a;
            float across = dot(dir, u);
            float down = dot(dir, w);
            float s = clamp((dot(u, w) - across * down) / max(dot(u, u) - across * across, 1e-6), 0.0, 1.0);
            float t = max(s * across - down, 0.0);
            float along = (float(k - 1) + s) / float(RIFT_JOINTS - 1);
            float own = thick * (1.0 - 0.8 * along);
            float wide = max(own, 0.8 * pixel * t);
            float off = length(w + dir * t - u * s) / wide;
            if (off < best) {
                best = off;
                bestAt = t;
                bestAlong = along;
                bestWide = own / wide;
            }
            a = b;
        }
        if (bestAt >= end) continue;
        float runs = 0.6 + 0.4 * sin(11.0 * bestAlong - 2.4 * LensTime + 1.7 * float(i));
        float bright = runs * bestWide * (1.0 - bestAlong * bestAlong) * smoothstep(1.0, 8.0, bestAt) * smoothstep(0.0, 3.0, end - bestAt);
        light += bright * (vec3(0.5, 0.14, 1.0) * 0.55 * exp(-1.1 * best) + vec3(0.75, 0.5, 1.0) * exp(-2.5 * best * best));
    }
    return light;
}

void rift_solve(int at, int globals, inout LensRay ray) {
    float seen = min(rift_body(at, ray), ray.sceneAt);
    float bright = lensData(at + 35);
    if (bright <= 0.0 || seen <= 0.0) return;
    lensGlow(ray, rift_tendrils(at, ray, seen) * bright);
}
