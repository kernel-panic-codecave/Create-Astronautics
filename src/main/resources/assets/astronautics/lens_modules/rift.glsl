// A tear in space (RiftModule): a solid, branching, faceted shape (RiftShape: how far inside it each place round it is, by its
// own axes, in blocks). A line of sight into any of its faces goes straight on from the same place by its other end, in what's
// round that (its view's far capture). Come through, and in it still, the way it went is the place it's come to, and back the way it
// came the one it's from. Light runs along its outline, as it's seen from wherever the eye is, and nowhere else: from any side it's a
// crack, another one from each. Light going by it is drawn in to its nearest face, step by step along its way,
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

// Light going by it, bent: from [p] along [d] (by its axes), [gone] on already, step by step till it's out of the [ball] round it. One
// drawn right down onto a face runs along it, and off its edge: what's seen by its outline is what's come furthest round.
void rift_bend(inout LensRay ray, vec3 centre, vec3 across, vec3 up, vec3 normal, vec3 p, vec3 d, float gone, float ball, float reach, float bends) {
    // (Its pull falls off as a mass's from this far under its faces, to nothing at [far].)
    float under = 0.035 * reach;
    float far = 0.3 * reach;
    float none = 1.0 / ((far + under) * (far + under));
    if (gone <= 0.0) {
        // (Not from close by it: going in, what's all round is to stay as it was.)
        float here = rift_within(p, reach);
        if (here > 0.0) return;
        bends *= smoothstep(0.0, 24.0, -here);
    }
    vec3 x = p + d * gone;
    vec3 v = d;
    vec3 bentAt = vec3(0.0);
    float bent = 0.0;
    for (int i = 0; i < lensLoops(150); i++) {
        if (dot(x, x) > ball * ball * 1.001 && dot(x, v) > 0.0) break;
        if (gone >= ray.sceneAt) return;
        vec4 field = rift_at(x, reach);
        float away = max(-field.x, 0.0);
        float stride = max(0.7 * away, 0.004 * reach);
        if (away < far) {
            stride = min(stride, 0.4 * (under + away));
            if (bent < 3.0) {
                float much = bends * (1.0 / ((under + away) * (under + away)) - none) * stride;
                v = normalize(v + field.yzw * much);
                bentAt += x * much;
                bent += much;
            }
            float len = length(field.yzw);
            if (away < 0.5 && len > 1e-3) {
                vec3 inward = field.yzw / len;
                x -= inward * (0.5 + field.x);
                v = normalize(v - inward * max(dot(v, inward), 0.0) + 1e-5 * d);
            }
        }
        stride = min(stride, ray.sceneAt - gone + 1e-3);
        x += v * stride;
        gone += stride;
    }
    if (bent <= 0.0) return;
    // (Which way it's going in the end, and from where on its way as if turned there at once.)
    vec3 aside = v - d * dot(v, d);
    float turn = atan(length(aside), dot(v, d));
    vec3 pivot = x + v * dot(bentAt / bent - x, v);
    if (turn >= ray.least) lensBend(ray, across * aside.x + up * aside.y + normal * aside.z, turn, centre + across * pivot.x + up * pivot.y + normal * pivot.z);
}

// The tear itself, all but its tendrils: how far along [ray] its face is (1e30: it's not gone into).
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
        // In it, or as good as: the other end's all round, or ahead, or behind (but for the ship it's in), light just where they meet.
        vec3 went = lensVec3(at + 36);
        float ahead = dot(vec3(dot(dir, across), dot(dir, up), dot(dir, normal)), went);
        bool other = true;
        if (through < 1.5) other = ahead > 0.0;
        else if (through < 2.5) other = ahead < 0.0;
        if (other && slot >= 0 && ray.sceneAt > max(past, 64.0)) lensLook(ray, 0.0, LOOK_CAPTURE, CAPTURE_FAR + slot, rel - rift_seenFrom(at, dir), dir);
        if (through < 2.5 && ray.sceneAt > max(past, 64.0)) {
            vec3 in_it = vec3(dot(rel, across), dot(rel, up), dot(rel, normal));
            lensGlow(ray, vec3(0.42, 0.16, 0.85) * exp(-abs(ahead) / 0.03) * smoothstep(0.0, 6.0, rift_within(in_it, reach)));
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
    float gone = max(t0 - chord, 0.0);
    float end = min(t0 + chord, ray.sceneAt);
    // Straight on first, as far each time as there's sure to be no face: where it's gone into, and the deepest in it the line of
    // sight gets, all the way past (outside: the nearest it comes), so how near its outline, as seen from here, that is.
    vec4 field = rift_at(p + d * gone, reach);
    bool within = field.x > 0.0;
    bool started = within;
    bool outside = !started;
    float hit = -1.0;
    float most = -1e30;
    float mostAt = gone;
    if (!started) most = field.x;
    for (int i = 0; i < lensLoops(140); i++) {
        if (gone >= end || most > 5.0 * glow) break;
        float stride = min(max(0.7 * abs(field.x), 0.3 * glow), end - gone + 1e-3);
        float next = gone + stride;
        vec4 there = rift_at(p + d * next, reach);
        if (outside && there.x > 0.0) {
            hit = gone;
            float past_it = next;
            for (int k = 0; k < lensLoops(6); k++) {
                float middle = 0.5 * (hit + past_it);
                if (rift_within(p + d * middle, reach) > 0.0) past_it = middle;
                else hit = middle;
            }
            hit = past_it;
        }
        if (there.x <= 0.0) outside = true;
        else outside = false;
        if (hit >= 0.0) outside = false;
        // (In it from the start: only what's past its way out is anything.)
        if (started && there.x <= 0.0) started = false;
        else if (!started) {
            if (dot(field.yzw, d) > 0.0 && dot(there.yzw, d) < 0.0 && max(field.x, there.x) > -8.0 * glow) {
                // (Deepest somewhere between.)
                float lo = gone;
                float hi = next;
                for (int k = 0; k < lensLoops(6); k++) {
                    float middle = 0.5 * (lo + hi);
                    if (dot(rift_at(p + d * middle, reach).yzw, d) > 0.0) lo = middle;
                    else hi = middle;
                }
                float deep = rift_within(p + d * lo, reach);
                if (deep > most) { most = deep; mostAt = lo; }
            }
            // (From in it, its face on the way out isn't its outline: only where a way comes near it again.)
            if (!within && there.x > most) { most = there.x; mostAt = next; }
        }
        gone = next;
        field = there;
    }
    if (hit >= 0.0 && ray.sceneAt - hit > past) {
        vec3 x = p + d * hit;
        vec3 from = across * x.x + up * x.y + normal * x.z;
        if (slot >= 0) lensLook(ray, hit, LOOK_CAPTURE, CAPTURE_FAR + slot, from - rift_seenFrom(at, dir), dir);
        else lensView(ray, vec3(0.05, 0.03, 0.08), hit);
    }
    // Light along its outline and nowhere else, whichever way it's seen from. (None from right by it, so going in is seen to change
    // nothing; from far off no thinner than a pixel, only fainter.)
    float wide = max(glow, 1.5 * pixelAngle() * mostAt);
    float off = abs(most) / wide;
    float light = exp(-off) * sqrt(1.0 + 1.57 * off) * sqrt(glow / wide) * smoothstep(2.0, 16.0, mostAt);
    if (LensStylized > 0) {
        vec3 near = p + d * mostAt;
        light *= 0.85 + 0.15 * sin(1.7 * LensTime + 0.09 * near.y + 0.13 * near.x);
    }
    light = 1.0 - exp(-1.3 * light);
    // (Let out over the last of the way in, as its tendrils are: right by a face, or in it, there's no outline to it.)
    light *= smoothstep(0.0, 8.0, -rift_within(p, reach));
    if (light > 0.004) lensGlow(ray, vec3(0.42, 0.16, 0.85) * light + vec3(0.55, 0.6, 0.25) * light * light * light);
    if (hit >= 0.0) return hit;
    float bends = lensData(at + 34);
    if (bends > 0.0) rift_bend(ray, centre, across, up, normal, p, d, max(t0 - chord, 0.0), ball, reach, bends);
    return 1e30;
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
    // (Its tendrils only by it, out from its outline: none across what's seen through it.)
    float face = rift_body(at, ray);
    if (face < 1e29) return;
    float seen = ray.sceneAt;
    float bright = lensData(at + 35);
    if (bright <= 0.0 || seen <= 0.0) return;
    lensGlow(ray, rift_tendrils(at, ray, seen) * bright);
}
