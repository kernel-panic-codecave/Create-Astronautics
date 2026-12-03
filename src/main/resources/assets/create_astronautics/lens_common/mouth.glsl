// A wormhole mouth's light along its own path (MouthModule.common: its table, lens_tables/mouth.glsl, and its pass,
// lens_modules/mouth.glsl, alike): an Ellis throat's closed forms (kerr.glsl's Ellis light).

// Where light's way is at [u] (from the camera): its sweep round the centre, in the plane of [e1] (the camera, from
// the centre) and [across] (the way it's going round).
vec3 mouth_place(EllisPath p, float u, vec3 centre, vec3 e1, vec3 across) {
    float psi = ellis_sweep(p, u);
    return centre + ellis_r(p, u) * (cos(psi) * e1 + sin(psi) * across);
}

// Whether [x] (from the camera) is past what's drawn there: the frame's, where it's on screen; else the capture round
// the mouth ([capture], taken from [captureAt]).
bool mouth_past(vec3 x, int capture, vec3 captureAt) {
    vec3 eye = eyeOffset();
    vec2 at;
    float gap = frameGap(x - eye, eye, at);
    if (gap < 1e30) return gap < 0.0;
    float r = atlasDistance(capture, x - captureAt);
    return r >= 0.0 && length(x - captureAt) >= r;
}

// Light seen at impact parameter [h] from [rc] out, heading in ([inward]) or out, round mouth [at] (its throat [b0],
// its sphere [mouth]): its path [p] (ellis_seen), and its way through the neighbourhood outside the mouth's sphere in
// u, two legs (in: from the camera or where it comes in, to the sphere or where it turns; out: back from there to where
// it leaves): (inFrom, inTo, outFrom, outTo), empty where from >= to.
vec4 mouth_legs(float h, float b0, float mouth, float rc, bool inward, out EllisPath p) {
    p = ellis_seen(h, b0, rc, inward);
    bool enters = inward && h < mouth;
    float uReach = ellis_u(p, ellis_reach(b0, mouth));
    float inFrom = max(p.uc, uReach);
    float inTo = p.k;
    if (enters) inTo = ellis_u(p, mouth);
    float outFrom = 2.0 * p.k - inTo;
    float outTo = 2.0 * p.k - uReach;
    if (!inward) {
        inTo = inFrom;
        outFrom = p.uc;
    }
    // (Through: out in the twin's world, not here.)
    if (enters && h < b0) outTo = outFrom;
    return vec4(inFrom, inTo, outFrom, outTo);
}

// Where along [p]'s legs ([legs], mouth_legs's) light first meets what's drawn (from the camera; w 1, else 0): 12 steps
// a leg, halved in on along the chord, on what's there (no jump in what's drawn there: not an outline).
vec4 mouth_meets(EllisPath p, vec4 legs, vec3 centre, vec3 e1, vec3 across, int capture, vec3 captureAt) {
    vec3 eye = eyeOffset();
    for (int leg = 0; leg < lensLoops(2); leg++) {
        float from = legs.x;
        float to = legs.y;
        if (leg == 1) {
            from = legs.z;
            to = legs.w;
        }
        if (to <= from) continue;
        float du = (to - from) / 12.0;
        vec3 before = mouth_place(p, from, centre, e1, across);
        bool wasPast = mouth_past(before, capture, captureAt);
        for (int i = 1; i < lensLoops(13); i++) {
            vec3 now = mouth_place(p, from + du * float(i), centre, e1, across);
            bool past = mouth_past(now, capture, captureAt);
            if (past && !wasPast) {
                float lo = 0.0;
                float hi = 1.0;
                for (int j = 0; j < lensLoops(10); j++) {
                    float mid = 0.5 * (lo + hi);
                    if (mouth_past(mix(before, now, mid), capture, captureAt)) hi = mid;
                    else lo = mid;
                }
                vec3 hit = mix(before, now, hi);
                vec2 screen;
                float gap = frameGap(hit - eye, eye, screen);
                if (gap >= 1e30 || abs(gap) < 0.03 * length(hit - eye) + 0.5) return vec4(hit, 1.0);
            }
            wasPast = past;
            before = now;
        }
    }
    return vec4(0.0);
}
