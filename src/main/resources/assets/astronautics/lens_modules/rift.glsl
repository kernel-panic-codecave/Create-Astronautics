// A tear in space (RiftModule): a solid, branching, faceted shape (RiftShape: how far inside it each place round it is, by its
// own axes, in blocks), and inside its faces its throat to its other end, as jagged (physics-core RiftThroat): a sheet in four dimensions,
// light straight along it. What goes into a face is followed through (rift_enter, rift_follow) and out of whichever end it comes to (rift_leave), and what's
// round that end's seen there: this one's again, where it's turned back. Light runs along its outline, as it's seen from wherever the eye is,
// laid over all that's bent, never bent itself nor seen through the throat: from any side it's a crack, another one from each. Light going by it is drawn in to its nearest face, step by step along its way,
// harder the nearer it goes, as by a mass spread all through it: what's straight behind it is seen all round it, in a ring along
// its own outline (an Einstein ring, not round, as it isn't), and inside that the sky over again, the other way round.
//
// Its globals, for the camera in its throat (InThroat 2; places there are its axes' three and how far along): 0 its length, 1 its reach, 2 where the camera is, 6 square to
// the sheet there, 10, 14, 18 where the level's axes lead there, 22 how far off what's drawn is the ship's it's in, or by it (blocks), not what's behind the face, 23 its axes (across, up, normal), 32 the captures round A and B.
//
// Its record: 0 centre, 3 across, 6 up, 9 normal, 12 reach, 13 slot (-1: not seen through), 14 how far into it (along a line
// of sight) a ship partway in may be, 15 which end of its throat it is (0 A, 1 B), 16 how hard it bends light
// (blocks), 17 how bright its tendrils are, then each tendril: 0 the middle of a sphere round
// it (from the tear's), 3 its radius, 4 its joints, RIFT_JOINTS of them, root first.

// How far off its faces it bends light, in its reach.
const float RIFT_BENT = 0.3;

// Steps through its throat, its reach long, light's followed in.
const float RIFT_STEPS = 36.0;

// How far inside it (blocks; less than nothing: outside) [p], by its axes, is.
float rift_within(vec3 p, float reach) {
    return textureLod(RiftShape, 0.5 * p / (reach * RIFT_MARGIN) + 0.5, 0.0).r;
}

// The same (x), and how fast it gets deeper each way there (yzw: 1 long by a facet, less by an edge between two).
vec4 rift_at(vec3 p, float reach) {
    return textureLod(RiftShape, 0.5 * p / (reach * RIFT_MARGIN) + 0.5, 0.0);
}

// The same, [away] from its nearest face or so: the farther, the coarser it's read (near enough, and far sooner).
vec4 rift_far(vec3 p, float reach, float away) {
    float coarse = floor(log2(max(away / (1.5 * RIFT_PLACE * reach), 1.0)));
    return textureLod(RiftShape, 0.5 * p / (reach * RIFT_MARGIN) + 0.5, min(coarse, 4.0));
}

// Its shape as it is in its throat, blurred (RiftSoft), at [y] by its axes: how deep, and how fast it gets deeper each way.
vec4 rift_soft(vec3 y, float reach) {
    return textureLod(RiftSoft, 0.5 * y / (reach * RIFT_MARGIN) + 0.5, 0.0);
}

// How far inside the throat's sheet [x] is, and [n] how fast that grows each way (RiftThroat.slope). (RiftKnots: for each stretch from a knot to the
// next, where it is along it, how deep it's in A's shape and in B's, how much narrower; how far aside, how fast the first of those changes; how
// fast it goes aside, how fast the second changes; how fast it narrows.)
float rift_slope(vec4 x, float len, float reach, out vec4 n) {
    float w = clamp(x.w, 0.0, len);
    // (They're spread evenly, but for a little: it's this one or the one beside it.)
    int i = clamp(int(w / len * float(RIFT_STRETCHES)), 0, RIFT_STRETCHES - 1);
    float next = len;
    if (i < RIFT_STRETCHES - 1) next = RiftKnots[4 * i + 4].x;
    if (w < RiftKnots[4 * i].x) {
        i -= 1;
    } else if (w >= next && i < RIFT_STRETCHES - 1) {
        i += 1;
    }
    vec4 k0 = RiftKnots[4 * i];
    vec4 k1 = RiftKnots[4 * i + 1];
    vec4 k2 = RiftKnots[4 * i + 2];
    float wider = RiftKnots[4 * i + 3].x;
    w -= k0.x;
    vec3 q = x.xyz - k1.xyz - w * k2.xyz;
    float a = k0.y + w * k1.w;
    float b = k0.z + w * k2.w;
    float bulge = k0.w + w * wider;
    if (x.w < 0.0 || x.w > len) {
        k1.w = 0.0;
        k2 = vec4(0.0);
        wider = 0.0;
    }
    vec4 inA = rift_soft(q, reach);
    vec4 inB = rift_soft(-q, reach);
    vec3 grows = inA.yzw;
    float deep = inA.x - a;
    float deeper = k1.w;
    if (inB.x - b > deep) {
        grows = -inB.yzw;
        deep = inB.x - b;
        deeper = k2.w;
    }
    n = vec4(grows, wider - deeper - dot(grows, k2.xyz));
    return deep + bulge;
}

// [v], along a sheet square to [n], tipped over with it till it's square to [to].
vec4 rift_tip(vec4 v, vec4 n, vec4 to) {
    vec4 tipped = v - (n + to) * (dot(v, to) / max(1.0 + dot(n, to), 1e-3));
    tipped -= to * dot(tipped, to);
    return tipped / max(length(tipped), 1e-6);
}

// In by the face at [y] going [d] (by the tear's axes) at A, or B ([atB]): where on the sheet [x], which way [u], and what's square to it [n].
void rift_enter(vec3 y, vec3 d, bool atB, float len, float reach, out vec4 x, out vec4 u, out vec4 n) {
    float s = 1.0;
    float w = 0.0;
    if (atB) {
        s = -1.0;
        w = len;
    }
    vec3 m = rift_at(y, reach).yzw;
    m /= max(length(m), 1e-4);
    float into = dot(d, m);
    u = vec4(s * (d - into * m), s * max(into, 1e-3));
    x = vec4(s * y, w);
    float most = 0.025 * reach;
    for (int i = 0; i < lensLoops(6); i++) {
        float deep = rift_slope(x, len, reach, n);
        x.xyz -= n.xyz * clamp(deep / max(dot(n.xyz, n.xyz), 0.05), -most, most);
    }
    float last = rift_slope(x, len, reach, n);
    n /= max(length(n), 1e-4);
    u = rift_tip(u, vec4(s * m, 0.0), n);
}

// On from [x] along [u] to whichever end it comes to; false if it's round and round in there still. (A step straight on's off the sheet if it's bent since: over
// a fold it's been over since some way back, so what's past that's gone the way it goes past it: right however long the step, for one fold in it.)
bool rift_follow(inout vec4 x, inout vec4 u, inout vec4 n, float len, float reach) {
    float stride = reach / RIFT_STEPS;
    for (int i = 0; i < lensLoops(140); i++) {
        x += u * stride;
        vec4 now;
        float deep = rift_slope(x, len, reach, now);
        float size = max(length(now), 0.05);
        now /= size;
        deep /= size;
        float off = dot(u, now);
        float past = 0.5 * stride;
        if (abs(off) > 1e-3) past = clamp(deep / off, 0.0, stride);
        vec4 next = rift_tip(u, n, now);
        x += past * (next - u) - now * clamp(deep - past * off, -0.75 * stride, 0.75 * stride);
        u = next;
        n = now;
        if (x.w <= 0.0 || x.w >= len) {
            // (Back to where it went over the end.)
            float over = x.w;
            if (x.w > 0.0) over = x.w - len;
            if (abs(u.w) > 1e-3) x -= u * clamp(over / u.w, 0.0, stride);
            return true;
        }
    }
    return false;
}

// Out of the end it's come to (true: B): where, [y], and which way, [d], by the tear's axes there.
bool rift_leave(vec4 x, vec4 u, vec4 n, float len, float reach, out vec3 y, out vec3 d) {
    bool atB = x.w > 0.5 * len;
    float s = 1.0;
    if (atB) s = -1.0;
    y = s * x.xyz;
    vec3 m = vec3(0.0, 1.0, 0.0);
    for (int i = 0; i < lensLoops(5); i++) {
        vec4 field = rift_at(y, reach);
        m = field.yzw / max(length(field.yzw), 1e-4);
        y -= m * clamp(field.x, -0.03 * reach, 0.03 * reach);
    }
    u = rift_tip(u, n, vec4(s * m, 0.0));
    d = s * u.xyz + m * (s * u.w);
    return atB;
}

// What's seen along [sight] (the level's axes) from in its throat: in which capture, from where by its middle, which way. False: nothing, lost in there.
bool rift_inside(vec3 sight, out int capture, out vec3 from, out vec3 dir) {
    int at = RIFT_GLOBALS;
    float len = lensData(at);
    float reach = lensData(at + 1);
    vec4 x = vec4(lensVec3(at + 2), lensData(at + 5));
    vec4 n = vec4(lensVec3(at + 6), lensData(at + 9));
    vec4 u = sight.x * vec4(lensVec3(at + 10), lensData(at + 13)) + sight.y * vec4(lensVec3(at + 14), lensData(at + 17)) + sight.z * vec4(lensVec3(at + 18), lensData(at + 21));
    bool out_ = rift_follow(x, u, n, len, reach);
    vec3 y;
    vec3 d;
    capture = int(lensData(at + 32));
    if (rift_leave(x, u, n, len, reach, y, d)) capture = int(lensData(at + 33));
    vec3 across = lensVec3(at + 23);
    vec3 up = lensVec3(at + 26);
    vec3 normal = lensVec3(at + 29);
    from = across * y.x + up * y.y + normal * y.z;
    dir = normalize(across * d.x + up * d.y + normal * d.z);
    return out_;
}

// Light going by it, bent: from [p] along [d] (by its axes), [gone] on already (to where it's first near it), step by step till it's off away from it, or it's out of the [ball] round it. One
// drawn right down onto a face runs along it, and off its edge: what's seen by its outline is what's come furthest round.
void rift_bend(inout LensRay ray, vec3 centre, vec3 across, vec3 up, vec3 normal, vec3 p, vec3 d, float gone, float ball, float reach, float bends) {
    // (Its pull falls off as a mass's from this far under its faces, to nothing at [far].)
    float under = 0.035 * reach;
    float far = RIFT_BENT * reach;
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
    float away = 0.0;
    for (int i = 0; i < lensLoops(150); i++) {
        if (dot(x, x) > ball * ball * 1.001 && dot(x, v) > 0.0) break;
        if (gone >= ray.sceneAt) return;
        vec4 field = rift_far(x, reach, 0.3 * away);
        away = max(-field.x, 0.0);
        if (away > 1.2 * far && dot(field.yzw, v) < 0.0 && dot(x, v) > 0.0) break;
        float stride = max(0.7 * away, 0.006 * reach);
        if (away < far) {
            stride = min(stride, 0.5 * (under + away));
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
float rift_body(int at, int globals, inout LensRay ray) {
    vec3 centre = lensVec3(at);
    vec3 across = lensVec3(at + 3);
    vec3 up = lensVec3(at + 6);
    vec3 normal = lensVec3(at + 9);
    float reach = lensData(at + 12);
    int slot = int(lensData(at + 13));
    float past = lensData(at + 14);
    bool atB = lensData(at + 15) > 0.5;
    vec3 rel = ray.eye - centre;
    vec3 dir = ray.dir;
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
    // (From where on it's near enough to bend it.)
    float nearAt = -1.0;
    if (!started) most = field.x;
    for (int i = 0; i < lensLoops(140); i++) {
        if (gone >= end || most > 5.0 * glow) break;
        float stride = min(max(0.7 * abs(field.x), 0.3 * glow), end - gone + 1e-3);
        float next = gone + stride;
        vec4 there = rift_far(p + d * next, reach, abs(field.x) - stride);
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
        if (nearAt < 0.0 && there.x > -RIFT_BENT * reach - stride) nearAt = gone;
        gone = next;
        field = there;
    }
    if (hit >= 0.0 && ray.sceneAt - hit > past) {
        float len = lensData(globals);
        vec4 x;
        vec4 u;
        vec4 n;
        rift_enter(p + d * hit, d, atB, len, reach, x, u, n);
        bool comes = rift_follow(x, u, n, len, reach);
        vec3 y;
        vec3 v;
        bool outB = rift_leave(x, u, n, len, reach, y, v);
        vec3 from = across * y.x + up * y.y + normal * y.z;
        vec3 on = normalize(across * v.x + up * v.y + normal * v.z);
        if (!comes || slot < 0) lensView(ray, vec3(0.02, 0.01, 0.03), hit);
        else if (outB == atB) lensLook(ray, hit, LOOK_NEAR, CAPTURE_NEAR + slot, centre + from, on);
        else lensLook(ray, hit, LOOK_CAPTURE, CAPTURE_FAR + slot, from, on);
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
    float bends = lensData(at + 16);
    if (bends > 0.0 && nearAt >= 0.0) rift_bend(ray, centre, across, up, normal, p, d, nearAt, ball, reach, bends);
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
        int one = at + 18 + i * (4 + 3 * RIFT_JOINTS);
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
    // (From in its throat what's not by the camera isn't seen here at all: rift_inside.)
    if (InThroat == 2) return;
    float face = rift_body(at, globals, ray);
    if (face < 1e29) return;
    float seen = ray.sceneAt;
    float bright = lensData(at + 17);
    if (bright <= 0.0 || seen <= 0.0) return;
    lensGlow(ray, rift_tendrils(at, ray, seen) * bright);
}
