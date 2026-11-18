//@version
// The image stage's geometry shader (ImageStage), last before the fragment shader in a lensed program: each triangle
// passed through as the vertex lens bent it (the vertex shader's, or the tessellation stage's evaluation shader), then
// drawn again at its other images (the light table's other slots: lens_stage_vertex.glsl's relativityStage outputs).
// Triangles whose image isn't the straight one between their corners' are left out here, whole (no check per pixel):
// one straddling a jump in the image (a corner lost in a shadow, or seen through a tube while another's seen past it);
// the tessellation stage makes them small, so what's missing is a sliver. Other images are mirrored: only faces whose fronts are seen (clockwise on screen) are drawn. The program's
// own varyings (renamed relativityStage_<name> on the way in) filled in per program: //@varyings their
// declarations, //@copy each copied from `corner`. Run through Veil's shader processing as
// create_relativity:shaders/stages/image.gsh (shader injections can target it).
// (Instanced, ImageStage.instanced: invocation 0 the triangle itself, invocation k + 1 row k of its other image's split,
// each declaring only a row's vertices: what costs every triangle on Intel is each invocation's declared output.)
//@input
// (At most one other image a triangle: its declared output, max_vertices, costs every triangle through it on Intel,
// drawn again or not. Slots 1 to 3 are the others, the primary's 0.)
// (The other image split into up to RELATIVITY_STAGE_MOST² pieces round its hole: 3 + MOST² + 2 MOST vertices. One
// piece: 4 cost every triangle three times over on Intel, 2026-11-13: lone hole 25 -> 80 ms unsplit.)
//@layout
// (As the lens core declares it: a block's declarations must agree across a program's stages.)
layout(std140) uniform RelativityLens {
    vec4 RelativityLensData[159];
};
//@varyings
//@images
in vec3 relativityStageUnbent[];
in vec3 relativityStageBent[];
flat in float relativityStageChecked[];
// (The pixel check's inputs, where the program's fragment shader has it (particles, clouds: pixel_lens.json); else
// none, and relativityStageLensOut does nothing: ImageStage fills both.)
//@lensOut
in vec4 relativityStageA[];
in vec2 relativityStageB[];
in vec2 relativityStageP[];
in vec4 relativityStageT[];
in vec4 relativityStageH[];
in vec4 relativityStageS[];
in vec4 relativityStageG[];

vec2 relativityStageImage(int corner, int s) {
    if (s == 0) return relativityStageP[corner];
    if (s == 1) return relativityStageA[corner].xy;
    if (s == 2) return relativityStageA[corner].zw;
    return relativityStageB[corner];
}

vec3 relativityStageAt(int corner, vec2 uv) {
    vec2 t = (2.0 * uv / RelativityLensData[7].xy - 1.0) * RelativityLensData[6].xy;
    return normalize(vec3(t, -1.0)) * length(relativityStageUnbent[corner]);
}

void relativityStageEmit(int corner, vec3 at, float checked) {
//@copy
    gl_Position = mat4(RelativityLensData[2], RelativityLensData[3], RelativityLensData[4], RelativityLensData[5]) * vec4(at, 1.0);
    // (A portal view's clipping (Immersive Portals: in the vertex shader, by its unbent place), the last stage's to write.)
    gl_ClipDistance[0] = gl_in[corner].gl_ClipDistance[0];
    // @clip1 gl_ClipDistance[1] = gl_in[corner].gl_ClipDistance[1];
    relativityStageLensOut(relativityStageUnbent[corner], at, checked);
    EmitVertex();
}

// The corners' weights of the point being emitted by relativityStageEmitAt.
vec3 relativityStageW = vec3(1.0, 0.0, 0.0);

void relativityStageEmitAt(vec3 w, vec3 at) {
    relativityStageW = w;
//@blend
    gl_Position = mat4(RelativityLensData[2], RelativityLensData[3], RelativityLensData[4], RelativityLensData[5]) * vec4(at, 1.0);
    gl_ClipDistance[0] = w.x * gl_in[0].gl_ClipDistance[0] + w.y * gl_in[1].gl_ClipDistance[0] + w.z * gl_in[2].gl_ClipDistance[0];
    // @clip1 gl_ClipDistance[1] = w.x * gl_in[0].gl_ClipDistance[1] + w.y * gl_in[1].gl_ClipDistance[1] + w.z * gl_in[2].gl_ClipDistance[1];
    relativityStageLensOut(w.x * relativityStageUnbent[0] + w.y * relativityStageUnbent[1] + w.z * relativityStageUnbent[2], at, 2.0);
    EmitVertex();
}

void relativityStagePass(int corner) {
//@copy
    gl_Position = gl_in[corner].gl_Position;
    relativityStageLensOut(relativityStageUnbent[corner], relativityStageBent[corner], relativityStageChecked[corner]);
    EmitVertex();
}

// Whether the draw is placing vertices the long way round the hole (the player's own image: the block's [11].y bit 2).
bool relativityStageLongWay() {
    return mod(RelativityLensData[11].y, 4.0) > 1.5;
}

// Whether two images (view directions) lie far apart round a hole (xyz its centre) as seen: a triangle whose corners do
// spans its ring, its straight image across the screen, no image of it.
bool relativityStageApart(vec3 a, vec3 b, vec4 hole) {
    vec3 h = normalize(hole.xyz);
    vec3 ua = normalize(a) - h * dot(normalize(a), h);
    vec3 ub = normalize(b) - h * dot(normalize(b), h);
    if (length(ua) < 1e-6 || length(ub) < 1e-6) return false;
    return dot(normalize(ua), normalize(ub)) < 0.5;
}

bool relativityStageApart3(vec3 a, vec3 b, vec3 c, vec4 hole) {
    return relativityStageApart(a, b, hole) || relativityStageApart(b, c, hole) || relativityStageApart(c, a, hole);
}

// Whether the line of sight through a hole's centre crosses the triangle (corners a, b, c, view space, unbent) behind
// the hole: its image a ring round the shadow (the Einstein ring), which no triangle can be; its corners' images on
// every side of the ring, the straight triangle between them over the shadow.
// Whether the line from the camera along unit direction h crosses the triangle (corners a, b, c, view space) farther
// than `beyond`.
bool relativityStageCrossed(vec3 a, vec3 b, vec3 c, vec3 h, float beyond) {
    float far = beyond;
    vec3 e1 = b - a;
    vec3 e2 = c - a;
    vec3 q = cross(h, e2);
    float det = dot(e1, q);
    if (abs(det) < 1e-12) return false;
    float u = dot(-a, q) / det;
    vec3 r = cross(-a, e1);
    float v = dot(h, r) / det;
    if (u < 0.0 || v < 0.0 || u + v > 1.0) return false;
    return dot(e2, r) / det > far;
}

bool relativityStageRinged(vec3 a, vec3 b, vec3 c, vec4 hole) {
    return relativityStageCrossed(a, b, c, normalize(hole.xyz), length(hole.xyz));
}

// Whether view direction d lies in a hole's shadow (xyz its centre, w its r_s) as the camera sees it: within the critical
// angle round it (past 90 degrees inside its photon sphere). No second image is there.
bool relativityStageInShadow(vec3 d, vec4 hole) {
    float rc = length(hole.xyz);
    float u0 = hole.w / rc;
    if (u0 >= 1.0) return true;
    float critical = asin(min(2.59807621 * u0 * sqrt(1.0 - u0), 1.0));
    float shadow = critical;
    if (u0 > 2.0 / 3.0) shadow = 3.14159265 - critical;
    return acos(clamp(dot(normalize(d), hole.xyz / rc), -1.0, 1.0)) < shadow;
}

// Whether view-space point p lies beyond a hole along the line of sight to it.
bool relativityStageBehind(vec3 p, vec4 hole) {
    return dot(p, hole.xyz) > dot(hole.xyz, hole.xyz);
}

// How far (pixels) the straight edge between images (view directions) a and b dips toward a hole (xyz its centre) off
// the arc round it through them: R (1 - cos(delta / 2)), R their angle off the hole, delta theirs round it. Images
// round a hole's ring lie on such arcs; a straight edge across one cuts in toward the shadow.
float relativityStageDip(vec3 a, vec3 b, vec4 hole) {
    vec3 h = normalize(hole.xyz);
    vec3 na = normalize(a);
    vec3 nb = normalize(b);
    vec3 ua = na - h * dot(na, h);
    vec3 ub = nb - h * dot(nb, h);
    if (length(ua) < 1e-6 || length(ub) < 1e-6) return 0.0;
    float delta = acos(clamp(dot(normalize(ua), normalize(ub)), -1.0, 1.0));
    float radius = 0.5 * (acos(clamp(dot(na, h), -1.0, 1.0)) + acos(clamp(dot(nb, h), -1.0, 1.0)));
    return radius * (1.0 - cos(0.5 * delta)) / RelativityLensData[11].x;
}

const float RELATIVITY_STAGE_DIP = 1.5; // pixels an edge may dip off its arc round a hole before it's dropped

// Whether the triangle's image wraps round a hole's ring (no straight triangle can draw it), for the hole its corner
// k's light passes nearest (relativityStageH: w 0 none).
bool relativityStageWraps(int k) {
    vec4 hole = relativityStageH[k];
    if (hole.w <= 0.0) return false;
    vec3 a = relativityStageUnbent[0];
    vec3 b = relativityStageUnbent[1];
    vec3 c = relativityStageUnbent[2];
    // (The long way round, by the camera itself (the player's own image): corners far apart round the ring.)
    if (relativityStageLongWay() && relativityStageApart3(relativityStageBent[0], relativityStageBent[1], relativityStageBent[2], hole)) return true;
    if (relativityStageRinged(a, b, c, hole)) return true;
    // (Behind the hole, its image an arc of the ring, magnified round it: dropped where a straight edge would dip off
    // that arc toward the shadow by more than RELATIVITY_STAGE_DIP pixels (tessellation splits most finer than that).
    // In front, a triangle's seen nearly straight, however wide.)
    if (!(relativityStageBehind(a, hole) && relativityStageBehind(b, hole) && relativityStageBehind(c, hole))) return false;
    vec3 ba = relativityStageBent[0];
    vec3 bb = relativityStageBent[1];
    vec3 bc = relativityStageBent[2];
    return max(relativityStageDip(ba, bb, hole), max(relativityStageDip(bb, bc, hole), relativityStageDip(bc, ba, hole))) > RELATIVITY_STAGE_DIP;
}

// Whether the lens turned the triangle over: its bent corners' winding on screen the reverse of its straight ones'. A
// primary image keeps its orientation (only second images, mirrored, turn), so such a triangle straddles a fold in the
// lens's map (where an arc of the floor's image ends, at the Einstein ring): its image doubles back across it, and the
// straight triangle between its corners is a zig-zag sliver. Not judged with a corner behind the camera.
bool relativityStageFolded() {
    mat4 proj = mat4(RelativityLensData[2], RelativityLensData[3], RelativityLensData[4], RelativityLensData[5]);
    vec4 u0 = proj * vec4(relativityStageUnbent[0], 1.0);
    vec4 u1 = proj * vec4(relativityStageUnbent[1], 1.0);
    vec4 u2 = proj * vec4(relativityStageUnbent[2], 1.0);
    vec4 b0 = proj * vec4(relativityStageBent[0], 1.0);
    vec4 b1 = proj * vec4(relativityStageBent[1], 1.0);
    vec4 b2 = proj * vec4(relativityStageBent[2], 1.0);
    if (u0.w <= 0.0 || u1.w <= 0.0 || u2.w <= 0.0 || b0.w <= 0.0 || b1.w <= 0.0 || b2.w <= 0.0) return false;
    vec2 ua = u1.xy / u1.w - u0.xy / u0.w;
    vec2 ub = u2.xy / u2.w - u0.xy / u0.w;
    vec2 ba = b1.xy / b1.w - b0.xy / b0.w;
    vec2 bb = b2.xy / b2.w - b0.xy / b0.w;
    float straight = ua.x * ub.y - ua.y * ub.x;
    float bent = ba.x * bb.y - ba.y * bb.x;
    if (straight * bent >= 0.0) return false;
    // (Not a face seen within about twice the bend of edge-on: light leaving it bent that much may really show its
    // other side, the camera seeing round it (a pillar's side by a hole), not a fold. Drawn as bent, culled as bent.)
    vec3 a = relativityStageUnbent[0];
    vec3 normal = cross(relativityStageUnbent[1] - a, relativityStageUnbent[2] - a);
    vec3 middle = (a + relativityStageUnbent[1] + relativityStageUnbent[2]) / 3.0;
    if (length(normal) < 1e-12 || length(middle) < 1e-12) return true;
    float facing = abs(dot(normalize(normal), normalize(middle)));
    float bend = 0.0;
    for (int i = 0; i < 3; i += 1) {
        bend = max(bend, acos(clamp(dot(normalize(relativityStageUnbent[i]), normalize(relativityStageBent[i])), -1.0, 1.0)));
    }
    return facing > sin(min(2.0 * bend, 1.5));
}

// The triangle's straight (unbent) winding on screen: positive counter-clockwise (x right, y up); 0 with a corner
// behind the camera.
float relativityStageStraightWinding() {
    mat4 proj = mat4(RelativityLensData[2], RelativityLensData[3], RelativityLensData[4], RelativityLensData[5]);
    vec4 u0 = proj * vec4(relativityStageUnbent[0], 1.0);
    vec4 u1 = proj * vec4(relativityStageUnbent[1], 1.0);
    vec4 u2 = proj * vec4(relativityStageUnbent[2], 1.0);
    if (u0.w <= 0.0 || u1.w <= 0.0 || u2.w <= 0.0) return 0.0;
    vec2 a = u1.xy / u1.w - u0.xy / u0.w;
    vec2 b = u2.xy / u2.w - u0.xy / u0.w;
    return a.x * b.y - a.y * b.x;
}

// A copy (another image) at pa, pb, pc, whose winding on screen is [winding]: mirrored (the reverse of the straight
// triangle's) it's drawn with its corners reversed, else as is, so a face whose front is seen keeps its front to the
// camera either way and culling treats it as the triangle itself. (With two holes an image may be mirrored or not, by
// which sides of which holes its light passed.)
// Split round the hole it's an image of (relativityStageCopy's [hole]: xyz its centre, w its scale): each point placed
// by its corners' angles off the hole and round it, and distances, blended; so its edges follow the arcs round the hole
// that images there lie on, not chords across them (which cut in toward the shadow). As the CPU subdivision's small
// faces drew them. (The corners' angles round the hole, from corner a's, in relativityStageRound.)

const float RELATIVITY_STAGE_ARC_DIP = 0.5; // pixels a piece's edge may still dip off its arc

vec3 relativityStageH0 = vec3(0.0, 0.0, -1.0);
vec3 relativityStageE1 = vec3(1.0, 0.0, 0.0);
vec3 relativityStageE2 = vec3(0.0, 1.0, 0.0);
vec3 relativityStageOff = vec3(0.0);
vec3 relativityStageRound = vec3(0.0);
vec3 relativityStageFar = vec3(0.0);

void relativityStagePolar(vec3 pa, vec3 pb, vec3 pc, vec3 centre) {
    // (No source: round the triangle's own middle, a plain blend.)
    vec3 h = normalize(pa + pb + pc);
    if (length(centre) > 1e-6) h = normalize(centre);
    relativityStageH0 = h;
    vec3 helper = vec3(0.0, 1.0, 0.0);
    if (abs(h.y) > 0.9) helper = vec3(1.0, 0.0, 0.0);
    relativityStageE1 = normalize(cross(helper, h));
    relativityStageE2 = cross(h, relativityStageE1);
    float first = 0.0;
    for (int i = 0; i < 3; i += 1) {
        vec3 n = normalize(pa);
        if (i == 1) n = normalize(pb);
        if (i == 2) n = normalize(pc);
        relativityStageOff[i] = acos(clamp(dot(n, h), -1.0, 1.0));
        float turn = atan(dot(n, relativityStageE2), dot(n, relativityStageE1));
        if (i == 0) first = turn;
        float d = turn - first;
        if (d > 3.14159265) d -= 6.28318531;
        if (d < -3.14159265) d += 6.28318531;
        relativityStageRound[i] = first + d;
    }
    relativityStageFar = vec3(length(pa), length(pb), length(pc));
}

vec3 relativityStagePolarAt(vec3 w) {
    float off = dot(w, relativityStageOff);
    float turn = dot(w, relativityStageRound);
    vec3 d = cos(off) * relativityStageH0 + sin(off) * (cos(turn) * relativityStageE1 + sin(turn) * relativityStageE2);
    return d * dot(w, relativityStageFar);
}

// Into how many pieces along each edge it's split: enough that no edge dips off its arc by RELATIVITY_STAGE_ARC_DIP.
int relativityStagePieces() {
    float span = max(abs(relativityStageRound.y - relativityStageRound.x), max(abs(relativityStageRound.z - relativityStageRound.x), abs(relativityStageRound.z - relativityStageRound.y)));
    float radius = max(relativityStageOff.x, max(relativityStageOff.y, relativityStageOff.z));
    int pieces = 1;
    for (int l = 1; l < RELATIVITY_STAGE_MOST; l += 1) {
        if (radius * (1.0 - cos(0.5 * span / float(pieces))) / RelativityLensData[11].x > RELATIVITY_STAGE_ARC_DIP) pieces = l + 1;
    }
    return pieces;
}

// A copy (another image) at pa, pb, pc round [hole], whose winding on screen is [winding]: mirrored (the reverse of the
// straight triangle's) it's drawn with its corners reversed, else as is, so a face whose front is seen keeps its front
// to the camera either way and culling treats it as the triangle itself. (With two holes an image may be mirrored or
// not, by which sides of which holes its light passed.) Split round the hole (relativityStagePolar) as it needs.
void relativityStageCopy(vec3 pa, vec3 pb, vec3 pc, float winding, vec4 hole) {
    float straight = relativityStageStraightWinding();
    if (straight != 0.0 && winding != 0.0) {
        relativityStagePolar(pa, pb, pc, hole.xyz);
        int pieces = relativityStagePieces();
        bool reversed = straight * winding < 0.0;
        float step = 1.0 / float(pieces);
        // (Row by row, a strip each: row i's points and row i+1's alternating. Weights (a, toward b, toward c), or with
        // b and c swapped where it's drawn reversed.)
        int invocation = relativityStageInvocation();
        for (int i = 0; i < pieces; i += 1) {
            if (invocation >= 0 && i != invocation - 1) continue;
            for (int j = 0; j <= pieces - i; j += 1) {
                for (int up = 0; up < 2; up += 1) {
                    if (up == 1 && j == pieces - i) continue;
                    float u = float(i + up) * step;
                    float v = float(j) * step;
                    vec3 w = vec3(1.0 - u - v, u, v);
                    if (reversed) w = vec3(1.0 - u - v, v, u);
                    relativityStageEmitAt(w, relativityStagePolarAt(w));
                }
            }
            EndPrimitive();
        }
    }
}

void main() {
    // The triangle as the lens bent it, unless its image jumps inside it: a corner lost in a shadow (it has no image), its
    // image wrapped round a ring, or folded over. (Not by how far its image stretches: by the Einstein ring that's real,
    // an image magnified round the ring.) A wall is a field like any other: no rule of its own.
    // (Instanced: the triangle itself by invocation 0 alone, its other image's rows by the rest.)
    int invocation = relativityStageInvocation();
    if (invocation <= 0) {
        bool shadowed = relativityStageT[0].z + relativityStageT[1].z + relativityStageT[2].z > 0.5;
        if (relativityStageWraps(0) || relativityStageWraps(1) || relativityStageWraps(2)) shadowed = true;
        if (!relativityStageLongWay() && relativityStageFolded()) shadowed = true;
        if (!shadowed) {
            for (int corner = 0; corner < 3; corner += 1) relativityStagePass(corner);
            EndPrimitive();
        }
    }
    int emitted = 0;
    if (invocation == 0) emitted = 1;
    if (!RELATIVITY_STAGE_IMAGES || relativityStageLongWay() || mod(RelativityLensData[8].x, 8.0) > 3.5) emitted = 1;
    // The second image by the chain (relativityStageS), where all three corners have one: behind the primaries along the
    // same ray (its light went the long way round), oriented as it comes out (relativityStageCopy), not across a ring.
    // (Not one the line from the camera straight away from that hole crosses: the second images' own axis, their
    // Einstein ring round it, every side of the ring at once, as a primary image's behind the hole.)
    // (All three round the same hole: corners whose light went round different ones have no image between them.)
    bool sameHole = distance(relativityStageG[0], relativityStageG[1]) < 1e-3 && distance(relativityStageG[0], relativityStageG[2]) < 1e-3;
    if (emitted < 1 && sameHole && relativityStageS[0].w > 0.5 && relativityStageS[1].w > 0.5 && relativityStageS[2].w > 0.5) {
        emitted = 1;
        float extra = 4.0 * RelativityLensData[0].w;
        vec3 pa = relativityStageS[0].xyz * (length(relativityStageUnbent[0]) + extra);
        vec3 pb = relativityStageS[1].xyz * (length(relativityStageUnbent[1]) + extra);
        vec3 pc = relativityStageS[2].xyz * (length(relativityStageUnbent[2]) + extra);
        mat4 proj = mat4(RelativityLensData[2], RelativityLensData[3], RelativityLensData[4], RelativityLensData[5]);
        vec4 qa = proj * vec4(pa, 1.0);
        vec4 qb = proj * vec4(pb, 1.0);
        vec4 qc = proj * vec4(pc, 1.0);
        bool wraps = relativityStageG[0].w > 0.0 && (relativityStageApart3(pa, pb, pc, relativityStageG[0])
            || relativityStageCrossed(relativityStageUnbent[0], relativityStageUnbent[1], relativityStageUnbent[2], -normalize(relativityStageG[0].xyz), 0.0)
            || relativityStageInShadow(pa, relativityStageG[0]) || relativityStageInShadow(pb, relativityStageG[0]) || relativityStageInShadow(pc, relativityStageG[0])
);
        // (Nor one whose edges dip into it, as they're drawn: round the hole, relativityStagePolar.)
        relativityStagePolar(pa, pb, pc, relativityStageG[0].xyz);
        if (relativityStageInShadow(relativityStagePolarAt(vec3(0.5, 0.5, 0.0)), relativityStageG[0]) || relativityStageInShadow(relativityStagePolarAt(vec3(0.0, 0.5, 0.5)), relativityStageG[0])
            || relativityStageInShadow(relativityStagePolarAt(vec3(0.5, 0.0, 0.5)), relativityStageG[0])) wraps = true;
        if (qa.w > 0.0 && qb.w > 0.0 && qc.w > 0.0 && !wraps) {
            vec2 ab = qb.xy / qb.w - qa.xy / qa.w;
            vec2 ac = qc.xy / qc.w - qa.xy / qa.w;
            relativityStageCopy(pa, pb, pc, ab.x * ac.y - ab.y * ac.x, relativityStageG[0]);
        }
    }
    for (int s = 0; s <= 3 && emitted < 1; s += 1) {
        vec2 a = relativityStageImage(0, s);
        if (a.x <= 0.0) continue;
        vec2 b = vec2(0.0);
        vec2 c = vec2(0.0);
        int sb = -1;
        int sc = -1;
        float nb = 30.0;
        float nc = 30.0;
        for (int t = 0; t <= 3; t += 1) {
            vec2 cb = relativityStageImage(1, t);
            vec2 cc = relativityStageImage(2, t);
            // (Its own slot's a little nearer. Not ?: inside a larger expression: Veil's processing drops its brackets.)
            float own = 0.0;
            if (t == s) own = 0.5;
            float db = distance(cb, a) - own;
            float dc = distance(cc, a) - own;
            if (cb.x > 0.0 && db < nb) {
                nb = db;
                b = cb;
                sb = t;
            }
            if (cc.x > 0.0 && dc < nc) {
                nc = dc;
                c = cc;
                sc = t;
            }
        }
        if (sb < 0 || sc < 0 || (s == 0 && sb == 0 && sc == 0)) continue;
        // (Far apart on the table: on different sheets, across a fold.)
        if (distance(b, c) > 30.0) continue;
        vec3 pa = relativityStageAt(0, a);
        vec3 pb = relativityStageAt(1, b);
        vec3 pc = relativityStageAt(2, c);
        // (Its corners far apart round the ring: its image an arc of it, which a straight triangle across the shadow isn't.)
        if (relativityStageH[0].w > 0.0 && relativityStageApart3(pa, pb, pc, relativityStageH[0])) continue;
        // (Its winding on the table's plane, which is the screen's: x right, y up.)
        vec2 ab = b - a;
        vec2 ac = c - a;
        relativityStageCopy(pa, pb, pc, ab.x * ac.y - ab.y * ac.x, relativityStageH[0]);
        emitted += 1;
    }
}
