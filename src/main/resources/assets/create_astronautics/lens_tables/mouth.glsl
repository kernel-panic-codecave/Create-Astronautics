// A seen-through wormhole mouth's table (MouthModule.table; read by lens_modules/mouth.glsl): its light round it,
// exactly (an Ellis throat, kerr.glsl), worked out once a frame at MOUTH_TABLE_COLS by MOUTH_TABLE_ROWS places round
// it as the camera sees it: out from the line to its centre (psi, laid out as a hole's, its ring, where light winds
// round the throat, at the middle) and round that line (chi). 0: where light goes far off (unit; through, in the
// twin's world, turned through its centre), w 1 through; 1: where it leaves: through, the twin's mouth's sphere (from
// the twin's centre); else where it leaves the neighbourhood (ellis_reach; from the camera). 4: where along its own
// path through the neighbourhood (outside the mouth's sphere: inside it's the throat) it meets the world (from the
// camera; w 1, else 0).

// (kerr.glsl: the lens's own include has it, once for every module.)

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
    EllisPath p;
    vec4 legs = mouth_legs(h, b0, mouth, rc, inward, p);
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
        Table1 = vec4(eye, 0.0);
        if (legs.w > legs.z) Table1 = vec4(mouth_place(p, legs.w, centre, e1, across), 0.0);
    }
    // Where it meets the world along its own path (the pass looks again, along its own: this says where it's worth it).
    int capture = CAPTURE_NEAR + view;
    Table4 = mouth_meets(p, legs, centre, e1, across, capture, captureCentre(capture));
}
