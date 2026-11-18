// The lens stages' per-vertex part (ImageStage): where the vertex's other images are, for the geometry stage
// (shaders/stages/image.gsh) to draw them, and whether it's lost in a shadow. Run by a lens twin's vertex shader
// (vertex_tail.glsl), or by the tessellation stage's evaluation shader (lens.tesh) for each vertex it makes. Needs the
// lens core, included before it (LensStageProcessor).

out vec4 relativityStageA;
out vec2 relativityStageB;
out vec2 relativityStageP;
out vec4 relativityStageT;
// The hole its light passes nearest (by impact, in r_s, off the line of sight): xyz its centre (view space), w its r_s; w
// 0 none. The geometry stage's ring rules use it.
out vec4 relativityStageH;
// Its second image by the chain (relativityFieldImage the long way round, the hole's exact aim): xyz the view direction,
// w 1 if found. For a lone source, in place of the table's slots, as its primary image (relativityBend): the table holds
// light's first crossings outward from the camera, so not the light that goes round a hole and comes back to things
// nearer the camera than it (just outside the shadow's edge). Several sources (or walls) take the table's, as their
// primaries do.
out vec4 relativityStageS;
// The hole that second image's light went round (the chain's terminal one: nearest the point, in its own scale): xyz
// its centre, w its r_s; w 0 none.
out vec4 relativityStageG;

// Where the search for each slot's image starts (table position; x 0 the table's own seed, -1 none made): the
// evaluation stage's blend of its corners' (lens.tesh), nearby.
vec2 relativityStageSeed[4] = vec2[4](vec2(0.0), vec2(0.0), vec2(0.0), vec2(0.0));

// Where the camera sees p in slot s (table position; 0 none).
vec2 relativityStageImage(vec3 p, int s) {
    vec3 seen;
    vec2 uv;
    if (relativityStageSeed[s].x < 0.0) return vec2(0.0);
    if (!relativityTableImageInFrom(p, s, relativityStageSeed[s], seen) || !relativityTableUv(seen, uv)) return vec2(0.0);
    return uv;
}

// Whether p is within the stage's reach of a source, in its own scale (a hole's r_s, a mass's): any type alike.
// The wormhole mouths, from the block (as the core's relativityMouthCount and relativityMouth: read here directly, the
// tessellated vertex shader having this before the core's later parts).
int relativityStageMouthCount() { return min(int(RelativityLensData[28].z + 0.5), 2); }
vec4 relativityStageMouth(int i) { return RelativityLensData[12 + 2 * i]; }

// A wormhole mouth i as the image stage takes it: a source with a shadow, its throat (light within b of it goes in, its
// photon sphere at the throat with no redshift), as a hole's whose shadow is the same size (r_s = b / (3 sqrt 3 / 2)).
float relativityStageMouthScale(int i) { return relativityStageMouth(i).w / 2.59807621; }

bool relativityStageNear(vec3 p) {
    for (int k = 0; k < relativityFieldCount(); k += 1) {
        if (length(p - relativityFieldCentre(k)) < RelativityLensData[28].w * relativityFieldScale(k)) return true;
    }
    for (int i = 0; i < relativityStageMouthCount(); i += 1) {
        if (length(p - relativityStageMouth(i).xyz) < RelativityLensData[28].w * relativityStageMouthScale(i)) return true;
    }
    return false;
}

// Whether view-space point p, bent to direction d, is lost in a hole's shadow: d within its critical impact parameter's
// angle ((3 sqrt 3 / 2) r_s at the hole's distance), and p no nearer than the hole's photon sphere along the line to it
// (a point in front of the hole is seen straight, over the shadow; only one beyond it has no image there, the lens
// having put it behind the hole).
bool relativityStageShadowed(vec3 p, vec3 d) {
    for (int k = 0; k < relativityFieldCount(); k += 1) {
        if (!relativityFieldHole(k)) continue;
        vec3 c = relativityFieldCentre(k);
        float D = length(c);
        float critical = 2.59807621 * relativityFieldParams(k).x;
        if (D <= critical) continue;
        // (Drawn the long way round, a point near the camera too: its light would have to leave it the other way.)
        if (!relativitySecond() && dot(p, c / D) < D - 1.5 * relativityFieldParams(k).x) continue;
        if (dot(normalize(d), c / D) > cos(asin(critical / D))) return true;
    }
    // (A mouth's throat likewise: what's past it shows the far side, the mouth's portal.)
    for (int i = 0; i < relativityStageMouthCount(); i += 1) {
        vec3 c = relativityStageMouth(i).xyz;
        float D = length(c);
        float critical = relativityStageMouth(i).w;
        if (D <= critical) continue;
        if (!relativitySecond() && dot(p, c / D) < D - critical) continue;
        if (dot(normalize(d), c / D) > cos(asin(critical / D))) return true;
    }
    return false;
}

// The vertex at view-space unbent, bent to view-space bent (checked: the pixel check's relativityChecked): its other
// images, how it's seen by a tube's outline, and whether it's in a shadow (relativityStageT.z 1: the geometry stage
// leaves its triangles out, which else fan across the shadow's edge).
void relativityStageVertex(vec3 unbent, vec3 bent, float checked) {
    // Tubes alone, seen from outside: by a tube's outline, which way the vertex is seen (w 1 in plain view, 2 through a
    // tube); else w 0.
    relativityStageT = vec4(0.0);
    // (The source its light passes nearest, in its own scale: any type alike; w its scale. Only a hole has a shadow:
    // relativityStageG's and the shadow rules ask that apart.)
    relativityStageH = vec4(0.0);
    float nearest = 1e30;
    bool nearestHole = false;
    for (int k = 0; k < relativityFieldCount(); k += 1) {
        vec3 c = relativityFieldCentre(k);
        float scale = relativityFieldScale(k);
        float impact = acos(clamp(dot(normalize(unbent), normalize(c)), -1.0, 1.0)) * length(c) / max(scale, 1e-6);
        if (impact < nearest) {
            nearest = impact;
            relativityStageH = vec4(c, scale);
            nearestHole = relativityFieldHole(k);
        }
    }
    // (A mouth too, its throat as a hole's shadow: its second images, light gone round the throat, searched as a hole's.)
    for (int i = 0; i < relativityStageMouthCount(); i += 1) {
        vec3 c = relativityStageMouth(i).xyz;
        float scale = relativityStageMouthScale(i);
        float impact = acos(clamp(dot(normalize(unbent), normalize(c)), -1.0, 1.0)) * length(c) / max(scale, 1e-6);
        if (impact < nearest) {
            nearest = impact;
            relativityStageH = vec4(c, scale);
            nearestHole = true;
        }
    }
    if (checked > 0.5 && relativityStageShadowed(unbent, bent)) relativityStageT.z = 1.0;
    relativityStageA = vec4(0.0);
    relativityStageB = vec2(0.0);
    relativityStageP = vec2(0.0);
    relativityStageS = vec4(0.0);
    relativityStageG = vec4(0.0);
    bool chained = relativityClosedForm() || mod(RelativityLensData[8].x, 256.0) > 127.5;
    if (chained && checked > 0.5 && mod(RelativityLensData[8].x, 4.0) < 1.5 && !relativitySecond() && relativityStageNear(unbent)) {
        vec3 seen;
        if (relativityFieldImage(unbent, true, true, seen)) {
            // (Its terminal hole, as relativityFieldImage picks it.)
            int terminal = -1;
            float best = 1e30;
            for (int k = 0; k < relativityFieldCount(); k += 1) {
                float x = length(unbent - relativityFieldCentre(k)) / relativityFieldScale(k);
                if (x < best) {
                    best = x;
                    terminal = k;
                }
            }
            relativityStageS = vec4(seen, 1.0);
            if (terminal >= 0) relativityStageG = vec4(relativityFieldCentre(terminal), relativityFieldParams(terminal).x);
        }
    }
    // (Where the table serves them, the second image just outside a shadow's edge too: light gone round the hole and back
    // toward the camera, from the table's return crossings, its search started a little outside the nearest hole's
    // shadow on the far side from the point; drawn as the chain's are, round that hole.)
    if (!chained && checked > 0.5 && mod(RelativityLensData[8].x, 4.0) < 1.5 && mod(RelativityLensData[8].x, 128.0) < 63.5 && relativityTableOn() && nearestHole && relativityStageNear(unbent)) {
        vec3 c = relativityStageH.xyz;
        float far = length(c);
        vec3 h = c / far;
        vec3 n = normalize(unbent);
        vec3 side = n - h * dot(n, h);
        if (length(side) > 1e-6) {
            side = -normalize(side);
            float u0 = min(relativityStageH.w / far, 0.66);
            float critical = asin(min(2.59807621 * u0 * sqrt(1.0 - u0), 1.0));
            vec3 guess = h * cos(1.08 * critical) + side * sin(1.08 * critical);
            vec3 seen;
            if (relativityTableImageFromIn(unbent, guess, 2 * relativityTableShells() + 1, seen)) {
                relativityStageS = vec4(seen, 1.0);
                relativityStageG = relativityStageH;
            }
        }
    }
    if (!chained && checked > 0.5 && mod(RelativityLensData[8].x, 4.0) < 1.5 && relativityFieldComposed() && relativityTableOn() && relativityStageNear(unbent)) {
        // (Its primary too, as the vertex lens found it: a triangle across a seam between slots is matched across them.)
        relativityStageP = relativityStageImage(unbent, 0);
        relativityStageA = vec4(relativityStageImage(unbent, 1), relativityStageImage(unbent, 2));
        relativityStageB = relativityStageImage(unbent, 3);
    }
}
