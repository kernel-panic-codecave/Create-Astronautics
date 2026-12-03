#veil:buffer veil:camera VeilCamera

// The hole's table (read by lens_modules/hole.glsl): for each of up to KERR_SLOTS spinning holes in view, light round
// it, exactly (Kerr, kerr.glsl), once a frame at KERR_COLS by KERR_ROWS places round it as the camera sees it, not at
// every pixel. Its row's shadow edge (bisected on the escape test the pass uses itself); and at each place, where the
// light goes far off and where it crosses the disk's plane (up to three times), with the disk's light's shift there
// and the gas's speed toward the camera. Table0: where it goes (world, unit; the line of sight itself if it falls
// in), and the edge psi_c; Table1-3: each crossing, (x, z) from the centre in the disk's plane (M), its shift, the
// gas's speed toward the camera (of c); (1e4, 1e4, 0, 0) for none.

#include create_relativity:lens_core
#include create_relativity:kerr

uniform int HoleTableCount;         // holes tabled this frame
uniform vec4 HoleTableRecords;      // each one's record in LensData
uniform vec4 HoleTableSpins;        // and its spin (a/M, signed)

layout(location = 0) out vec4 Table0;
layout(location = 1) out vec4 Table1;
layout(location = 2) out vec4 Table2;
layout(location = 3) out vec4 Table3;

void main() {
    vec4 none = vec4(1e4, 1e4, 0.0, 0.0);
    Table0 = vec4(0.0, 0.0, 1.0, 0.0);
    Table1 = none;
    Table2 = none;
    Table3 = none;
    ivec2 cell = ivec2(gl_FragCoord.xy);
    int slot = cell.y / KERR_ROWS;
    if (slot >= HoleTableCount) return;
    int at = int(HoleTableRecords[slot]);
    float a = HoleTableSpins[slot];
    vec3 centre = lensVec3(at);
    float m = lensData(at + 3);
    vec3 eye = eyeOffset();
    vec3 toHole = centre - eye;
    vec3 h = normalize(toHole);
    vec3 a1;
    vec3 b1;
    kerr_axes(h, lensVec3(at + 4), a1, b1);
    vec3 er;
    vec3 et;
    vec3 ep;
    vec3 place = kerr_place(a, -toHole / m, er, et, ep);
    float r = place.x;
    float theta = place.y;
    float phiC = place.z;
    float chi = 2.0 * PI * float(cell.y - slot * KERR_ROWS) / float(KERR_ROWS - 1);
    vec3 across = cos(chi) * a1 + sin(chi) * b1;
    // Its row's shadow edge: from the centre (falling in) out to square across (heading out: away), halved in on.
    float lo = 0.0;
    float hi = 0.5 * PI;
    for (int i = 0; i < kerr_most(24); i++) {
        float mid = 0.5 * (lo + hi);
        vec3 d = cos(mid) * h + sin(mid) * across;
        if (kerr_escapes(a, r, theta, vec3(dot(d, er), dot(d, et), dot(d, ep)))) hi = mid;
        else lo = mid;
    }
    float pc = hi;
    float psi = kerr_psiOf(float(cell.x) / float(KERR_COLS - 1), pc);
    vec3 dir = cos(psi) * h + sin(psi) * across;
    KerrPath p = kerr_seen(a, r, theta, vec3(dot(dir, er), dot(dir, et), dot(dir, ep)));
    float outer = lensData(at + 12);
    float sense = lensData(at + 13);
    // (Light that keeps outside the disk's outer edge can't meet it: its nearest, about its impact parameter
    // sqrt(lambda^2 + eta), a little less where it's bent hard: its crossings aren't looked for.)
    bool looking = lensData(at + 10) > 0.0 && sqrt(p.lambda * p.lambda + max(p.eta, 0.0)) < 1.1 * outer / m + 2.0;
    vec3 away = dir;
    // Each crossing in turn, then where it goes far off: one loop, one phi (each call's inlined).
    for (int k = 0; k < kerr_most(4); k++) {
        float s = p.span;
        float rs = 1e30;
        if (k < 3) {
            if (!looking) continue;
            s = kerr_crossing(p, k);
            if (s < 0.0) {
                looking = false;
                continue;
            }
            rs = kerr_r(p, s);
        } else if (!p.escapes) {
            break;
        }
        float phiW = phiC + kerr_phi(p, s, rs, 6);
        if (k == 3) {
            float u = kerr_cosTheta(p, p.span);
            float sf = sqrt(max(1.0 - u * u, 0.0));
            away = vec3(sf * cos(phiW), u, -sf * sin(phiW));
            break;
        }
        // Its light, seen over emitted: the camera's energy over the gas's, u^t (1 - Omega lambda), the gas on its
        // circular orbit (Omega = +-1/(r^3/2 +- a)); and the gas's speed toward the light's way back, in the frame
        // turning with the hole there.
        float r32 = rs * sqrt(rs);
        float spun = sense * a;
        float omega = sense / (r32 + spun);
        float ut = (r32 + spun) / (pow(rs, 0.75) * sqrt(max(r32 - 3.0 * sqrt(rs) + 2.0 * spun, 1e-4)));
        float shift = p.seenEnergy / (ut * (1.0 - omega * p.lambda));
        float delta = rs * rs - 2.0 * rs + a * a;
        float big = (rs * rs + a * a) * (rs * rs + a * a) - a * a * delta;
        float drag = 2.0 * a * rs / big;
        float lapse = rs * sqrt(max(delta, 1e-6) / big);
        float arm = sqrt(big) / rs;
        float speed = (omega - drag) * arm / lapse;
        float along = p.lambda * lapse / (arm * (1.0 - drag * p.lambda));
        vec2 point = vec2(cos(phiW), -sin(phiW)) * sqrt(rs * rs + a * a);
        vec4 crossing = vec4(point, max(shift, 1e-4), speed * along);
        if (k == 0) Table1 = crossing;
        else if (k == 1) Table2 = crossing;
        else Table3 = crossing;
    }
    Table0 = vec4(away, pc);
}
