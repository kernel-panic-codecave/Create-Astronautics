// A wormhole mouth (MouthModule), alone. Seen through (its view's slot, captures round it and its twin): an Ellis
// throat all the way out (physics-core Throat): light meeting its sphere goes down the throat, through (h < b0) to
// what's round the twin, out of its far side the way it was going, or back out of this mouth, swept round, to what's
// round here (its Einstein ring where h ~ b0, light winding round the throat); light passing is bent at its nearest by
// the throat's flare toward it (its sweep less pi), fading out as (b0/h)^2, and at the sphere just what light going in
// is turned by there, so there's no edge. Light swept back out on this side goes on from the sphere (lensOnward), so
// what's past it is every source's to bend again. Not seen through: Ellis bending round its throat, and through its pass
// radius Immersive Portals' far side, as drawn.
//
// Seen through, from the camera, round it (ellis_reach): exactly, from its table (lens_tables/mouth.glsl, worked out
// once a frame): where light goes, along its own path, and the world it meets on the way.
//
// Its record: 0 centre, 3 b0, 4 tunnel, 5 mouth radius, 6 slot (-1: not seen through), 7 its table's slot (-1: none).

// (kerr.glsl: the lens's own include has it, once for every module.)

// Light's whole sweep round a throat (radians, far off to far off) at x = h/b0, through a tunnel [tunnel] throats long:
// the table's (the flares'), and through, the tunnel's own, (T/b0) x / sqrt(1 - x^2); past the table, Ellis's weak
// field, pi + pi / (4x^2).
float mouth_sweep(float x, float tunnel) {
    float t;
    int base;
    if (x < 1.0) {
        t = 1.0 - pow(max(1.0 - x, 0.0), 1.0 / 3.0);
        base = 0;
    } else {
        if (x >= THROAT_REACH) return PI + PI / (4.0 * x * x);
        t = pow(clamp((x - 1.0) / (THROAT_REACH - 1.0), 0.0, 1.0), 1.0 / 3.0);
        base = THROAT_TABLE;
    }
    float i = t * float(THROAT_TABLE - 1);
    int k = int(min(floor(i), float(THROAT_TABLE - 2)));
    float sweep = mix(THROAT_SWEEP[base + k], THROAT_SWEEP[base + k + 1], i - float(k));
    if (x < 1.0) sweep += tunnel * x / sqrt(max(1.0 - x * x, 1e-6));
    return sweep;
}

// Ellis bending of light passing at [b] (> a) a throat [a]: (pi/2)((1 - a^2/b^2)^-1/2 - 1), held under 3pi/4.
float mouth_bending(float b, float a) {
    float q = a / b;
    return min(0.5 * PI * (inversesqrt(max(1.0 - q * q, 1e-6)) - 1.0), 0.75 * PI);
}

// Light from the camera round mouth [at] (its view's [view], its table's [slot]), from its table, if it gets as far as
// the neighbourhood before what the frame shows; false if it doesn't, or isn't from the camera (sent on from elsewhere:
// the table's the camera's).
bool mouth_fromTable(int at, inout LensRay ray, vec3 centre, float b0, float mouth, int view, int slot) {
    vec3 eye = eyeOffset();
    vec3 moved = ray.eye - eye;
    if (dot(moved, moved) > 1e-6) return false;
    vec3 rel = eye - centre;
    float rc = length(rel);
    vec3 dir = ray.dir;
    float t0 = -dot(rel, dir);
    float h = length(rel + dir * t0);
    float reach = ellis_reach(b0, mouth);
    float edge = sqrt(max(reach * reach - h * h, 0.0));
    if (h >= reach || t0 + edge <= 0.0 || ray.sceneAt < t0 - edge) return false;
    // Its place in the table: out from the line to the centre (psi), round it (chi), as the table has them; held to
    // its own side of the ring (through or not), so the two aren't mixed between the table's places.
    vec3 toward = -rel / rc;
    vec3 a1;
    vec3 b1;
    ellis_axes(toward, a1, b1);
    float psi = acos(clamp(dot(dir, toward), -1.0, 1.0));
    float chi = atan(dot(dir, b1), dot(dir, a1));
    if (chi < 0.0) chi += 2.0 * PI;
    float pc = asin(clamp(b0 / rc, 0.0, 1.0));
    float col = kerr_uOf(psi, pc) * float(MOUTH_TABLE_COLS - 1);
    float ring = floor(0.5 * float(MOUTH_TABLE_COLS - 1));
    bool through = t0 > 0.0 && h < b0;
    if (through) col = min(col, ring);
    else col = max(col, ring + 1.0);
    vec2 uv = vec2(col, float(MOUTH_TABLE_Y + slot * MOUTH_TABLE_ROWS) + chi / (2.0 * PI) * float(MOUTH_TABLE_ROWS - 1));
    // Where it meets the world along its way: where the table says it's met round here (any of its places), looked for
    // along this pixel's own path (the table's points between places are no answer where what they meet jumps: an
    // edge, a leaf's holes), so what's there's sharp to the pixel.
    // (Its places and theirs either side: where it's met stops between two places, a pixel by the one that's not
    // still looks.)
    float near = max(lensTable(4, uv).w, max(lensTable(4, uv + vec2(1.0, 0.0)).w, lensTable(4, uv - vec2(1.0, 0.0)).w));
    near = max(near, max(lensTable(4, uv + vec2(0.0, 1.0)).w, lensTable(4, uv - vec2(0.0, 1.0)).w));
    if (near > 0.001) {
        vec3 e1 = rel / rc;
        vec3 across = dir - e1 * dot(dir, e1);
        if (dot(across, across) < 1e-12) across = a1;
        EllisPath p;
        vec4 legs = mouth_legs(h, b0, mouth, rc, t0 > 0.0, p);
        int capture = CAPTURE_NEAR + view;
        vec4 world = mouth_meets(p, legs, centre, e1, normalize(across), capture, captureCentre(capture));
        if (world.w > 0.5) {
            lensLook(ray, length(world.xyz - eye), LOOK_POINT, capture, world.xyz, dir);
            return true;
        }
    }
    vec3 away = normalize(lensTable(0, uv).xyz);
    vec3 leaves = lensTable(1, uv).xyz;
    if (t0 > 0.0 && h < mouth) {
        // Into its sphere (where the frame's not in front): through, what's round the twin; else back out here, from
        // where it leaves the neighbourhood, on (every source has its say again), or what's round here.
        float tIn = t0 - sqrt(mouth * mouth - h * h);
        if (ray.sceneAt < tIn) return true;
        if (through) lensLook(ray, tIn, LOOK_CAPTURE, CAPTURE_FAR + view, leaves, away);
        else if (ray.mayGoOn) lensOnward(ray, at, tIn, leaves, away);
        else lensLook(ray, tIn, LOOK_NEAR, CAPTURE_NEAR + view, leaves, away);
        return true;
    }
    // Passing: turned the whole way, from where it leaves the neighbourhood.
    float turn = acos(clamp(dot(away, dir), -1.0, 1.0));
    if (turn >= ray.least) lensBend(ray, away, turn, leaves);
    return true;
}

void mouth_solve(int at, int globals, inout LensRay ray) {
    vec3 centre = lensVec3(at);
    float b0 = lensData(at + 3);
    float tunnel = lensData(at + 4);
    float mouth = lensData(at + 5);
    int slot = int(lensData(at + 6));
    vec3 from = ray.eye;
    vec3 dir = ray.dir;
    if (slot < 0) {
        // (Its pass radius: where Immersive Portals carries light through.)
        float a = b0 * 1.05;
        float t0 = dot(centre - from, dir);
        if (t0 <= 0.0 || ray.sceneAt < t0 - a) return;
        vec3 near = from + dir * t0;
        vec3 off = near - centre;
        float b = length(off);
        if (b <= a) {
            lensKeep(ray, t0 - a);
            return;
        }
        float bend = mouth_bending(b, a);
        if (bend >= ray.least) lensBend(ray, -off / b, bend, near);
        return;
    }
    vec3 rel = from - centre;
    // (From inside the mouth: Immersive Portals' view.)
    if (dot(rel, rel) < mouth * mouth) return;
    int tableSlot = int(lensData(at + 7));
    if (tableSlot >= 0 && mouth_fromTable(at, ray, centre, b0, mouth, slot, tableSlot)) return;
    float t0 = -dot(rel, dir);
    float h = length(rel + dir * t0);
    if (h < mouth && t0 > 0.0) {
        float tIn = t0 - sqrt(mouth * mouth - h * h);
        if (ray.sceneAt < tIn) return;
        vec3 onSphere = rel + dir * tIn;
        vec3 w = onSphere / mouth;
        float x = h / b0;
        vec3 tang = dir - w * dot(dir, w);
        float tl = length(tang);
        if (tl > 1e-6) tang /= tl;
        else {
            vec3 across = vec3(1.0, 0.0, 0.0);
            if (abs(w.y) < 0.9) across = vec3(0.0, 1.0, 0.0);
            tang = normalize(cross(w, across));
        }
        // (Its whole sweep, less the straight lines' outside the sphere, asin(h/R) each way: so straight lines in
        // and out of the sphere, swept round its centre between, are light's paths far off.)
        float sweep = mouth_sweep(x, tunnel / b0) - 2.0 * asin(clamp(h / mouth, 0.0, 1.0));
        vec3 we = cos(sweep) * w + sin(sweep) * tang;
        vec3 te = -sin(sweep) * w + cos(sweep) * tang;
        float sb = clamp(h / mouth, 0.0, 1.0);
        vec3 outward = sqrt(1.0 - sb * sb) * we + sb * te;
        // (Out from where it leaves the mouth's sphere. Through: out of the twin's opposite side, so its world is
        // this one's turned through its centre.)
        // Swept round and back out here: on from there, where the other sources have their say (one behind this one
        // is seen round it, lensed), unless it's been sent on enough; then what's round here, as captured.
        if (x >= 1.0 && ray.mayGoOn) {
            lensOnward(ray, at, tIn, centre + mouth * we, outward);
            return;
        }
        // (Through: out of the twin's opposite side, its capture's, seen from its centre; back out here: what's round
        // here, the frame where it lands on it, else the capture.)
        if (x < 1.0) lensLook(ray, tIn, LOOK_CAPTURE, CAPTURE_FAR + slot, -mouth * we, -outward);
        else lensLook(ray, tIn, LOOK_NEAR, CAPTURE_NEAR + slot, centre + mouth * we, outward);
        return;
    }
    // Passing: bent toward its centre by the flare, by the share of it picked up on the way.
    float bendAll = mouth_sweep(h / b0, 0.0) - PI;
    if (bendAll < ray.least) return;
    float tEnd = min(ray.sceneAt, 1e6);
    if (tEnd <= 0.0) return;
    vec3 closest = from + dir * t0 - centre;
    float bend = bendAll * clamp(flareShare(-t0, tEnd - t0, h), 0.0, 1.0);
    lensBend(ray, -closest / h, bend, from + dir * clamp(t0 + pivotAlong(-t0, tEnd - t0, h), 0.0, tEnd));
}
