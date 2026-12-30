#veil:buffer veil:camera VeilCamera

// The lens (Lens): spacetime's sources drawn over the finished frame, nothing marched. Each source's
// look is its kind's module (LensModule; lens_modules/*.glsl, put together as astronautics:lens_modules), which
// answers for that source alone what it makes of the pixel's line of sight: how far it turns it and about where
// (lensBend), whether it's captured (lensCapture), shown something else (lensView: a mouth seen into) or left as drawn
// (lensKeep), and what light it puts in front (lensEmit, lensGlow). The pass adds up the turns (as rotation vectors:
// exact for one source, first order where several overlap, as weak fields do), stops at the nearest capture or view,
// and finds what the turned light meets: on the frame's own depth (frameTrace), or where it leaves the screen, in a
// capture of what's round the source (LensCaptures; atlasTrace); then its light in front, nearest last. Light a source
// sends back out (a mouth it went round) is followed on from there, every source having its say again (LENS_SEGMENTS). From in a
// wormhole's throat, what's past what's in it is the light from round its mouths (throatLook).

#include astronautics:lens_modules

in vec2 texCoord;
out vec4 fragColor;

// What's seen along [sight] from in a throat (the level's axes: ThroatEx, Ey and Ez say where they lead there): the light's
// way along the throat, toward B or A as [dir] heads, at sin a = its part across; where it ends (ThroatPaths, turned
// end for end for light toward A), swept round from where the camera is toward where [dir] leads across; and out of
// that mouth along the swept direction (out of A turned end for end, as ThroatSpace.leave has it), its line passing
// the mouth's centre at h = r(l) sin a, behind it as it goes: that mouth's capture ([capture]), from [from] (from its
// centre) along [dir].
void throatLook(vec3 sight, out int capture, out vec3 from, out vec3 dir) {
    vec3 n = ThroatN.xyz;
    vec3 way3 = ThroatEx.xyz * sight.x + ThroatEy.xyz * sight.y + ThroatEz.xyz * sight.z;
    float along = dot(way3, n);
    vec3 round = way3 - n * along;
    float s = clamp(length(round), 0.0, 1.0);
    float l = ThroatN.w;
    bool towardB = along >= 0.0;
    if (!towardB) l = -l;
    vec2 size = vec2(textureSize(ThroatPaths, 0));
    vec2 at = (vec2(s, 0.5 * (l + 1.0)) * (size - 1.0) + 0.5) / size;
    vec2 path = texture(ThroatPaths, at).rg;
    vec3 t = round;
    if (dot(t, t) < 1e-12) t = vec3(0.0);
    else t = normalize(t);
    vec3 out_ = normalize(n * cos(path.r) + t * sin(path.r));
    vec3 passing = (n * sin(path.r) - t * cos(path.r)) * (ThroatEz.w * s);
    bool outB = towardB == (path.g > 0.0);
    capture = CAPTURE_THROAT;
    float way = -1.0;
    if (outB) {
        capture = CAPTURE_THROAT + 1;
        way = 1.0;
    }
    from = way * passing;
    dir = way * out_;
}


uniform int LensEmpty;              // 1: nothing to draw this frame (bypassed): the frame as it is
uniform int LensProfile;            // (Tests, measuring: 1 what's met not looked for, 2 no source asked)

void main() {
    vec4 original = texture(DiffuseSampler0, texCoord);
    if (LensEmpty == 1) {
        fragColor = original;
        return;
    }
    vec3 dir = rayAt(texCoord);
    float sceneAt = sceneDistance(texCoord, dir);
    // What's looked for at the end (lensLookUp, once): the way, the capture and where from; none if the colour's known.
    int lookKind = -1;
    int lookCapture = -1;
    vec3 lookFrom = vec3(0.0);
    vec3 lookDir = dir;
    float lookTurned = 0.0;
    float lookSceneAt = sceneAt;
    vec3 front = vec3(0.0);
    float through = 1.0;
    vec3 colour = original.rgb;
    // (In a throat, there's nothing but the throat: what's not drawn in it is light from round its mouths.)
    if (InThroat == 1 && sceneAt > 1e29) {
        lookKind = LOOK_CAPTURE;
        throatLook(dir, lookCapture, lookFrom, lookDir);
    } else if (InThroat == 2 && sceneAt > lensData(RIFT_GLOBALS + 22)) {
        // (A tear's, jagged: followed through it, lens_modules/rift.glsl.)
        lookKind = LOOK_CAPTURE;
        if (!rift_inside(dir, lookCapture, lookFrom, lookDir, front)) {
            lookKind = -1;
            colour = vec3(0.02, 0.01, 0.03);
        }
    } else {
        // Followed on, a segment at a time: from the eye, then from wherever a source sends it on (lensOnward). Each
        // segment's light in front is laid over what's behind it, nearest first: [front] what's in front so far,
        // [through] how much of what's behind shows through it.
        vec3 eye = eyeOffset();
        vec3 way = dir;
        float frameAt = sceneAt;
        int skip = -1;
        for (int segment = 0; segment < lensLoops(LENS_SEGMENTS); segment++) {
            LensRay ray = lensStart(eye, way, frameAt, skip, segment < LENS_SEGMENTS - 1);
            if (LensProfile != 2) lensSolveAll(ray);
            // Where it stops: the nearest any source said.
            float stop = ray.stopAt;
            for (int i = 0; i < LENS_LAYERS; i++) {
                if (i >= ray.layers || ray.layerAt[i] >= stop) continue;
                front += through * ray.layer[i].a * ray.layer[i].rgb;
                through *= 1.0 - ray.layer[i].a;
            }
            front += through * ray.glow;
            if (ray.stopKind == STOP_ONWARD) {
                // (On from there: what the frame has along the new way isn't known, so nothing's taken as in the way.)
                eye = ray.stopFrom;
                way = ray.stopDir;
                frameAt = 1e30;
                skip = ray.stopWhich;
                continue;
            }
            float turned = length(ray.turn);
            if (ray.stopKind == STOP_CAPTURED) colour = vec3(0.0);
            else if (ray.stopKind == STOP_VIEW) colour = ray.stopFrom;
            else if (ray.stopKind == STOP_KEEP) colour = original.rgb;
            else if (ray.stopKind >= 0) {
                lookKind = ray.stopKind;
                lookCapture = ray.stopWhich;
                lookFrom = ray.stopFrom;
                lookDir = ray.stopDir;
            } else if (segment > 0 || turned > ray.least) {
                // (Sent on, it's not the pixel's own line of sight at all: what it meets is looked for, from where it is.)
                lookKind = LOOK_TRACE;
                lookFrom = ray.eye;
                if (ray.weight > 0.0) lookFrom = ray.pivot / ray.weight;
                lookDir = lensTurned(way, ray.turn);
                lookTurned = turned;
                if (segment > 0) lookTurned = max(turned, STRAIGHT);
                lookSceneAt = frameAt;
            }
            break;
        }
    }
    if (lookKind >= 0 && LensProfile != 1) colour = lensLookUp(lookKind, lookCapture, lookFrom, lookDir, original.rgb, lookSceneAt, lookTurned);
    fragColor = vec4(front + through * colour, 1.0);
}
