#veil:buffer veil:camera VeilCamera

// The stylized lens (StylizedLens): spacetime's sources drawn over the finished frame, nothing marched. Each source's
// look is its kind's module (LensModule; lens_modules/*.glsl, put together as create_relativity:lens_modules), which
// answers for that source alone what it makes of the pixel's line of sight: how far it turns it and about where
// (lensBend), whether it's captured (lensCapture), shown something else (lensView: a mouth seen into) or left as drawn
// (lensKeep), and what light it puts in front (lensEmit, lensGlow). The pass adds up the turns (as rotation vectors:
// exact for one source, first order where several overlap, as weak fields do), stops at the nearest capture or view,
// and finds what the turned light meets: on the frame's own depth (frameTrace), or where it leaves the screen, in a
// capture of what's round the source (LensCaptures; atlasTrace); then its light in front, nearest last. Light a source
// sends back out (a mouth it went round) is followed on from there, every source having its say again (LENS_SEGMENTS). From in a
// wormhole's throat, what's past what's in it is the light from round its mouths (throatLook).

#include create_relativity:lens_modules

in vec2 texCoord;
out vec4 fragColor;

// What's seen along [dir] from in a throat (the slab's axes: y along it toward B, x and z round it): the light's
// way along the throat, toward B or A as [dir] heads, at sin a = its part across; where it ends (ThroatPaths, turned
// end for end for light toward A), swept round from where the camera is toward where [dir] leads across; and out of
// that mouth along the swept direction (out of A turned end for end, as ThroatSpace.leave has it), its line passing
// the mouth's centre at h = r(l) sin a, behind it as it goes.
vec3 throatLook(vec3 dir) {
    vec2 across = vec2(dir.x, dir.z);
    float s = clamp(length(across), 0.0, 1.0);
    float l = ThroatN.w;
    bool towardB = dir.y >= 0.0;
    if (!towardB) l = -l;
    vec2 size = vec2(textureSize(ThroatPaths, 0));
    vec2 at = (vec2(s, 0.5 * (l + 1.0)) * (size - 1.0) + 0.5) / size;
    vec2 path = texture(ThroatPaths, at).rg;
    vec3 round = ThroatEx.xyz * across.x + ThroatEz.xyz * across.y;
    vec3 n = ThroatN.xyz;
    vec3 t = round - n * dot(round, n);
    if (dot(t, t) < 1e-12) t = vec3(0.0);
    else t = normalize(t);
    vec3 out_ = normalize(n * cos(path.r) + t * sin(path.r));
    vec3 passing = (n * sin(path.r) - t * cos(path.r)) * (ThroatEz.w * s);
    bool outB = towardB == (path.g > 0.0);
    vec3 hit;
    bool sky;
    // (One call, whichever mouth: each call's inlined.)
    int capture = CAPTURE_THROAT;
    float way = -1.0;
    if (outB) {
        capture = CAPTURE_THROAT + 1;
        way = 1.0;
    }
    return atlasTrace(capture, way * passing, way * out_, hit, sky);
}


void main() {
    vec4 original = texture(DiffuseSampler0, texCoord);
    vec3 dir = rayAt(texCoord);
    float sceneAt = sceneDistance(texCoord, dir);
    // (In a throat, there's nothing but the throat: what's not drawn in it is light from round its mouths.)
    if (InThroat == 1 && sceneAt > 1e29) {
        fragColor = vec4(throatLook(dir), 1.0);
        return;
    }
    // Followed on, a segment at a time: from the eye, then from wherever a source sends it on (lensOnward). Each
    // segment's light in front is laid over what's behind it, nearest first: [front] what's in front so far, [through]
    // how much of what's behind shows through it.
    vec3 front = vec3(0.0);
    float through = 1.0;
    vec3 colour = original.rgb;
    vec3 eye = eyeOffset();
    vec3 way = dir;
    float frameAt = sceneAt;
    int skip = -1;
    for (int segment = 0; segment < lensLoops(LENS_SEGMENTS); segment++) {
        LensRay ray = lensStart(eye, way, frameAt, skip, segment < LENS_SEGMENTS - 1);
        lensSolveAll(ray);
        // Where it stops: the nearest capture, view, place sent on from, or what's left as drawn.
        float stop = min(min(ray.capturedAt, ray.onwardAt), min(ray.viewAt, ray.keepAt));
        for (int i = 0; i < LENS_LAYERS; i++) {
            if (i >= ray.layers || ray.layerAt[i] >= stop) continue;
            front += through * ray.layer[i].a * ray.layer[i].rgb;
            through *= 1.0 - ray.layer[i].a;
        }
        front += through * ray.glow;
        if (stop < 1e29 && stop == ray.onwardAt) {
            // (On from there: what the frame has along the new way isn't known, so nothing's taken as in the way.)
            eye = ray.onwardFrom;
            way = ray.onwardDir;
            frameAt = 1e30;
            skip = ray.onwardSource;
            continue;
        }
        float turned = length(ray.turn);
        if (stop < 1e29) {
            if (stop == ray.capturedAt) colour = vec3(0.0);
            else if (stop == ray.viewAt) colour = ray.viewColour;
            else colour = original.rgb;
        } else if (segment == 0 && turned <= ray.least) {
            colour = original.rgb;
        } else {
            vec3 from = ray.eye;
            if (ray.weight > 0.0) from = ray.pivot / ray.weight;
            // (Sent on, it's not the pixel's own line of sight at all: what it meets is looked for, from where it is.)
            if (segment > 0) turned = max(turned, STRAIGHT);
            colour = bentLook(from, lensTurned(way, ray.turn), original.rgb, frameAt, turned);
        }
        break;
    }
    fragColor = vec4(front + through * colour, 1.0);
}
