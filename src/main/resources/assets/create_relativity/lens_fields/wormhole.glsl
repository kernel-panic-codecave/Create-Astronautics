// Wormhole mouths (lens WormholeField): each a Morris-Thorne mouth, ds^2 = -e^(2 Phi) dt^2 + dl^2 + r^2 dOmega^2, Phi =
// -mu / r, the Ellis shape r^2 = l^2 + b^2 (physics-core MorrisThorneMouth): as the inverse metric adds it,
// dg^tt = 1 - e^(2 mu / r), dg^ij = -b^2 x_i x_j / r^4. For light of energy 1 its Hamiltonian term
// (1 - e^(2 mu / r)) / 2 - b^2 (d.p)^2 / (2 r^4) (fieldH), its velocity and force (fieldVelocity, fieldForce). Its throat
// a portal (fieldPortal): light that reaches it (a little outside: the radial part goes to 0 at the throat, and light
// crawls there) goes on from its twin's throat, from the opposite side of it, the same way (the mouths' map a
// translation: what's beyond the twin is seen through the near mouth as if it stood there).
// Data (WormholeField): [2i] mouth i: xyz its centre (view space), w its throat b; [2i + 1] xyz its twin's centre, w its
// redshift mu (blocks).

// How far out (of the throat) light goes through: there, as at the throat, to well within a pixel.
const float fieldPortalMargin = 1.05;
// How far out of the twin's throat it comes out: clear of its own portal.
const float fieldExitMargin = 1.08;

void fieldSample(vec3 x, inout LensFieldSample s) {
    for (int i = 0; i < fieldCount(); i += 1) {
        vec4 mouth = fieldData(2 * i);
        float r = length(x - mouth.xyz);
        // (A fifth of the way to the portal: the shape changes on that scale.)
        lensFieldStep(s, max(0.2 * (r - fieldPortalMargin * mouth.w), 0.02));
    }
}

float fieldH(vec3 x, vec3 p) {
    float total = 0.0;
    for (int i = 0; i < fieldCount(); i += 1) {
        vec4 mouth = fieldData(2 * i);
        float mu = fieldData(2 * i + 1).w;
        vec3 d = x - mouth.xyz;
        float r2 = max(dot(d, d), 1e-12);
        float r = sqrt(r2);
        float dp = dot(d, p);
        total += 0.5 * (1.0 - exp(2.0 * mu / r)) - 0.5 * mouth.w * mouth.w * dp * dp / (r2 * r2);
    }
    return total;
}

vec3 fieldVelocity(vec3 x, vec3 p) {
    vec3 total = vec3(0.0);
    for (int i = 0; i < fieldCount(); i += 1) {
        vec4 mouth = fieldData(2 * i);
        vec3 d = x - mouth.xyz;
        float r2 = max(dot(d, d), 1e-12);
        total -= mouth.w * mouth.w * dot(d, p) * d / (r2 * r2);
    }
    return total;
}

vec3 fieldForce(vec3 x, vec3 p) {
    vec3 total = vec3(0.0);
    for (int i = 0; i < fieldCount(); i += 1) {
        vec4 mouth = fieldData(2 * i);
        float mu = fieldData(2 * i + 1).w;
        vec3 d = x - mouth.xyz;
        float r2 = max(dot(d, d), 1e-12);
        float r = sqrt(r2);
        float b2 = mouth.w * mouth.w;
        float dp = dot(d, p);
        // (-dH/dx: the redshift's pull, -mu e^(2 mu / r) d / r^3; the shape's, b^2 (d.p) p / r^4 - 2 b^2 (d.p)^2 d / r^6.)
        total += -mu * exp(2.0 * mu / r) * d / (r2 * r) + b2 * dp * p / (r2 * r2) - 2.0 * b2 * dp * dp * d / (r2 * r2 * r2);
    }
    return total;
}

// Light at x with momentum p, at a throat heading in: moved through, out of the twin's opposite side, going on the same
// way. Whether it went through; entered the mouth it went into (centre,
// throat), twin the one it came out of.
bool fieldPortal(inout vec3 x, inout vec3 p, out vec4 entered, out vec4 twin) {
    entered = vec4(0.0);
    twin = vec4(0.0);
    for (int i = 0; i < fieldCount(); i += 1) {
        vec4 mouth = fieldData(2 * i);
        vec3 d = x - mouth.xyz;
        float r = length(d);
        if (r > fieldPortalMargin * mouth.w || dot(d, p) >= 0.0) continue;
        // (Only light that does reach the throat: its angular momentum |d x p| (its impact parameter) under b. The rest
        // turns back at r = L, just outside it, having gone round: the second images inside the ring.)
        if (length(cross(d, p)) >= mouth.w) continue;
        vec3 n = d / max(r, 1e-9);
        x = fieldData(2 * i + 1).xyz - n * (fieldExitMargin * mouth.w);
        entered = mouth;
        twin = vec4(fieldData(2 * i + 1).xyz, mouth.w);
        return true;
    }
    return false;
}
