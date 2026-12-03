// A seen-through wormhole mouth's table (MouthModule.table; read by lens_modules/mouth.glsl): its light round it,
// exactly (an Ellis throat, kerr.glsl), worked out once a frame at MOUTH_TABLE_COLS by MOUTH_TABLE_ROWS places round
// it as the camera sees it: out from the line to its centre (psi, laid out as a hole's, its ring, where light winds
// round the throat, at the middle) and round that line (chi). 0: where light goes far off (unit; through, in the
// twin's world, turned through its centre), w 1 through; 1: where it leaves: through, the twin's mouth's sphere (from
// the twin's centre); else where it leaves the neighbourhood (ellis_reach; from the camera). 4: where along its own
// path through the neighbourhood (outside the mouth's sphere: inside it's the throat) it meets the world (from the
// camera; w 1, else 0).

// (kerr.glsl: the lens's own include has it, once for every module.)

// Where light's way is at [u] (from the camera): its sweep round the centre, in the plane of [e1] (the camera, from
// the centre) and [across] (the way it's going round).
vec3 mouth_place(EllisPath p, float u, vec3 centre, vec3 e1, vec3 across) {
    float psi = ellis_sweep(p, u);
    return centre + ellis_r(p, u) * (cos(psi) * e1 + sin(psi) * across);
}

// Whether [p] (from the camera) is past what's drawn there: the frame's, where it's on screen; else the capture round
// the mouth ([capture], taken from [captureAt]).
bool mouth_past(vec3 p, int capture, vec3 captureAt) {
    vec3 eye = eyeOffset();
    vec2 at;
    float gap = frameGap(p - eye, eye, at);
    if (gap < 1e30) return gap < 0.0;
    float r = atlasDistance(capture, p - captureAt);
    return r >= 0.0 && length(p - captureAt) >= r;
}

void mouth_table(int at, int globals, ivec2 cell, inout vec4 Table0, inout vec4 Table1, inout vec4 Table2, inout vec4 Table3, inout vec4 Table4, inout vec4 Table5) {
    Table0 = vec4(0.0, 0.0, 1.0, 0.0);
    Table1 = vec4(0.0);
    Table4 = vec4(0.0);
    vec3 centre = lensVec3(at);
    float b0 = lensData(at + 3);
    float tunnel = lensData(at + 4);
    float mouth = lensData(at + 5);
    int view = int(lensData(at + 6));
    vec3 eye = eyeOffset();
    vec3 rel = eye - centre;
    float rc = length(rel);
    // (From inside the mouth's sphere: Immersive Portals' view, not the lens's.)
    if (rc <= mouth || view < 0) return;
    vec3 e1 = rel / rc;
    vec3 a1;
    vec3 b1;
    ellis_axes(-e1, a1, b1);
    // Its place's line of sight: psi out from the line to the centre, chi round it; [across], the way it goes round.
    float chi = 2.0 * PI * float(cell.y) / float(MOUTH_TABLE_ROWS - 1);
    vec3 across = cos(chi) * a1 + sin(chi) * b1;
    float pc = asin(clamp(b0 / rc, 0.0, 1.0));
    float psi = kerr_psiOf(float(cell.x) / float(MOUTH_TABLE_COLS - 1), pc);
    float h = rc * sin(psi);
    bool inward = cos(psi) > 0.0;
    EllisPath p = ellis_seen(h, b0, rc, inward);
    // Into the mouth's sphere if it heads in and turns (or gets through) inside it; through if it's inside the ring.
    bool enters = inward && h < mouth;
    bool through = enters && h < b0;
    float tunnelSweep = 0.0;
    if (through) tunnelSweep = tunnel * h / (b0 * sqrt(max(b0 * b0 - h * h, 1e-12)));
    float uMouth = ellis_u(p, mouth);
    // Far off: swept to u = 2K (and the tunnel's). Through, it's in the twin's world, out of its opposite side.
    float far = ellis_sweep(p, 2.0 * p.k) + tunnelSweep;
    vec3 away = cos(far) * e1 + sin(far) * across;
    if (through) {
        float leaves = ellis_sweep(p, 2.0 * p.k - uMouth) + tunnelSweep;
        Table0 = vec4(-away, 1.0);
        Table1 = vec4(-mouth * (cos(leaves) * e1 + sin(leaves) * across), 1.0);
    } else {
        Table0 = vec4(away, 0.0);
    }
    // Its way through the neighbourhood, outside the mouth's sphere: in, from the camera or where it comes in, to the
    // sphere (or where it turns, outside it); and back out from there (not through: that's in the twin's world).
    float reach = ellis_reach(b0, mouth);
    float uReach = ellis_u(p, reach);
    float inFrom = max(p.uc, uReach);
    float inTo = p.k;
    if (enters) inTo = uMouth;
    float outFrom = 2.0 * p.k - inTo;
    float outTo = 2.0 * p.k - uReach;
    if (!inward) {
        inTo = inFrom;
        outFrom = p.uc;
    }
    if (through) outTo = outFrom;
    if (!through) {
        Table1 = vec4(eye, 0.0);
        if (outTo > outFrom) Table1 = vec4(mouth_place(p, outTo, centre, e1, across), 0.0);
    }
    int capture = CAPTURE_NEAR + view;
    vec3 captureAt = captureCentre(capture);
    for (int leg = 0; leg < kerr_most(2); leg++) {
        float from = inFrom;
        float to = inTo;
        if (leg == 1) {
            from = outFrom;
            to = outTo;
        }
        if (to <= from) continue;
        float du = (to - from) / 12.0;
        vec3 before = mouth_place(p, from, centre, e1, across);
        bool wasPast = mouth_past(before, capture, captureAt);
        for (int i = 1; i < kerr_most(13); i++) {
            vec3 now = mouth_place(p, from + du * float(i), centre, e1, across);
            bool past = mouth_past(now, capture, captureAt);
            if (past && !wasPast) {
                // Halved in on, along the chord; on what's there (no jump in what's drawn there: not an outline).
                float lo = 0.0;
                float hi = 1.0;
                for (int j = 0; j < kerr_most(10); j++) {
                    float mid = 0.5 * (lo + hi);
                    if (mouth_past(mix(before, now, mid), capture, captureAt)) hi = mid;
                    else lo = mid;
                }
                vec3 hit = mix(before, now, hi);
                vec2 screen;
                float gap = frameGap(hit - eye, eye, screen);
                if (gap >= 1e30 || abs(gap) < 0.03 * length(hit - eye) + 0.5) {
                    Table4 = vec4(hit, 1.0);
                    return;
                }
            }
            wasPast = past;
            before = now;
        }
    }
}
