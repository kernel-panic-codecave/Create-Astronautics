// A black hole (HoleModule), alone: within its shadow's edge (Bardeen's Kerr edge) light is captured, black; outside
// it, turned toward the hole by Schwarzschild's exact turn from the camera to far off (hole_turn, SchwarzschildView;
// a spinning hole's at the impact parameter shifted to each side's Kerr edge): without limit at the edge, so what's
// behind wraps round the shadow into an Einstein ring. Its disk is met where the light's own orbit crosses the disk's
// plane (hole_along: the orbit itself, from the tables): the near side, the far side (over the top, under the bottom),
// and light wound round once more, the photon ring; light falling in crosses it too, on its way. Light that meets the
// frame before its nearest is bent by only the share it's built up by then.
//
// A spinning hole's light is Kerr's, exactly (hole_kerr: the closed forms, kerr.glsl, worked out once a frame round the
// hole into its table, lens_tables/hole.glsl).
//
// Its record (HoleModule): 0 centre, 3 M, 4 alpha, 7 beta, 10 disk (brightness, inner, outer, sense), 14 shadow's
// edge (SHADOW_BINS), then its disk's temperatures (DISK_SAMPLES), then its spin (a/M) and its table's slot (-1: none).
// Globals: 0 scheme, 1 the gas's clock, 2 colours.

#include create_relativity:kerr

const float HOLE_EDGE = 5.19615242;

// x's place in the tables (SchwarzschildView.columnOf: closer together by the shadow's edge), 0 to 1.
float hole_column(float x) {
    return 1.0 - sqrt(clamp(1.0 - x, 0.0, 1.0));
}

// The 1D tables at place [t] (0 to 1), between their HOLE_TABLE samples.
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

float hole_fallAt(float t) {
    float i = clamp(t, 0.0, 1.0) * float(HOLE_TABLE - 1);
    int k = int(min(floor(i), float(HOLE_TABLE - 2)));
    return mix(HOLE_FALL[k], HOLE_FALL[k + 1], i - float(k));
}

// HolePaths at column [t] and row [w] (each 0 to 1).
vec4 hole_paths(float t, float w) {
    vec2 size = vec2(textureSize(HolePaths, 0));
    return texture(HolePaths, (vec2(t, w) * (size - 1.0) + 0.5) / size);
}

// y's place in the camera's rows (SchwarzschildView.rowOf).
float hole_row(float y) {
    return 1.0 - sqrt(clamp(1.0 - y, 0.0, 1.0));
}

// How far light seen from [r] (M) with impact parameter [b] (M, outside the edge heading in), heading [inward] or
// out, is turned toward the hole, out to far off: exactly (SchwarzschildView: its whole sweep, less the camera's part
// when heading in, less a straight line's, pi - psi, psi the line of sight that has that b from there).
float hole_turn(float r, float b, bool inward) {
    float u = 1.0 / r;
    float psi = asin(clamp(b * sqrt(max(1.0 - 2.0 * u, 1e-6)) * u, 0.0, 1.0));
    if (!inward) psi = PI - psi;
    if (b <= HOLE_EDGE) {
        // (Heading out under the edge: it never turns; its sweep is near enough a straight line's.)
        return asin(clamp(b * u, 0.0, 1.0)) - (PI - psi);
    }
    float x = HOLE_EDGE / b;
    float t = hole_column(x);
    float ut = hole_turnAt(t) / b;
    float camera = asin(clamp(b * u, 0.0, 1.0)) + hole_paths(t, hole_row(u / ut)).r;
    float total = camera;
    if (inward) total = PI + (hole_bendAt(t) - log(max(1.0 - x, 1e-7))) - camera;
    return total - (PI - psi);
}

// Where light seen from [r] (M), impact parameter [b] (M), heading [inward] or out, is once it's swept [phi] round
// the hole from the camera (SchwarzschildView.alongTabled): its u, or -1 if it's gone by then (far off, or fallen
// in). [rising]: +1 while it's heading in (u growing), -1 heading out.
float hole_along(float r, float b, bool inward, float phi, out float rising) {
    float u = 1.0 / r;
    rising = -1.0;
    if (inward) rising = 1.0;
    if (b > HOLE_EDGE) {
        float x = HOLE_EDGE / b;
        float t = hole_column(x);
        float ut = hole_turnAt(t) / b;
        float halfSweep = 0.5 * (PI + hole_bendAt(t) - log(max(1.0 - x, 1e-7)));
        float camera = asin(clamp(b * u, 0.0, 1.0)) + hole_paths(t, hole_row(u / ut)).r;
        float s = camera - phi;
        if (inward) {
            s = camera + phi;
            if (s > halfSweep) {
                s = 2.0 * halfSweep - s;
                rising = -1.0;
            }
        }
        if (s < 0.0) return -1.0;
        return ut * hole_paths(t, s / halfSweep).g;
    }
    float xf = b / HOLE_EDGE;
    float tf = hole_column(xf);
    float halfFall = hole_fallAt(tf) - log(max(1.0 - xf, 1e-7));
    float cameraFall = asin(clamp(b * u, 0.0, 1.0)) + hole_paths(tf, 2.0 * u).b;
    float sf = cameraFall - phi;
    if (inward) sf = cameraFall + phi;
    if (sf < 0.0 || sf > halfFall) return -1.0;
    return 0.5 * hole_paths(tf, sf / halfFall).a;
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

// How the disk's light at [rel] (from the centre, in its plane; [r] out) is shifted reaching the camera along [dir]
// (the light's way there, from the camera: it comes back along -dir), Schwarzschild's, and how fast the gas comes
// toward it (of c): its speed along the light's way back.
vec2 hole_diskShift(int at, vec3 rel, float r, vec3 dir) {
    float sense = lensData(at + 13);
    float m = lensData(at + 3);
    // The gas's orbit: Keplerian speed (of c) round the hole, counter-clockwise seen from above for +1.
    float rm = r / m;
    float speed = clamp(sqrt(1.0 / max(rm - 2.0, 1e-3)), 0.0, 0.95);
    vec3 along = sense * normalize(cross(vec3(0.0, 1.0, 0.0), vec3(rel.x, 0.0, rel.z)));
    float toward = dot(along, -dir);
    return vec2(sqrt(max(1.0 - 3.0 / rm, 0.05)) * sqrt(1.0 - speed * speed) / (1.0 - speed * toward), speed * toward);
}

// The disk's light at [rel] (from the centre, in its plane; [r] out), [shift]ed (seen over emitted) and its gas coming
// toward the camera at [approach] (of c): rgb, and cover (a).
vec4 hole_diskLight(int at, int globals, vec3 rel, float r, float shift, float approach) {
    float brightness0 = lensData(at + 10);
    float inner = lensData(at + 11);
    float outer = lensData(at + 12);
    float sense = lensData(at + 13);
    float m = lensData(at + 3);
    float heat = hole_temperature(at, r);
    // The gas's turbulence, turning with it.
    float angle = atan(rel.z, rel.x) - sense * sqrt(m / (r * r * r)) * lensData(globals + 1);
    float swirl = 0.65 + 0.55 * valueNoise(vec2(log(r) * 9.0, angle * 6.0 / PI)) + 0.2 * valueNoise(vec2(log(r) * 23.0, angle * 15.0 / PI));
    float brightness = brightness0 * swirl;
    int scheme = int(lensData(globals));
    vec3 light;
    if (scheme == 1) {
        // The film look: by heat alone, a little brighter coming toward you.
        light = hole_gradient(globals, heat) * heat * heat * 1.6 * brightness * (1.0 + 0.35 * approach);
    } else if (scheme == 2) {
        light = hole_gradient(globals, clamp(heat * shift, 0.0, 1.0)) * pow(heat, 2.5) * pow(shift, 4.0) * 4.0 * brightness;
    } else {
        // Blackbody light at its temperature (the inner edge's ~6500 K at Eddington: white to orange to red outward),
        // shifted, and beamed (g^4); its brightness falling off more gently than T^4, to be seen.
        float kelvin = 6500.0 * pow(brightness0, 0.25) * heat * shift;
        light = blackbody(kelvin) * pow(heat, 2.5) * pow(shift, 4.0) * 4.0 * brightness;
    }
    // (Its outer edge fades out; its inner edge, the ISCO, is sharp.)
    float x = (r - inner) / (outer - inner);
    float cover = 1.0 - smoothstep(0.75, 1.0, x);
    return vec4(light, cover);
}

// The disk where the light's orbit (seen from [r] M, impact parameter [b] M, heading [inward] or out; its plane
// [e1] from the hole to the camera, [e2] the way it goes round) crosses its plane: each crossing in turn, nearest
// first, its light over what's behind; [first]: how far from the camera the first one seen is (blocks).
vec4 hole_disk(int at, int globals, vec3 centre, vec3 from, float r, float b, bool inward, vec3 e1, vec3 e2, float sceneAt, bool reaches, out float first) {
    first = 1e30;
    vec4 disk = vec4(0.0);
    if (lensData(at + 10) <= 0.0) return disk;
    float m = lensData(at + 3);
    float inner = lensData(at + 11);
    float outer = lensData(at + 12);
    // Where the plane's directions, cos phi e1 + sin phi e2, are level: the first after the camera, then each halfSweep turn.
    float phi0 = atan(-e1.y, e2.y);
    if (phi0 <= 0.0) phi0 += PI;
    for (int k = 0; k < 3; k++) {
        float phi = phi0 + float(k) * PI;
        float rising;
        float u = hole_along(r, b, inward, phi, rising);
        if (u <= 0.0) break;
        vec3 n = cos(phi) * e1 + sin(phi) * e2;
        float radius = m / u;
        vec3 point = centre + n * radius;
        float far = length(point - from);
        // (What the frame shows in front hides it: the first crossing if it's past that, the rest unless it reaches the hole.)
        if (far > sceneAt || (k > 0 && !reaches)) break;
        if (radius < inner || radius > outer) continue;
        // The light's way there: along its orbit, du/dphi = rising sqrt(1/b^2 - u^2 + 2u^3), its radial part -du/dphi / u^2 to its across part 1/u.
        float slope = rising * sqrt(max(1.0 / (b * b) - u * u + 2.0 * u * u * u, 0.0));
        vec3 across = -sin(phi) * e1 + cos(phi) * e2;
        vec3 dir = normalize(-slope / (u * u) * n + across / u);
        vec2 shift = hole_diskShift(at, n * radius, radius, dir);
        vec4 hit = hole_diskLight(at, globals, n * radius, radius, shift.x, shift.y);
        if (hit.a <= 0.0) continue;
        if (first > 1e29) first = far;
        disk = vec4(disk.rgb + (1.0 - disk.a) * hit.a * hit.rgb, disk.a + (1.0 - disk.a) * hit.a);
        if (disk.a >= 0.999) break;
    }
    if (disk.a > 0.0) disk.rgb /= disk.a;
    return disk;
}

// The disk's light met along the way ([disk]: its light, rgb, over its cover, a), the first of it [diskAt] along.
void hole_emitDisk(inout LensRay ray, vec4 disk, float diskAt) {
    if (disk.a <= 0.0) return;
    // Glowing gas, its light tone-mapped (it can be far brighter than the frame). It's opaque (a thin disk is, however
    // faint: a receding side dimmed by its beaming still hides what's behind); stylized, as opaque as it is bright, its
    // faint outskirts and dimmed side see-through.
    vec3 light = vec3(1.0) - exp(-disk.rgb);
    float cover = disk.a;
    if (LensStylized == 1) cover *= smoothstep(0.02, 0.45, max(light.r, max(light.g, light.b)));
    lensEmit(ray, light, clamp(cover, 0.0, 1.0), diskAt);
}

// A spinning hole (spin [a], a/M), exactly, from its table (lens_tables/hole.glsl, its [slot]: light's Kerr orbit back from
// the camera, worked out once a frame round the hole): whether it's captured, by its own escape test (sharp at the
// shadow's edge); where it goes far off; its disk where the orbit crosses the equator, its light shifted as Kerr has it.
void hole_kerr(int at, int globals, inout LensRay ray, float a, int slot) {
    vec3 centre = lensVec3(at);
    float m = lensData(at + 3);
    vec3 from = ray.eye;
    vec3 dir = ray.dir;
    vec3 toHole = centre - from;
    float tEnd = min(ray.sceneAt, 1e6);
    if (tEnd <= 0.0) return;
    float t0 = dot(toHole, dir);
    vec3 off = from + dir * t0 - centre;
    float bLine = length(off);
    bool reaches = t0 > 0.0 && tEnd > t0 - 2.0 * m;
    vec3 er;
    vec3 et;
    vec3 ep;
    vec3 place = kerr_place(a, -toHole / m, er, et, ep);
    bool escapes = kerr_escapes(a, place.x, place.y, vec3(dot(dir, er), dot(dir, et), dot(dir, ep)));
    // Its place in the table: its angle from the centre (psi), and round it (chi), as the table has them.
    vec3 h = normalize(toHole);
    vec3 a1;
    vec3 b1;
    kerr_axes(h, lensVec3(at + 4), a1, b1);
    float psi = acos(clamp(dot(dir, h), -1.0, 1.0));
    float chi = atan(dot(dir, b1), dot(dir, a1));
    if (chi < 0.0) chi += 2.0 * PI;
    float row = float(HOLE_TABLE_Y + slot * HOLE_TABLE_ROWS) + chi / (2.0 * PI) * float(HOLE_TABLE_ROWS - 1);
    float pc = lensTable(0, vec2(0.0, row)).w;
    vec2 uv = vec2(kerr_uOf(psi, pc) * float(HOLE_TABLE_COLS - 1), row);
    // Where it meets the world, from the table (along its own path), if its line of sight gets as far as the hole's
    // neighbourhood before what the frame shows: nearer, the frame's as it is, bent as below.
    float outer = lensData(at + 12);
    float reach = kerr_reach(outer / m) * m;
    float tIn = t0 - sqrt(max(reach * reach - bLine * bLine, 0.0));
    bool tabled = bLine < reach && ray.sceneAt > tIn;
    vec4 world = lensTable(4, uv);
    // (Only where every place round it in the table met something too: along the edge of what's met, where the
    // table's places would show as steps, the line of sight's own way, below, keeps it sharp.)
    bool meets = tabled && world.w > 0.999;
    // The disk, where the orbit crosses the equator: each crossing in turn, nearest first.
    if (lensData(at + 10) > 0.0) {
        float inner = lensData(at + 11);
        vec4 disk = vec4(0.0);
        float first = 1e30;
        for (int k = 0; k < 3; k++) {
            vec4 crossing = lensTable(k + 1, uv);
            // (None: none after it either. One only on the near side unless the light gets as far as the hole.)
            if (crossing.z <= 0.0 || (k > 0 && !reaches)) break;
            float rs = sqrt(max(dot(crossing.xy, crossing.xy) - a * a, 0.0));
            if (rs * m < inner || rs * m > outer) continue;
            vec3 point = vec3(crossing.x, 0.0, crossing.y) * m;
            float far = length(centre + point - from);
            // (What hides it: the world met along its path first (the table's already dropped those past it); else
            // what the frame shows along the line of sight.)
            if (!tabled && far > ray.sceneAt) break;
            vec4 hit = hole_diskLight(at, globals, point, rs * m, crossing.z, crossing.w);
            if (hit.a <= 0.0) continue;
            if (first > 1e29) first = far;
            disk = vec4(disk.rgb + (1.0 - disk.a) * hit.a * hit.rgb, disk.a + (1.0 - disk.a) * hit.a);
            if (disk.a >= 0.999) break;
        }
        if (disk.a > 0.0) hole_emitDisk(ray, vec4(disk.rgb / disk.a, disk.a), first);
    }
    if (meets) {
        // (Past whatever light's in front: the disk's crossings are all before it.)
        lensView(ray, lensColourAt(world.xyz), 1e28);
        return;
    }
    if (!escapes) {
        if (reaches) lensCapture(ray, t0);
        return;
    }
    // Where it goes far off, and the turn there from the line of sight, by the share of it picked up before what the
    // frame shows.
    vec3 away = normalize(lensTable(0, uv).xyz);
    float turn = acos(clamp(dot(away, dir), -1.0, 1.0));
    float share = clamp(massShare(-t0, tEnd - t0, bLine) / max(massShare(-t0, 1e6, bLine), 1e-6), 0.0, 1.0);
    lensBend(ray, away, turn * share, from + dir * clamp(t0 + pivotAlong(-t0, tEnd - t0, bLine), 0.0, tEnd));
}

void hole_solve(int at, int globals, inout LensRay ray) {
    // (A spinning hole's light: Kerr's, exactly, from its table, if it has one (the nearest KERR_SLOTS do); else
    // Schwarzschild's below, shifted.)
    float spin = lensData(at + 14 + SHADOW_BINS + DISK_SAMPLES);
    int slot = int(lensData(at + 15 + SHADOW_BINS + DISK_SAMPLES));
    if (abs(spin) > 0.01 && slot >= 0) {
        hole_kerr(at, globals, ray, spin, slot);
        return;
    }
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
    // (Whether it gets as far as the hole, nothing drawn nearer: then it can fall in, and pass its disk's far side.)
    bool reaches = inward && tEnd > t0 - 2.0 * m;
    // (Schwarzschild's at the impact parameter shifted by how far this side's shadow edge is from Schwarzschild's: a
    // spinning hole's edge, nearer on the side turning toward the light; full by the edge, fading as (b_c / b)^2 away
    // from it, as spin's part of the bend does.)
    float edgeRatio = bc / max(b, bc);
    float shifted = (b - (bc - HOLE_EDGE * m) * edgeRatio * edgeRatio) / m;
    // The disk, where the light's own orbit crosses it.
    vec3 e1 = -toHole / length(toHole);
    vec3 e2 = dir - e1 * dot(dir, e1);
    if (length(e2) > 1e-6) {
        float diskAt;
        vec4 disk = hole_disk(at, globals, centre, from, r / m, shifted, inward, e1, normalize(e2), ray.sceneAt, reaches, diskAt);
        hole_emitDisk(ray, disk, diskAt);
    }
    if (inward && b <= bc) {
        if (reaches) lensCapture(ray, t0);
        return;
    }
    // Its turn, exactly, from here to far off, by the share of it picked up before what the frame shows.
    float turnAll = hole_turn(r / m, shifted, inward);
    float share = clamp(massShare(-t0, tEnd - t0, bLine) / max(massShare(-t0, 1e6, bLine), 1e-6), 0.0, 1.0);
    if (bLine > 1e-6) lensBend(ray, -off / bLine, turnAll * share, from + dir * clamp(t0 + pivotAlong(-t0, tEnd - t0, bLine), 0.0, tEnd));
}
