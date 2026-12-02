// A black hole (HoleModule), alone: within its shadow's edge (Bardeen's Kerr edge) light is captured, black; outside
// it, turned toward the hole by Schwarzschild's exact turn from the camera to far off (hole_turn, SchwarzschildView),
// at the impact parameter shifted to each side's Kerr edge: without limit at the edge, so what's behind wraps round the shadow into an Einstein ring; its disk met on the line
// before the bend (the near side, seen straight) or after it (the far side, seen over the top and under the bottom;
// light skimming the edge, wound round, shows it again in a thin photon ring). Light that meets the frame before its
// nearest is bent by only the share it's built up by then.
//
// Its record (HoleModule): 0 centre, 3 M, 4 alpha, 7 beta, 10 disk (brightness, inner, outer, sense), 14 shadow's
// edge (SHADOW_BINS), then its disk's temperatures (DISK_SAMPLES). Globals: 0 scheme, 1 the gas's clock, 2 colours.

// x's place in the tables (SchwarzschildView.columnOf: closer together by the shadow's edge), 0 to 1.
float hole_column(float x) {
    return 1.0 - sqrt(clamp(1.0 - x, 0.0, 1.0));
}

// [table]'s value at place [t] (0 to 1), between its HOLE_TABLE samples.
float hole_bendAt(float t) {
    float i = clamp(t, 0.0, 1.0) * float(HOLE_TABLE - 1);
    int k = int(min(floor(i), float(HOLE_TABLE - 2)));
    return mix(HOLE_BEND[k], HOLE_BEND[k + 1], i - float(k));
}

float hole_turnAt(float t) {
    float i = clamp(t, 0.0, 1.0) * float(HOLE_TABLE - 1);
    int k = int(min(floor(i), float(HOLE_TABLE - 2)));
    return mix(HOLE_TURN[k], HOLE_TURN[k + 1], i - float(k));
}

// How far light seen from [r] (M) with impact parameter [b] (M, outside the edge heading in), heading [inward] or
// out, is turned toward the hole, out to far off: exactly (SchwarzschildView: its whole sweep, less the camera's part
// when heading in, less a straight line's, pi - psi, psi the line of sight that has that b from there).
float hole_turn(float r, float b, bool inward) {
    float u = 1.0 / r;
    float psi = asin(clamp(b * sqrt(max(1.0 - 2.0 * u, 1e-6)) * u, 0.0, 1.0));
    if (!inward) psi = PI - psi;
    if (b <= 5.19615242) {
        // (Heading out under the edge: it never turns; its sweep is near enough a straight line's.)
        return asin(clamp(b * u, 0.0, 1.0)) - (PI - psi);
    }
    float x = 5.19615242 / b;
    float t = hole_column(x);
    float ut = hole_turnAt(t) / b;
    vec2 size = vec2(textureSize(HoleCamera, 0));
    vec2 at = (vec2(t, 1.0 - sqrt(clamp(1.0 - u / ut, 0.0, 1.0))) * (size - 1.0) + 0.5) / size;
    float camera = asin(clamp(b * u, 0.0, 1.0)) + texture(HoleCamera, at).r;
    float total = camera;
    if (inward) total = PI + (hole_bendAt(t) - log(max(1.0 - x, 1e-7))) - camera;
    return total - (PI - psi);
}

// The shadow's edge (M) at angle [phi] (radians from +alpha toward +beta), between its bins.
float hole_shadowEdge(int at, float phi) {
    float x = phi / (2.0 * PI) * float(SHADOW_BINS) - 0.5;
    int k0 = int(floor(x));
    float f = x - float(k0);
    int a = (k0 % SHADOW_BINS + SHADOW_BINS) % SHADOW_BINS;
    int b = (a + 1) % SHADOW_BINS;
    return mix(lensData(at + 14 + a), lensData(at + 14 + b), f);
}

// The scheme's colour at [heat] (1 hottest, 0 coolest).
vec3 hole_gradient(int globals, float heat) {
    float x = clamp(1.0 - heat, 0.0, 1.0) * 7.0;
    int k = int(min(floor(x), 6.0));
    return mix(lensVec3(globals + 2 + 3 * k), lensVec3(globals + 2 + 3 * (k + 1)), x - float(k));
}

// The disk's temperature (of its hottest) at [r] (blocks), between its samples (log-spaced).
float hole_temperature(int at, float r) {
    float inner = lensData(at + 11);
    float outer = lensData(at + 12);
    float x = log(r / inner) / log(outer / inner) * float(DISK_SAMPLES) - 0.5;
    x = clamp(x, 0.0, float(DISK_SAMPLES - 1));
    int k = int(floor(x));
    int k1 = min(k + 1, DISK_SAMPLES - 1);
    int base = at + 14 + SHADOW_BINS;
    return mix(lensData(base + k), lensData(base + k1), x - float(k));
}

// Where a line from [from] along [dir] (from the camera) meets the disk, within [reach] along it ([t]: how far): its
// light (rgb) and cover (a), seen along [dir]; a = 0 if it doesn't.
vec4 hole_diskHit(int at, int globals, vec3 from, vec3 dir, float reach, out float t) {
    t = 1e30;
    float brightness0 = lensData(at + 10);
    if (brightness0 <= 0.0 || abs(dir.y) < 1e-6) return vec4(0.0);
    vec3 centre = lensVec3(at);
    float inner = lensData(at + 11);
    float outer = lensData(at + 12);
    float sense = lensData(at + 13);
    float m = lensData(at + 3);
    float along0 = (centre.y - from.y) / dir.y;
    if (along0 <= 0.0 || along0 > reach) return vec4(0.0);
    vec3 rel = from + dir * along0 - centre;
    float r = length(rel.xz);
    if (r < inner || r > outer) return vec4(0.0);
    t = along0;
    // The gas's orbit: Keplerian speed (of c) round the hole, counter-clockwise seen from above for +1.
    float rm = r / m;
    float speed = clamp(sqrt(1.0 / max(rm - 2.0, 1e-3)), 0.0, 0.95);
    vec3 along = sense * normalize(cross(vec3(0.0, 1.0, 0.0), vec3(rel.x, 0.0, rel.z)));
    // (The light comes back along −dir: toward the camera.)
    float toward = dot(along, -dir);
    float shift = sqrt(max(1.0 - 3.0 / rm, 0.05)) * sqrt(1.0 - speed * speed) / (1.0 - speed * toward);
    float heat = hole_temperature(at, r);
    // The gas's turbulence, turning with it.
    float angle = atan(rel.z, rel.x) - sense * sqrt(m / (r * r * r)) * lensData(globals + 1);
    float swirl = 0.65 + 0.55 * valueNoise(vec2(log(r) * 9.0, angle * 6.0 / PI)) + 0.2 * valueNoise(vec2(log(r) * 23.0, angle * 15.0 / PI));
    float brightness = brightness0 * swirl;
    int scheme = int(lensData(globals));
    vec3 light;
    if (scheme == 1) {
        // The film look: by heat alone, a little brighter coming toward you.
        light = hole_gradient(globals, heat) * heat * heat * 1.6 * brightness * (1.0 + 0.35 * speed * toward);
    } else if (scheme == 2) {
        light = hole_gradient(globals, clamp(heat * shift, 0.0, 1.0)) * pow(heat, 2.5) * pow(shift, 4.0) * 4.0 * brightness;
    } else {
        // Blackbody light at its temperature (the inner edge's ~6500 K at Eddington: white to orange to red outward),
        // shifted, and beamed (g⁴); its brightness falling off more gently than T⁴, to be seen.
        float kelvin = 6500.0 * pow(brightness0, 0.25) * heat * shift;
        light = blackbody(kelvin) * pow(heat, 2.5) * pow(shift, 4.0) * 4.0 * brightness;
    }
    // (Its outer edge fades out; its inner edge, the ISCO, is sharp.)
    float x = (r - inner) / (outer - inner);
    float cover = 1.0 - smoothstep(0.75, 1.0, x);
    return vec4(light, cover);
}

void hole_solve(int at, int globals, inout LensRay ray) {
    vec3 centre = lensVec3(at);
    float m = lensData(at + 3);
    vec3 from = ray.eye;
    vec3 dir = ray.dir;
    vec3 toHole = centre - from;
    // (The camera kept outside the photon sphere: inside it, the tables don't reach.)
    float r = max(length(toHole), 3.05 * m);
    float t0 = dot(toHole, dir);
    // (How far it goes before what the frame shows: past it, it's bent no more.)
    float tEnd = min(ray.sceneAt, 1e6);
    if (tEnd <= 0.0) return;
    vec3 near = from + dir * t0;
    vec3 off = near - centre;
    float bLine = length(off);
    float phi = atan(dot(off, lensVec3(at + 7)), dot(off, lensVec3(at + 4)));
    if (phi < 0.0) phi += 2.0 * PI;
    float bc = hole_shadowEdge(at, phi) * m;
    // Its impact parameter, a static camera's: r sin psi / sqrt(1 - 2M/r).
    float b = bLine / sqrt(max(1.0 - 2.0 * m / r, 1e-3));
    bool inward = t0 > 0.0;
    // (Whether it gets as far as the hole, nothing drawn nearer: then it can fall in, and pass its disk.)
    bool reaches = inward && tEnd > t0 - 2.0 * m;
    vec4 disk = vec4(0.0);
    float diskAt = 1e30;
    if (reaches) {
        // The disk's near side, on the line before it passes the hole.
        float tFront;
        vec4 front = hole_diskHit(at, globals, from, dir, t0, tFront);
        if (front.a > 0.0) {
            disk = front;
            diskAt = tFront;
        }
    }
    if (inward && b <= bc) {
        if (reaches) lensCapture(ray, t0);
    } else {
        // Its turn, exactly, from here to far off (Schwarzschild's; a spinning hole's, Schwarzschild's at the impact
        // parameter shifted by how far this side's shadow edge is from Schwarzschild's: its edge, nearer on the side
        // turning toward the light), by the share of it picked up before what the frame shows.
        // (The shift's full by the edge and fades as (b_c / b)^2 away from it, as spin's part of the bend does.)
        float edgeRatio = bc / max(b, bc);
        float shifted = (b - (bc - 5.19615242 * m) * edgeRatio * edgeRatio) / m;
        float turnAll = hole_turn(r / m, shifted, inward);
        float share = clamp(massShare(-t0, tEnd - t0, bLine) / max(massShare(-t0, 1e6, bLine), 1e-6), 0.0, 1.0);
        float bend = turnAll * share;
        vec3 inwardDir = -off / max(bLine, 1e-6);
        // The disk's far side, on the line after it's bent (seen over the top and under the bottom).
        if (reaches && disk.a < 0.999) {
            vec3 after = normalize(cos(bend) * dir + sin(bend) * inwardDir);
            float tBack;
            vec4 back = hole_diskHit(at, globals, near, after, 1e30, tBack);
            if (back.a > 0.0) {
                disk = vec4(mix(back.rgb, disk.rgb, disk.a), back.a + disk.a * (1.0 - back.a));
                diskAt = min(diskAt, t0 + tBack);
            }
        }
        if (bLine > 1e-6) lensBend(ray, inwardDir, bend, from + dir * clamp(t0 + pivotAlong(-t0, tEnd - t0, bLine), 0.0, tEnd));
    }
    if (disk.a > 0.0) {
        // Glowing gas: its light tone-mapped (it can be far brighter than the frame), and as opaque as it is bright
        // (its faint, cool outskirts see-through, not a dull sheet).
        vec3 light = vec3(1.0) - exp(-disk.rgb);
        float glowing = smoothstep(0.02, 0.45, max(light.r, max(light.g, light.b)));
        lensEmit(ray, light, clamp(disk.a * glowing, 0.0, 1.0), diskAt);
    }
}
