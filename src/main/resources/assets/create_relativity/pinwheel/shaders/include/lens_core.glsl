// The lens's core (lens.fsh; Lens): what every module (LensModule, lens_modules/*.glsl, put
// together as create_relativity:lens_modules) can use: the frame and the captures, the shares of a bend picked up,
// light's way onto the frame (frameTrace) and into captures (atlasTrace), and LensRay, what a module answers into.
// (An include, not the pass's own text: Veil puts includes ahead of a shader's body, and the modules need it.)

uniform sampler2D DiffuseSampler0;
uniform sampler2D DiffuseDepthSampler;

uniform sampler2D LensData;         // the modules' data (LensModules.pack): one float a texel, 1024 a row
uniform float LensTime;             // seconds, for walls' shimmer
uniform int LensStylized;           // 1: touches that aren't strictly real too (RelativityConfig.LensMode.STYLIZED)

#define MAX_VIEWS 2
uniform int ViewCount;
uniform vec4 Views[MAX_VIEWS];      // xyz: each wormhole seen through: its near mouth's centre from the camera
uniform sampler2D ViewNear0;        // what's round each near mouth, and round its twin: six faces, 3 by 2
uniform sampler2D ViewFar0;
uniform sampler2D ViewNear1;
uniform sampler2D ViewFar1;
uniform sampler2D ViewNearDepth0;   // and how far it is there (each face's depth, laid out the same)
uniform sampler2D ViewFarDepth0;
uniform sampler2D ViewNearDepth1;
uniform sampler2D ViewFarDepth1;
uniform int HoleViewCount;          // 1 if there's what's round the nearest source that wants it (LensModule.Shown.capture)
uniform vec4 HoleViewAt;            // xyz: where it's seen from, from the camera
uniform sampler2D HoleView;
uniform sampler2D HoleViewDepth;
uniform vec4 CameraViewAt;          // xyz: where what's round the camera's taken from, from the camera; w: 1 if it is
uniform sampler2D CameraView;
uniform sampler2D CameraViewDepth;
uniform vec2 CaptureRange;          // the faces' near and far planes (LensCaptures.CAPTURE_NEAR, CAPTURE_FAR)
uniform float CaptureFace;          // a face's side, texels (LensCaptures.faceSize)

uniform int InThroat;               // 1 if the camera's in a wormhole's throat (LensCaptures.throatView)
uniform vec4 ThroatN;               // xyz: the direction round the throat the camera's at (B's level's axes); w: l / H
uniform vec4 ThroatEx;              // xyz: where a step +x across leads round it (unit); w: the mouths' radius R
uniform vec4 ThroatEz;              // xyz: where a step +z across leads round it (unit); w: the throat's radius there
uniform sampler2D ThroatA;          // what's round mouth A, and round B (six faces, 3 by 2, as the views')
uniform sampler2D ThroatADepth;
uniform sampler2D ThroatB;
uniform sampler2D ThroatBDepth;
uniform sampler2D ThroatPaths;      // light toward B from l (rows, -H to H) at sin a from the axis (columns, 0 to 1):
                                    // R its whole sweep round the throat (out to far off), G +1 through to B, -1 back to A

uniform sampler2D LensTable0;        // the modules' tables (lens_tables.fsh: LensTable), five float4s a place
uniform sampler2D LensTable1;
uniform sampler2D LensTable2;
uniform sampler2D LensTable3;
uniform sampler2D LensTable4;

// The tables' atlas, in places (LensModules.TABLES_WIDTH, TABLES_HEIGHT; lens_tables in lens.json).
#define LENS_TABLES_WIDTH 512
#define LENS_TABLES_HEIGHT 1024

// The tables' [k]th float4 at [texel] (the atlas's own places: a module's table at its <NAME>_TABLE_Y on), between places.
vec4 lensTable(int k, vec2 texel) {
    vec2 uv = (texel + 0.5) / vec2(LENS_TABLES_WIDTH, LENS_TABLES_HEIGHT);
    if (k == 0) return texture(LensTable0, uv);
    if (k == 1) return texture(LensTable1, uv);
    if (k == 2) return texture(LensTable2, uv);
    if (k == 3) return texture(LensTable3, uv);
    return texture(LensTable4, uv);
}

const float PI = 3.14159265358979;
const float SKY_DEPTH = 0.99999;
const float SLIGHT = 0.004;         // light turned less than this (radians) is read from the frame as it's going now
const float STRAIGHT = 0.03;        // light turned less than this (radians) is still on its line of sight's path

// The line of sight through [uv] (world axes, unit).
vec3 rayAt(vec2 uv) {
    vec4 view = VeilCamera.IProjMat * vec4(uv * 2.0 - 1.0, 1.0, 1.0);
    return normalize((VeilCamera.IViewMat * vec4(view.xyz / view.w, 0.0)).xyz);
}

// Where direction [dir] (world) falls on the screen; z: 1 if in front of the camera.
// Where the eye is, from the camera (world axes): the camera, moved by view bobbing (Veil keeps that in its view
// matrix; the world's drawn from there, so light's followed from there too, or the lens sways off it while walking).
vec3 eyeOffset() {
    return (VeilCamera.IViewMat * vec4(0.0, 0.0, 0.0, 1.0)).xyz;
}

// Where the point [p] (from the camera) falls on the screen; z: 1 if in front of the eye.
vec3 screenOfPoint(vec3 p) {
    vec4 clip = VeilCamera.ProjMat * (VeilCamera.ViewMat * vec4(p, 1.0));
    if (clip.w <= 1e-6) return vec3(0.0);
    return vec3(clip.xy / clip.w * 0.5 + 0.5, 1.0);
}

vec3 screenOf(vec3 dir) {
    vec4 clip = VeilCamera.ProjMat * (VeilCamera.ViewMat * vec4(dir, 0.0));
    if (clip.w <= 1e-6) return vec3(0.0);
    return vec3(clip.xy / clip.w * 0.5 + 0.5, 1.0);
}

// How far the frame's geometry is along [dir] through [uv] (blocks); very far for the sky.
float sceneDistance(vec2 uv, vec3 dir) {
    float depth = texture(DiffuseDepthSampler, uv).r;
    if (depth >= SKY_DEPTH) return 1e30;
    vec4 view = VeilCamera.IProjMat * vec4(uv * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    return length(view.xyz / view.w);
}


// How much of a source's whole bend light picks up between s0 and s1 along its line (s: from its nearest the source,
// h: how near that is). A mass's pull (1/r): 1/2 (1 + s / sqrt(s^2 + h^2)); a wormhole flare's (its bend falls as
// 1/h^2): 1/2 + (atan(s/h) + s h / (s^2 + h^2)) / pi. So light that meets the frame (or starts) part way past a source
// is bent part way, not all or nothing: no edge where what it meets crosses its nearest.
float massShare(float s0, float s1, float h) {
    float a = clamp(s0, -1e6, 1e6);
    float b = clamp(s1, -1e6, 1e6);
    h = max(h, 1e-4);
    return 0.5 * (b / sqrt(b * b + h * h) - a / sqrt(a * a + h * h));
}

float flareShare(float s0, float s1, float h) {
    float a = clamp(s0, -1e6, 1e6);
    float b = clamp(s1, -1e6, 1e6);
    h = max(h, 1e-4);
    return (atan(b / h) + b * h / (b * b + h * h) - atan(a / h) - a * h / (a * a + h * h)) / PI;
}

// Where along the line (s, as for the shares) the bend picked up between s0 and s1 is taken all at once: where half of
// it's built up (a mass's build-up, near enough for a flare's). Its nearest, nothing in the way; short of something in
// the way, just before it, so the place it lands on that moves as little as it should (taken at the thing itself, a
// bend upward would lift it off it altogether).
float pivotAlong(float s0, float s1, float h) {
    h = max(h, 1e-4);
    float a = clamp(s0, -1e6, 1e6);
    float b = clamp(s1, -1e6, 1e6);
    float u = 0.5 * (a / sqrt(a * a + h * h) + b / sqrt(b * b + h * h));
    u = clamp(u, -0.999999, 0.999999);
    return h * u / sqrt(1.0 - u * u);
}

// Blackbody colour (sRGB, brightest channel ~1) at [kelvin]; Tanner Helland's fit.
vec3 blackbody(float kelvin) {
    float t = clamp(kelvin, 1000.0, 40000.0) / 100.0;
    float r = 1.0;
    float g = clamp(0.39008158 * log(t) - 0.63184144, 0.0, 1.0);
    float b = 0.0;
    if (t > 66.0) {
        r = clamp(1.29293619 * pow(t - 60.0, -0.1332048), 0.0, 1.0);
        g = clamp(1.12989086 * pow(t - 60.0, -0.0755148), 0.0, 1.0);
    }
    if (t >= 66.0) b = 1.0;
    else if (t > 19.0) b = clamp(0.54320679 * log(t - 10.0) - 1.19625409, 0.0, 1.0);
    return vec3(r, g, b);
}

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}

float valueNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 w = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), w.x), mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), w.x), w.y);
}

// A wall's glow seen [q] of the way from the middle (0) to its outline (1), and past it: growing toward the outline,
// where light runs along the wall, and fading out a little past it ([HALO]: a soft edge, not a cut).
const float HALO = 1.12;
float wallGlow(float q) {
    if (q <= 1.0) {
        float rise = smoothstep(0.6, 1.0, q);
        return rise * rise;
    }
    return 1.0 - smoothstep(1.0, HALO, q);
}

// Where along [dir] (world, from a capture's centre) its atlas shows (LensCaptures.FACES: the camera's look and up);
// [along]: dir's part along that face's look (its depth is along that).
vec2 atlasCoord(vec3 dir, out float along) {
    vec3 a = abs(dir);
    int k;
    vec3 look;
    vec3 up;
    if (a.x >= a.y && a.x >= a.z) {
        k = 1; look = vec3(-1.0, 0.0, 0.0); up = vec3(0.0, 1.0, 0.0);
        if (dir.x > 0.0) { k = 0; look = vec3(1.0, 0.0, 0.0); }
    } else if (a.y >= a.z) {
        k = 3; look = vec3(0.0, -1.0, 0.0); up = vec3(0.0, 0.0, 1.0);
        if (dir.y > 0.0) { k = 2; look = vec3(0.0, 1.0, 0.0); up = vec3(0.0, 0.0, -1.0); }
    } else {
        k = 5; look = vec3(0.0, 0.0, -1.0); up = vec3(0.0, 1.0, 0.0);
        if (dir.z > 0.0) { k = 4; look = vec3(0.0, 0.0, 1.0); }
    }
    vec3 right = normalize(cross(look, up));
    vec3 trueUp = cross(right, look);
    along = dot(dir, look);
    vec2 face = vec2(dot(dir, right), dot(dir, trueUp)) / along * 0.5 + 0.5;
    // (Half a texel in, off the face's edge.)
    float inset = 0.5 / CaptureFace;
    face = clamp(face, inset, 1.0 - inset);
    vec2 tile = vec2(float(k - 3 * (k / 3)), float(k / 3));
    return (tile + face) / vec2(3.0, 2.0);
}

// [n], as the compiler can't tell (LensStylized is 0 or 1): a loop bound by it is kept a loop. Unrolled, and copied
// in at each call, the lens's loops grow past what a driver links in good time.
int lensLoops(int n) {
    return n + min(LensStylized, 0);
}

// The captures, by number (so the trace below is one function, inlined once per call, whichever it reads): a mouth's
// near side (0, 1) and far side (2, 3), what's round the hole (4), round the camera (5), the throat's mouths (6, 7).
const int CAPTURE_NEAR = 0;
const int CAPTURE_FAR = 2;
const int CAPTURE_HOLE = 4;
const int CAPTURE_CAMERA = 5;
const int CAPTURE_THROAT = 6;

// Capture [which]'s colour at [uv] in its atlas.
vec3 captureColour(int which, vec2 uv) {
    if (which == 0) return textureLod(ViewNear0, uv, 0.0).rgb;
    if (which == 1) return textureLod(ViewNear1, uv, 0.0).rgb;
    if (which == 2) return textureLod(ViewFar0, uv, 0.0).rgb;
    if (which == 3) return textureLod(ViewFar1, uv, 0.0).rgb;
    if (which == 4) return textureLod(HoleView, uv, 0.0).rgb;
    if (which == 5) return textureLod(CameraView, uv, 0.0).rgb;
    if (which == 6) return textureLod(ThroatA, uv, 0.0).rgb;
    return textureLod(ThroatB, uv, 0.0).rgb;
}

// Capture [which]'s depth at [uv] in its atlas.
float captureDepth(int which, vec2 uv) {
    if (which == 0) return textureLod(ViewNearDepth0, uv, 0.0).r;
    if (which == 1) return textureLod(ViewNearDepth1, uv, 0.0).r;
    if (which == 2) return textureLod(ViewFarDepth0, uv, 0.0).r;
    if (which == 3) return textureLod(ViewFarDepth1, uv, 0.0).r;
    if (which == 4) return textureLod(HoleViewDepth, uv, 0.0).r;
    if (which == 5) return textureLod(CameraViewDepth, uv, 0.0).r;
    if (which == 6) return textureLod(ThroatADepth, uv, 0.0).r;
    return textureLod(ThroatBDepth, uv, 0.0).r;
}

// How far from capture [which]'s centre its surface is along [dir] (blocks), or -1: nothing there (sky).
float atlasDistance(int which, vec3 dir) {
    float along;
    vec2 uv = atlasCoord(normalize(dir), along);
    float d = captureDepth(which, uv);
    if (d >= 0.99999) return -1.0;
    float n = CaptureRange.x;
    float f = CaptureRange.y;
    float z = 2.0 * n * f / (f + n - (d * 2.0 - 1.0) * (f - n));
    return z / max(along, 1e-3);
}

// What a ray from [origin] (from capture [which]'s centre) along [dir] meets: walked onto its captured surface (the
// point along it whose distance from the centre is the surface's that way, a few times over), so what's near shifts as
// the ray's start does; what's far (or sky) is seen along [dir] as from the centre. [hit]: where it meets it (from the
// centre), or [dir] with [sky] true. (Walked from the surface the centre sees along [dir], not marched out from the
// start: a capture holds what's close round its centre too (a mouth's own surroundings), and a march from near the
// centre meets that first.)
vec3 atlasTrace(int which, vec3 origin, vec3 dir, out vec3 hit, out bool sky) {
    float od = dot(origin, dir);
    float oo = dot(origin, origin);
    float along;
    hit = dir;
    sky = true;
    float t = atlasDistance(which, dir);
    if (t < 0.0) return captureColour(which, atlasCoord(dir, along));
    vec3 towards = origin + dir * t;
    sky = false;
    for (int i = 0; i < lensLoops(4); i++) {
        float r = atlasDistance(which, towards);
        if (r < 0.0) {
            sky = true;
            break;
        }
        t = max(-od + sqrt(max(od * od - oo + r * r, 0.0)), 0.0);
        towards = origin + dir * t;
    }
    if (sky) {
        hit = dir;
        return captureColour(which, atlasCoord(dir, along));
    }
    hit = towards;
    return captureColour(which, atlasCoord(normalize(towards), along));
}

// How far in front of what the frame shows at its pixel the point [p] (from the eye) is: + short of it, - past it
// (behind what's drawn there); 1e30 if it's off the screen or behind the eye. [at]: its place on the screen.
float frameGap(vec3 p, vec3 eye, out vec2 at) {
    vec3 s = screenOfPoint(p + eye);
    at = s.xy;
    if (s.z < 0.5 || s.x < 0.0 || s.x > 1.0 || s.y < 0.0 || s.y > 1.0) return 1e30;
    float d = sceneDistance(s.xy, normalize(p));
    if (d > 1e29) return 1e29;
    return d - length(p);
}

// Where light from [origin] (from the camera) along [dir] meets what the frame shows: marched along it (from near,
// in steps growing from [t]'s quarter, as screen-space reflections are) until it's gone past what's drawn, then
// halved in on where it crossed; xy: where on the screen, z: 1 if it's there, 0 if not (off the screen, nothing
// met). Sky's met along [dir] itself, if that's sky too.
vec3 frameTrace(vec3 origin, vec3 dir, float t) {
    // (Round the eye: the frame's depth is how far from it.)
    vec3 eye = eyeOffset();
    origin -= eye;
    vec2 at;
    float step = max(0.25 * t, 0.25);
    float before = 0.0;
    float gapBefore = frameGap(origin, eye, at);
    float now = 0.0;
    bool crossed = false;
    for (int i = 0; i < lensLoops(24); i++) {
        now = before + step;
        float gap = frameGap(origin + dir * now, eye, at);
        if (gap > 1e29) {
            // (Off the screen, or open sky that way: the sky along dir, if that's sky too.)
            if (gap < 1e30) {
                vec3 sky = screenOf(dir);
                if (sky.z < 0.5 || sky.x < 0.0 || sky.x > 1.0 || sky.y < 0.0 || sky.y > 1.0) return vec3(0.0);
                if (sceneDistance(sky.xy, dir) < 1e29) return vec3(0.0);
                return vec3(sky.xy, 1.0);
            }
            return vec3(0.0);
        }
        if (gap < 0.0) {
            crossed = true;
            break;
        }
        before = now;
        gapBefore = gap;
        step *= 1.4;
    }
    if (!crossed) return vec3(0.0);
    float lo = before;
    float hi = now;
    for (int i = 0; i < lensLoops(12); i++) {
        float mid = 0.5 * (lo + hi);
        if (frameGap(origin + dir * mid, eye, at) > 0.0) lo = mid; else hi = mid;
    }
    // Onto what's drawn, or behind it: halved in on a surface, the point ends on it (no gap); behind something nearer,
    // on its outline, where what's drawn jumps from it to what's behind (a gap the size of the jump). (Judged before
    // halving in, by how far past a step went, light meeting level ground far off from low down was turned away: a
    // long step under the ground looks a long way past it from there.)
    float gapAt = frameGap(origin + dir * hi, eye, at);
    if (abs(gapAt) > 0.02 * (before + length(origin)) + 0.5) return vec3(0.0);
    return vec3(at, 1.0);
}

// What light turned back by the mouth at [centre] (from the camera) meets, from [origin] (from the centre) along
// [dir]: the frame itself where it lands on what the frame shows (current and sharp, and seamless at the rim, where
// light's barely turned; Immersive Portals leaves a mouth the lens draws out of the frame, so it holds what's behind
// it), else the capture's.
vec3 nearLook(int k, vec3 centre, vec3 origin, vec3 dir) {
    vec3 hit;
    bool sky;
    vec3 captured = atlasTrace(CAPTURE_NEAR + k, origin, dir, hit, sky);
    // (Starting where the capture has it, or a little way out.)
    float start = 4.0;
    if (!sky) start = max(length(hit - origin), 0.5);
    vec3 at = frameTrace(centre + origin, dir, start);
    if (at.z < 0.5) return captured;
    float edge = min(min(at.x, 1.0 - at.x), min(at.y, 1.0 - at.y));
    return mix(captured, texture(DiffuseSampler0, at.xy).rgb, smoothstep(0.0, 0.03, edge));
}

// What's seen at [p] (from the camera), a place light was followed to (a module's table found it there): the frame,
// where the eye sees it itself (what's drawn at its pixel is about that far); else the nearer capture to it (round
// the camera, or round the hole), seen from its centre; else the frame at its pixel anyway.
vec3 lensColourAt(vec3 p) {
    vec3 eye = eyeOffset();
    vec2 at;
    float gap = frameGap(p - eye, eye, at);
    if (gap < 1e29 && abs(gap) < 0.03 * length(p - eye) + 0.5) return texture(DiffuseSampler0, at).rgb;
    // (The nearer capture to it: round the camera, or round the hole.)
    float along;
    bool byCamera = CameraViewAt.w > 0.5;
    if (byCamera && HoleViewCount > 0) byCamera = length(p - CameraViewAt.xyz) < length(p - HoleViewAt.xyz);
    if (byCamera) return captureColour(CAPTURE_CAMERA, atlasCoord(normalize(p - CameraViewAt.xyz), along));
    if (HoleViewCount > 0) return captureColour(CAPTURE_HOLE, atlasCoord(normalize(p - HoleViewAt.xyz), along));
    vec3 s = screenOfPoint(p);
    return texture(DiffuseSampler0, clamp(s.xy, 0.0, 1.0)).rgb;
}

// Whether [p] (from the camera) is past what's there: past what the frame shows at its pixel, where the frame has it
// ([known]: on the screen, in front of the eye); else past what's round the hole, as captured.
bool lensPast(vec3 p, out bool known) {
    vec3 eye = eyeOffset();
    vec2 at;
    float gap = frameGap(p - eye, eye, at);
    known = gap < 1e30;
    if (known) return gap < 0.0;
    if (HoleViewCount == 0) return false;
    float r = atlasDistance(CAPTURE_HOLE, p - HoleViewAt.xyz);
    return r >= 0.0 && length(p - HoleViewAt.xyz) >= r;
}

// What bent light from [from] (from the camera) along [ray] meets: the frame where it lands on what the frame shows,
// else the capture nearest [from] (round the camera, a hole, or a mouth's own side), else [instead] (the pixel as it
// was: nothing better known).
vec3 bentLook(vec3 from, vec3 ray, vec3 instead, float sceneAt, float turned) {
    // (Barely turned: the frame along the way it's going now, as from the eye; what it's passed is too little to shift.)
    if (turned < SLIGHT) {
        vec3 along = screenOf(ray);
        if (along.z > 0.5 && along.x >= 0.0 && along.x <= 1.0 && along.y >= 0.0 && along.y <= 1.0) return texture(DiffuseSampler0, along.xy).rgb;
    }
    int which = -1;
    float best = 1e30;
    vec3 centre = vec3(0.0);
    if (HoleViewCount > 0) {
        which = MAX_VIEWS;
        best = length(from - HoleViewAt.xyz);
        centre = HoleViewAt.xyz;
    }
    for (int k = 0; k < ViewCount; k++) {
        float d = length(from - Views[k].xyz);
        if (d < best) { best = d; which = k; centre = Views[k].xyz; }
    }
    // (What's round the camera, for light turned near it: the frame has nothing past its edges.)
    if (CameraViewAt.w > 0.5 && length(from - CameraViewAt.xyz) < best) {
        which = MAX_VIEWS + 1;
        best = length(from - CameraViewAt.xyz);
        centre = CameraViewAt.xyz;
    }
    vec3 captured = instead;
    float start = 8.0;
    if (which >= 0) {
        vec3 hit;
        bool sky;
        vec3 origin = from - centre;
        int capture = CAPTURE_NEAR + which;
        if (which == MAX_VIEWS) capture = CAPTURE_HOLE;
        if (which == MAX_VIEWS + 1) capture = CAPTURE_CAMERA;
        captured = atlasTrace(capture, origin, ray, hit, sky);
        if (!sky) start = max(length(hit - origin), 0.5);
    }
    // (Not far turned, what it meets is near what the pixel showed: from there, the walk settles.)
    if (sceneAt < 1e29 && turned < STRAIGHT) start = max(sceneAt - length(from - eyeOffset()), 0.5);
    vec3 at = frameTrace(from, ray, start);
    if (at.z < 0.5) {
        // (Not met, but not far turned: the frame along the way it's going, as from the eye, is nearer the truth than
        // a capture seen from elsewhere.)
        if (turned < STRAIGHT) {
            vec3 along = screenOf(ray);
            if (along.z > 0.5 && along.x >= 0.0 && along.x <= 1.0 && along.y >= 0.0 && along.y <= 1.0) return texture(DiffuseSampler0, along.xy).rgb;
        }
        return captured;
    }
    float edge = min(min(at.x, 1.0 - at.x), min(at.y, 1.0 - at.y));
    return mix(captured, texture(DiffuseSampler0, at.xy).rgb, smoothstep(0.0, 0.03, edge));
}

vec3 viewFar(int k, vec3 origin, vec3 dir) {
    vec3 hit;
    bool sky;
    return atlasTrace(CAPTURE_FAR + k, origin, dir, hit, sky);
}

// The angle a pixel spans (radians).
float pixelAngle() {
    return 2.0 / VeilCamera.ProjMat[1][1] / float(textureSize(DiffuseSampler0, 0).y);
}

// The modules' data (LensModules.pack).
float lensData(int i) {
    return texelFetch(LensData, ivec2(i & 1023, i >> 10), 0).r;
}

vec3 lensVec3(int i) {
    return vec3(lensData(i), lensData(i + 1), lensData(i + 2));
}

#define LENS_LAYERS 4
// How many times light's followed on from a source that sends it back out (a mouth it went round): so a source behind
// another is seen round it, lensed; the last time round, the source reads its capture instead.
#define LENS_SEGMENTS 3

// A pixel's line of sight, and what the sources make of it, added up as each answers.
struct LensRay {
    vec3 eye;              // where it's seen from (the camera, moved by view bobbing), from the camera
    vec3 dir;              // its line of sight (unit)
    float sceneAt;         // how far along it the frame's geometry is (1e30: sky)
    float least;           // turns less than this are none
    vec3 turn;             // its turns, added: each angle about its axis
    vec3 pivot;            // where it's turned, weighted by how far
    float weight;
    float capturedAt;      // the nearest capture along it (1e30: none)
    vec3 viewColour;       // the nearest view along it, and where
    float viewAt;
    float keepAt;          // the nearest place it's left as drawn
    vec3 glow;             // light added (walls seen edge-on)
    vec4 layer[LENS_LAYERS]; // light in front, nearest first (rgb, cover), and where
    float layerAt[LENS_LAYERS];
    int layers;
    int skip;              // the source (its record) that sent it out from where it starts: not met again there
    bool mayGoOn;          // whether a source may send it on (lensOnward), or must say what's seen (the last time)
    float onwardAt;        // the nearest place a source sends it on from, and from where (from the camera), which way
    vec3 onwardFrom;
    vec3 onwardDir;
    int onwardSource;
};

// A line of sight from [eye] (from the camera) along [dir], the frame's geometry [sceneAt] along it, nothing yet made
// of it; [skip]: the source it's just left (-1: none), and whether it may be sent on.
LensRay lensStart(vec3 eye, vec3 dir, float sceneAt, int skip, bool mayGoOn) {
    LensRay ray;
    ray.eye = eye;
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
    ray.skip = skip;
    ray.mayGoOn = mayGoOn;
    ray.onwardAt = 1e30;
    ray.onwardFrom = vec3(0.0);
    ray.onwardDir = dir;
    ray.onwardSource = -1;
    return ray;
}

// [ray] turned by [angle] toward [toward] (its part square to the line of sight), as at [at].
void lensBend(inout LensRay ray, vec3 toward, float angle, vec3 at) {
    vec3 across = toward - ray.dir * dot(toward, ray.dir);
    float size = length(across);
    if (size < 1e-9 || abs(angle) < 1e-9) return;
    ray.turn += angle * cross(ray.dir, across / size);
    ray.pivot += abs(angle) * at;
    ray.weight += abs(angle);
}

// [ray] captured [at] along it (fallen in: black).
void lensCapture(inout LensRay ray, float at) {
    ray.capturedAt = min(ray.capturedAt, at);
}

// What's seen [at] along [ray] is [colour] (a source shows something else there: a mouth seen into).
void lensView(inout LensRay ray, vec3 colour, float at) {
    if (at < ray.viewAt) {
        ray.viewAt = at;
        ray.viewColour = colour;
    }
}

// [at] along [ray], source [source] (its record) sends the light on: out from [from] (from the camera) along [dir],
// where every source has its say again (only if [ray].mayGoOn).
void lensOnward(inout LensRay ray, int source, float at, vec3 from, vec3 dir) {
    if (at < ray.onwardAt) {
        ray.onwardAt = at;
        ray.onwardFrom = from;
        ray.onwardDir = dir;
        ray.onwardSource = source;
    }
}

// What's seen [at] along [ray] and past is the frame as drawn (Immersive Portals' far side, say).
void lensKeep(inout LensRay ray, float at) {
    ray.keepAt = min(ray.keepAt, at);
}

// Light [colour] covering [cover] of what's behind, [at] along [ray] (the nearest LENS_LAYERS are kept).
void lensEmit(inout LensRay ray, vec3 colour, float cover, float at) {
    if (cover <= 0.0) return;
    if (ray.layers == LENS_LAYERS && at >= ray.layerAt[LENS_LAYERS - 1]) return;
    int i = min(ray.layers, LENS_LAYERS - 1);
    while (i > 0 && ray.layerAt[i - 1] > at) {
        ray.layer[i] = ray.layer[i - 1];
        ray.layerAt[i] = ray.layerAt[i - 1];
        i -= 1;
    }
    ray.layer[i] = vec4(colour, cover);
    ray.layerAt[i] = at;
    ray.layers = min(ray.layers + 1, LENS_LAYERS);
}

// Light added to what's seen (glowing, see-through).
void lensGlow(inout LensRay ray, vec3 colour) {
    ray.glow += colour;
}

// [v] turned by the rotation vector [w] (its length the angle).
vec3 lensTurned(vec3 v, vec3 w) {
    float a = length(w);
    if (a < 1e-9) return v;
    vec3 k = w / a;
    return v * cos(a) + cross(k, v) * sin(a) + k * dot(k, v) * (1.0 - cos(a));
}

