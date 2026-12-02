#veil:buffer veil:camera VeilCamera

// The stylized lens (StylizedLens): spacetime's sources drawn over the finished frame, nothing marched. Each source's
// look is its kind's module (LensModule; lens_modules/*.glsl, put together as create_relativity:lens_modules), which
// answers for that source alone what it makes of the pixel's line of sight: how far it turns it and about where
// (lensBend), whether it's captured (lensCapture), shown something else (lensView: a mouth seen into) or left as drawn
// (lensKeep), and what light it puts in front (lensEmit, lensGlow). The pass adds up the turns (as rotation vectors:
// exact for one source, first order where several overlap, as weak fields do), stops at the nearest capture or view,
// and finds what the turned light meets: on the frame's own depth (frameTrace), or where it leaves the screen, in a
// capture of what's round the source (LensCaptures; atlasTrace); then its light in front, nearest last. From in a
// wormhole's throat, what's past what's in it is the light from round its mouths (throatLook).

#include create_relativity:lens_modules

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
    if (outB) return atlasTrace(ThroatB, ThroatBDepth, passing, out_, hit, sky);
    return atlasTrace(ThroatA, ThroatADepth, -passing, -out_, hit, sky);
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
    LensRay ray;
    ray.eye = eyeOffset();
    ray.dir = dir;
    ray.sceneAt = sceneAt;
    // (Turned by less than this, light is taken as straight: the pixel as it was.)
    ray.least = 0.25 * pixelAngle();
    ray.turn = vec3(0.0);
    ray.pivot = vec3(0.0);
    ray.weight = 0.0;
    ray.capturedAt = 1e30;
    ray.viewColour = vec3(0.0);
    ray.viewAt = 1e30;
    ray.keepAt = 1e30;
    ray.glow = vec3(0.0);
    for (int i = 0; i < LENS_LAYERS; i++) {
        ray.layer[i] = vec4(0.0);
        ray.layerAt[i] = 1e30;
    }
    ray.layers = 0;

    lensSolveAll(ray);

    // Where it stops: the nearest capture, view, or what's left as drawn.
    float stop = min(ray.capturedAt, min(ray.viewAt, ray.keepAt));
    float turned = length(ray.turn);
    vec3 colour;
    if (stop < 1e29) {
        if (stop == ray.capturedAt) colour = vec3(0.0);
        else if (stop == ray.viewAt) colour = ray.viewColour;
        else colour = original.rgb;
    } else if (turned > ray.least) {
        vec3 from = ray.eye;
        if (ray.weight > 0.0) from = ray.pivot / ray.weight;
        colour = bentLook(from, lensTurned(dir, ray.turn), original.rgb, sceneAt, turned);
    } else {
        colour = original.rgb;
    }
    colour += ray.glow;
    // The light in front of where it stops, farthest first.
    for (int i = LENS_LAYERS - 1; i >= 0; i--) {
        if (i >= ray.layers || ray.layerAt[i] >= stop) continue;
        colour = mix(colour, ray.layer[i].rgb, ray.layer[i].a);
    }
    fragColor = vec4(colour, 1.0);
}
