// A black hole (HoleModule), alone. Its light is Kerr's, exactly (whatever its spin: the slowest as if 0.01), worked
// out once a frame round it into its table (lens_tables/hole.glsl; the closed forms, kerr.glsl): whether light's
// captured (its own escape test, sharp at the shadow's edge), where it goes far off (turned toward it there), where
// its own path crosses the disk's plane (the near side, the far side over the top and under the bottom, the photon
// ring; light falling in too), shifted as Kerr has it, and where along that path it meets the world near the hole.
// Light that meets the frame before its nearest is bent by only the share it's built up by then. The nearest have
// tables; a hole beyond them is a mass's bending round its shadow.
//
// Its record (HoleModule): 0 centre, 3 M, 4 alpha, 7 beta, 10 disk (brightness, inner, outer, sense), 14 shadow's
// edge (SHADOW_BINS), then its disk's temperatures (DISK_SAMPLES), then its spin (a/M), its table's slot (-1: none) its
// gas's clock, its jets (how bright, how long) and its glare (how bright, how wide, radians). Globals: 0 scheme, 1 colours.

// (kerr.glsl: the lens's own include has it, once for every module.)










// How wide of a hole (M) light passes that's bent as a mass bends it.
const float HOLE_WIDE = 200.0;

// The shadow's edge (M) at angle [phi] (radians from +alpha toward +beta), between its bins.
float hole_shadowEdge(int at, float phi) {
    float x = phi / (2.0 * PI) * float(SHADOW_BINS) - 0.5;
    int k0 = int(floor(x));
    float f = x - float(k0);
    int a = (k0 % SHADOW_BINS + SHADOW_BINS) % SHADOW_BINS;
    int b = (a + 1) % SHADOW_BINS;
    return mix(lensData(at + 14 + a), lensData(at + 14 + b), f);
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
    // The disk, where the orbit crosses the equator: each crossing in turn, nearest first, its light as the table has
    // it (lit there: what it takes isn't carried through every pixel).
    // (Laid over each other here, nearest first, premultiplied: one layer, at the nearest.)
    if (lensData(at + 10) > 0.0) {
        // (Each of its tables read as itself: one read each.)
        vec2 tuv = (uv + 0.5) / vec2(LENS_TABLES_WIDTH, LENS_TABLES_HEIGHT);
        vec4 far = texture(LensTable5, tuv);
        vec4 disk = vec4(0.0);
        float first = 1e30;
        for (int k = 0; k < 3; k++) {
            vec4 light = texture(LensTable3, tuv);
            if (k == 0) light = texture(LensTable1, tuv);
            else if (k == 1) light = texture(LensTable2, tuv);
            // (One only on the near side unless the light gets as far as the hole.)
            if (k > 0 && !reaches) break;
            if (light.a <= 0.001) continue;
            // (What hides it: the world met along its path first (the table's already dropped those past it); else
            // what the frame shows along the line of sight.)
            if (!tabled && far[k] > ray.sceneAt) break;
            if (first > 1e29) first = far[k];
            disk += (1.0 - disk.a) * light;
        }
        if (disk.a > 0.0) lensEmit(ray, disk.rgb / disk.a, disk.a, first);
    }
    if (meets) {
        // (Past whatever light's in front: the disk's crossings are all before it.)
        lensLook(ray, 1e28, LOOK_POINT, -1, world.xyz, ray.dir);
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

// Its glare, its disk's light from too far to see its shape; and its jets, out along its axis (+y) both ways, in knots going outward.
void hole_jets(int at, inout LensRay ray) {
    int last = at + 17 + SHADOW_BINS + DISK_SAMPLES;
    float glare = lensData(last + 2);
    if (glare > 0.0) {
        vec3 to = lensVec3(at) - ray.eye;
        float t0 = dot(to, ray.dir);
        if (t0 > 0.0 && ray.sceneAt > length(to)) {
            float q = length(ray.dir * t0 - to) / (length(to) * lensData(last + 3));
            float light = 0.35 * exp(-6.0 * q * q) + exp(-60.0 * q * q);
            if (light > 0.002) lensGlow(ray, vec3(0.92, 0.94, 1.0) * light * glare);
        }
    }
    float bright = lensData(last);
    if (bright <= 0.0) return;
    vec3 toward = lensVec3(at) - ray.eye;
    if (ray.sceneAt < length(toward)) return;
    float reach = lensData(last + 1);
    float along;
    float light = beam_light(ray.dir, toward, vec3(0.0, 1.0, 0.0), reach, 3.0 * lensData(at + 3) + length(toward) * pixelAngle(), 0.035, along);
    if (light < 0.002) return;
    float knots = 0.6 + 0.8 * valueNoise(vec2(abs(along) * 14.0 - LensTime * 0.6, sign(along) * 3.0));
    lensGlow(ray, vec3(0.5, 0.68, 1.0) * light * knots * bright);
}

void hole_solve(int at, int globals, inout LensRay ray) {
    hole_jets(at, ray);
    // Its light: Kerr's, exactly, from its table, if it has one (the nearest do).
    float spin = lensData(at + 14 + SHADOW_BINS + DISK_SAMPLES);
    int slot = int(lensData(at + 15 + SHADOW_BINS + DISK_SAMPLES));
    vec3 centre = lensVec3(at);
    float m = lensData(at + 3);
    float t0 = dot(centre - ray.eye, ray.dir);
    // (Not what passes wider than HOLE_WIDE: hardly bent there, and Kerr's sums past a float's digits.)
    if (slot >= 0 && length(ray.eye + ray.dir * t0 - centre) < HOLE_WIDE * m) {
        hole_kerr(at, globals, ray, spin, slot);
        return;
    }
    // Beyond those (far off, small in view): as a mass, light bent 4M/b toward it (and the next term, 15 pi/4 (M/b)^2),
    // by the share of it picked up before the frame's met; within its shadow's edge, captured. (Its disk isn't drawn.)
    float tEnd = min(ray.sceneAt, 1e6);
    if (tEnd <= 0.0) return;
    vec3 off = ray.eye + ray.dir * t0 - centre;
    float b = length(off);
    if (b < 1e-6) return;
    float phi = atan(dot(off, lensVec3(at + 7)), dot(off, lensVec3(at + 4)));
    if (phi < 0.0) phi += 2.0 * PI;
    if (b <= hole_shadowEdge(at, phi) * m) {
        if (t0 > 0.0 && tEnd > t0 - 2.0 * m) lensCapture(ray, t0);
        return;
    }
    float bend = 4.0 * m / b * (1.0 + 2.945 * m / b) * clamp(massShare(-t0, tEnd - t0, b), 0.0, 1.0);
    if (bend < ray.least) return;
    lensBend(ray, -off / b, bend, ray.eye + ray.dir * clamp(t0 + pivotAlong(-t0, tEnd - t0, b), 0.0, tEnd));
}
