// The lens's core (lens.fsh; Lens): what every module (LensModule, lens_modules/*.glsl, put
// together as astronautics:lens_modules) can use: the frame and the captures, the shares of a bend picked up,
// light's way onto the frame (frameTrace) and into captures (atlasTrace), and LensRay, what a module answers into.
// (An include, not the pass's own text: Veil puts includes ahead of a shader's body, and the modules need it.)

uniform sampler2D DiffuseSampler0;
uniform sampler2D DiffuseDepthSampler;

uniform sampler2D LensData;         // the modules' data (LensModules.pack): one float a texel, 1024 a row
uniform float LensTime;             // seconds, for walls' shimmer
uniform int LensStylized;           // 1: touches that aren't strictly real too (AstronauticsConfig.LensMode.STYLIZED)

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

uniform int InThroat;               // 1 if the camera's in a wormhole's throat (LensCaptures.throatView), 2 in a tear's (LensCaptures.riftView)
uniform vec4 ThroatN;               // xyz: the direction round the throat the camera's at (B's level's axes); w: l / H
uniform vec4 ThroatEx;              // xyz: where the level's +x leads there (unit, the same axes); w: the mouths' radius R
uniform vec4 ThroatEy;              // xyz: where its +y does (in a throat's own level, along it: ThroatN)
uniform vec4 ThroatEz;              // xyz: where its +z does; w: the throat's radius there
uniform sampler2D ThroatA;          // what's round mouth A, and round B (six faces, 3 by 2, as the views')
uniform sampler2D ThroatADepth;
uniform sampler2D ThroatB;
uniform sampler2D ThroatBDepth;
uniform sampler2D ThroatPaths;      // light toward B from l (rows, -H to H) at sin a from the axis (columns, 0 to 1):
                                    // R its whole sweep round the throat (out to far off), G +1 through to B, -1 back to A

uniform sampler2D LensTable0;        // the modules' tables (lens_tables.fsh: LensTable), six float4s a place
uniform sampler2D LensTable1;
uniform sampler2D LensTable2;
uniform sampler2D LensTable3;
uniform sampler2D LensTable4;
uniform sampler2D LensTable5;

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
    if (k == 4) return texture(LensTable4, uv);
    return texture(LensTable5, uv);
}

uniform sampler2D LensApart0;        // what the sources solved ahead of the pass make of each pixel's line of sight (lens_apart.fsh: lensApart)
uniform sampler2D LensApart1;
uniform sampler2D LensApart2;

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

// Where capture [which] is taken from (from the camera); a capture in another world (a mouth's far side, a throat's
// mouths), its own centre: what's looked for in it is from there.
vec3 captureCentre(int which) {
    if (which == CAPTURE_HOLE) return HoleViewAt.xyz;
    if (which == CAPTURE_CAMERA) return CameraViewAt.xyz;
    if (which >= CAPTURE_NEAR && which < CAPTURE_NEAR + MAX_VIEWS) return Views[which - CAPTURE_NEAR].xyz;
    return vec3(0.0);
}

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
// met). Nothing met on the way, it's the sky along [dir] itself, if that's sky.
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
        // (Off the screen. Over open sky it goes on: there may be something past it yet.)
        if (gap >= 1e30) return vec3(0.0);
        if (gap < 0.0) {
            crossed = true;
            break;
        }
        before = now;
        gapBefore = gap;
        step *= 1.4;
    }
    if (!crossed) {
        // (Nothing met: the sky along dir, if that's on the screen and sky there.)
        vec3 sky = screenOf(dir);
        if (sky.z < 0.5 || sky.x < 0.0 || sky.x > 1.0 || sky.y < 0.0 || sky.y > 1.0) return vec3(0.0);
        if (sceneDistance(sky.xy, dir) < 1e29) return vec3(0.0);
        return vec3(sky.xy, 1.0);
    }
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



// The ways light's looked for once the sources have had their say (lensLook; the pass's one lookUp, made once so its
// traces are in the pass once: each copy of them costs registers every pixel pays for).
const int LOOK_TRACE = 0;           // bent light: the frame where it lands on what's drawn (the cheap ways first, little
                                    // turned), else the capture nearest where it's turned
const int LOOK_NEAR = 1;            // light out of a mouth on this side: the frame where it lands, else capture [capture]
const int LOOK_CAPTURE = 2;         // capture [capture] alone (what's round a mouth in another world)
const int LOOK_POINT = 3;           // what's at [from] itself: the frame where the eye sees it, else capture [capture] (or the nearer)

// What light from [from] (from the camera; for captures in another world, from their centre) along [dir] meets, the
// [kind] way; [instead]: the pixel as it was, where nothing's known; [sceneAt], [turned]: how far along its own line
// the frame's geometry was, how far it's turned (LOOK_TRACE).
vec3 lensLookUp(int kind, int capture, vec3 from, vec3 dir, vec3 instead, float sceneAt, float turned) {
    vec3 eye = eyeOffset();
    vec3 centre = captureCentre(capture);
    float along;
    if (kind == LOOK_POINT) {
        vec2 at;
        float gap = frameGap(from - eye, eye, at);
        if (gap < 1e29 && abs(gap) < 0.03 * length(from - eye) + 0.5) return texture(DiffuseSampler0, at).rgb;
        // (Off the frame: the capture asked for (round a mouth), else the nearer of round the camera or the hole.)
        if (capture >= 0) return captureColour(capture, atlasCoord(normalize(from - centre), along));
        // (The nearer capture to it: round the camera, or round the hole.)
        bool byCamera = CameraViewAt.w > 0.5;
        if (byCamera && HoleViewCount > 0) byCamera = length(from - CameraViewAt.xyz) < length(from - HoleViewAt.xyz);
        if (byCamera) return captureColour(CAPTURE_CAMERA, atlasCoord(normalize(from - CameraViewAt.xyz), along));
        if (HoleViewCount > 0) return captureColour(CAPTURE_HOLE, atlasCoord(normalize(from - HoleViewAt.xyz), along));
        vec3 s = screenOfPoint(from);
        return texture(DiffuseSampler0, clamp(s.xy, 0.0, 1.0)).rgb;
    }
    vec3 onScreen = screenOf(dir);
    bool alongOn = onScreen.z > 0.5 && onScreen.x >= 0.0 && onScreen.x <= 1.0 && onScreen.y >= 0.0 && onScreen.y <= 1.0;
    if (kind == LOOK_TRACE) {
        // (Barely turned: the frame along the way it's going now, as from the eye; what it's passed is too little to
        // shift.)
        if (turned < SLIGHT && alongOn) return texture(DiffuseSampler0, onScreen.xy).rgb;
        // Not far turned, the cheap ways first (most of the frame, round a source, is only a little turned). Sky still
        // sky the way it goes now: that sky. Else what it meets is near what the pixel showed: from there along the
        // turned line, onto what's drawn where that falls, a few times over; if that's on what's drawn, that.
        if (turned < STRAIGHT) {
            if (sceneAt > 1e29) {
                if (alongOn && sceneDistance(onScreen.xy, dir) > 1e29) return texture(DiffuseSampler0, onScreen.xy).rgb;
            } else {
                float t = max(sceneAt - length(from - eye), 0.5);
                for (int i = 0; i < lensLoops(3); i++) {
                    vec3 s = screenOfPoint(from + dir * t);
                    if (s.z < 0.5 || s.x < 0.0 || s.x > 1.0 || s.y < 0.0 || s.y > 1.0) {
                        t = -1.0;
                        break;
                    }
                    vec3 look = rayAt(s.xy);
                    float d = sceneDistance(s.xy, look);
                    if (d > 1e29) {
                        t = -1.0;
                        break;
                    }
                    t = max(dot(eye + look * d - from, dir), 0.0);
                }
                if (t > 0.0) {
                    vec2 at;
                    float gap = frameGap(from + dir * t - eye, eye, at);
                    if (gap < 1e29 && abs(gap) < 0.02 * t + 0.2) return texture(DiffuseSampler0, at).rgb;
                }
            }
        }
    }
    // Walked onto the frame (frameTrace); where it isn't met, or is by the frame's edge, the capture's too.
    vec3 at = vec3(0.0);
    float edge = 0.0;
    if (kind != LOOK_CAPTURE) {
        float start = 4.0;
        if (kind == LOOK_TRACE) {
            start = 8.0;
            if (sceneAt < 1e29 && turned < STRAIGHT) start = max(sceneAt - length(from - eye), 0.5);
        }
        at = frameTrace(from, dir, start);
        if (at.z > 0.5) {
            edge = min(min(at.x, 1.0 - at.x), min(at.y, 1.0 - at.y));
            if (edge >= 0.03) return texture(DiffuseSampler0, at.xy).rgb;
        }
    }
    if (kind == LOOK_TRACE) {
        // (Bent light's capture: the nearest [from] of round the camera, a hole, or a mouth's own side.)
        capture = -1;
        float best = 1e30;
        if (HoleViewCount > 0) {
            capture = CAPTURE_HOLE;
            best = length(from - HoleViewAt.xyz);
            centre = HoleViewAt.xyz;
        }
        for (int k = 0; k < ViewCount; k++) {
            float d = length(from - Views[k].xyz);
            if (d < best) { best = d; capture = CAPTURE_NEAR + k; centre = Views[k].xyz; }
        }
        // (What's round the camera, for light turned near it: the frame has nothing past its edges.)
        if (CameraViewAt.w > 0.5 && length(from - CameraViewAt.xyz) < best) {
            capture = CAPTURE_CAMERA;
            centre = CameraViewAt.xyz;
        }
    }
    vec3 captured = instead;
    if (capture >= 0) {
        vec3 hit;
        bool sky;
        captured = atlasTrace(capture, from - centre, dir, hit, sky);
    }
    if (kind == LOOK_CAPTURE) return captured;
    if (at.z < 0.5) {
        // (Not met, but not far turned: the frame along the way it's going, as from the eye, is nearer the truth than
        // a capture seen from elsewhere.)
        if (kind == LOOK_TRACE && turned < STRAIGHT && alongOn) return texture(DiffuseSampler0, onScreen.xy).rgb;
        return captured;
    }
    return mix(captured, texture(DiffuseSampler0, at.xy).rgb, smoothstep(0.0, 0.03, edge));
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

// (Two: a disk and one more. Each is five floats every pixel carries through every source: more and the pass runs
// out of registers.)
#define LENS_LAYERS 2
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
    vec3 glow;             // light added (walls seen edge-on)
    vec4 layer[LENS_LAYERS]; // light in front, nearest first (rgb, cover), and where
    float layerAt[LENS_LAYERS];
    int layers;
    int skip;              // the source (its record) that sent it out from where it starts: not met again there
    bool mayGoOn;          // whether a source may send it on (lensOnward), or must say what's seen (the last time)
    // Where it stops, the nearest a source says (one record whatever the way: every float here every pixel carries
    // through every source): how far, which way (STOP_*, or a LOOK_* way to look for what's seen), a capture or the
    // source sending it on, and from where (or the colour seen) and which way.
    float stopAt;
    int stopKind;
    int stopWhich;
    vec3 stopFrom;
    vec3 stopDir;
};

const int STOP_NONE = -1;
const int STOP_CAPTURED = -2;        // fallen in: black
const int STOP_VIEW = -3;            // [stopFrom] the colour seen
const int STOP_KEEP = -4;            // the frame as drawn, there and past
const int STOP_ONWARD = -5;          // sent on from [stopFrom] along [stopDir] by source [stopWhich]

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
    ray.glow = vec3(0.0);
    for (int i = 0; i < LENS_LAYERS; i++) {
        ray.layer[i] = vec4(0.0);
        ray.layerAt[i] = 1e30;
    }
    ray.layers = 0;
    ray.skip = skip;
    ray.mayGoOn = mayGoOn;
    ray.stopAt = 1e30;
    ray.stopKind = STOP_NONE;
    ray.stopWhich = -1;
    ray.stopFrom = vec3(0.0);
    ray.stopDir = dir;
    return ray;
}

// Light through a warp's field (a bubble's, a tube's: physics-core's WarpBubble, WarpTubeSegment, KrasnikovSegment),
// as the mod has it, its wall soft. Light's (covariant) momentum p (energy 1, p_t = -1) obeys Hamilton's equations for
//     H(x, p) = g^tt - 2 tau (a . p) + |p|^2 + c (a . p)^2 = 0
// (inverse metric g^tt, g^ti = tau a, g^ij = delta + c a a^T, all of the wall's profile f, 0 outside to 1 inside, a
// the way it pushes): dx/dlambda = dH/dp, dp/dlambda = -dH/dx = -(dH/df) f'(s) grad s (s: where in the wall). Outside
// (f 0) and deep inside (f 1) it's uniform and light's straight; through the wall it's stepped (RK4, lensWarpStep's
// caller): turning, or back off the wall, as Hamilton has it. Light followed back from the camera is light in the
// time-reversed spacetime: tau turned round (here: Alcubierre's +v f, Krasnikov's +2(1-k)/(1+k)^2).

const int WARP_ALCUBIERRE = 0;       // tau v f, c -v^2 f^2 (a bubble, a warp tube)
const int WARP_KRASNIKOV = 1;        // k = 1 - (1 - kIn) f: g^tt -4k/(1+k)^2, tau 2(1-k)/(1+k)^2, c 4/(1+k)^2 - 1

// The metric's parts (g^tt, tau, c) at profile [f] for a [kind] warp of [strength] (speed v; Krasnikov's kIn), and
// their rates in f, [rate].
vec3 lensWarpMetric(int kind, float f, float strength, out vec3 rate) {
    if (kind == WARP_KRASNIKOV) {
        float k = 1.0 - (1.0 - strength) * f;
        float q = 1.0 / ((1.0 + k) * (1.0 + k));
        float dq = -2.0 * q / (1.0 + k);
        float dk = -(1.0 - strength);
        rate = vec3(-4.0 * q - 4.0 * k * dq, -2.0 * q + 2.0 * (1.0 - k) * dq, 4.0 * dq) * dk;
        return vec3(-4.0 * k * q, 2.0 * (1.0 - k) * q, 4.0 * q - 1.0);
    }
    rate = vec3(0.0, strength, -2.0 * strength * strength * f);
    return vec3(-1.0, strength * f, -strength * strength * f * f);
}

// dH/dp at [p] where the metric's [g] (lensWarpMetric's), pushing along [a]: the way light goes (dx/dlambda); and
// [dHdf], H's rate in f there.
vec3 lensWarpFlow(vec3 g, vec3 rate, vec3 a, vec3 p, out float dHdf) {
    float ap = dot(a, p);
    dHdf = rate.x - 2.0 * rate.y * ap + rate.z * ap * ap;
    return -2.0 * g.y * a + 2.0 * p + 2.0 * g.z * a * ap;
}

// Light seen along [d] from a camera where the metric's [g]: its momentum. Carried with the field (a warp's: its own
// observers', who see p's direction), along d, its size from H = 0; standing still in it ([still]: a Krasnikov tube's,
// static, who see the way light comes, dx/dlambda), the momentum whose way is d: dx/dlambda = 2 (I + c a a^T) p - 2 tau
// a = lambda d solved for p, p = lambda P1 + P0, and lambda from H = 0.
vec3 lensWarpSeen(vec3 g, vec3 a, vec3 d, bool still) {
    if (still) {
        float shrink = g.z / (1.0 + g.z);
        vec3 p1 = 0.5 * (d - shrink * a * dot(a, d));
        vec3 p0 = g.y * a / (1.0 + g.z);
        float a1 = dot(a, p1);
        float a0 = dot(a, p0);
        float qa = dot(p1, p1) + g.z * a1 * a1;
        float qb = -2.0 * g.y * a1 + 2.0 * dot(p1, p0) + 2.0 * g.z * a1 * a0;
        float qc = g.x - 2.0 * g.y * a0 + dot(p0, p0) + g.z * a0 * a0;
        float lambda = (-qb + sqrt(max(qb * qb - 4.0 * qa * qc, 0.0))) / (2.0 * qa);
        return lambda * p1 + p0;
    }
    float ad = dot(a, d);
    float qa = 1.0 + g.z * ad * ad;
    float qb = -2.0 * g.y * ad;
    float lambda = (-qb + sqrt(max(qb * qb - 4.0 * qa * g.x, 0.0))) / (2.0 * qa);
    return d * lambda;
}

// The wall's profile at [s] (1 on the wall, less inside): a tanh wall of sharpness [sigma] (physics-core's wall()),
// or, [inner] > 0, exactly 1 inside inner easing to exactly 0 at 1 by smootherstep (CompactWarpBubble); and its rate in
// s, [rate].
float lensWarpProfile(float s, float sigma, float inner, out float rate) {
    if (inner > 0.0) {
        float t = clamp((1.0 - s) / (1.0 - inner), 0.0, 1.0);
        rate = 0.0;
        if (t > 0.0 && t < 1.0) rate = -30.0 * t * t * (1.0 - t) * (1.0 - t) / (1.0 - inner);
        return t * t * t * (t * (6.0 * t - 15.0) + 10.0);
    }
    float a = tanh(sigma * (s + 1.0));
    float b = tanh(sigma * (s - 1.0));
    float norm = 2.0 * tanh(sigma);
    rate = sigma * ((1.0 - a * a) - (1.0 - b * b)) / norm;
    return (a - b) / norm;
}

// Where in s the wall is (from, to): outside it, the profile's within a thousandth or so of 0 or 1.
vec2 lensWarpBand(float sigma, float inner) {
    if (inner > 0.0) return vec2(inner, 1.0);
    return vec2(max(1.0 - 4.0 / sigma, 0.0), 1.0 + 4.0 / sigma);
}

// Light stepped from [x], [p] along its way, passed [before] then: whether it's met what the frame shows on the way, and
// where ([hit]; halved in on along the chord, and on what's drawn there, not its outline).
bool lensMeets(vec3 before, vec3 x, inout bool wasPast, out vec3 hit) {
    vec3 eye = eyeOffset();
    vec2 at;
    hit = x;
    float gap = frameGap(x - eye, eye, at);
    bool past = gap < 0.0;
    bool met = false;
    if (past && !wasPast) {
        float lo = 0.0;
        float hi = 1.0;
        for (int j = 0; j < lensLoops(8); j++) {
            float mid = 0.5 * (lo + hi);
            if (frameGap(mix(before, x, mid) - eye, eye, at) < 0.0) hi = mid;
            else lo = mid;
        }
        hit = mix(before, x, hi);
        float g = frameGap(hit - eye, eye, at);
        met = abs(g) < 0.03 * length(hit - eye) + 0.5;
    }
    wasPast = past;
    return met;
}

// Where along [rd] from [ro] the line first meets the capsule round [pa]-[pb] of radius [r] (-1: never; Quilez's).
float lensCapsule(vec3 ro, vec3 rd, vec3 pa, vec3 pb, float r) {
    vec3 ba = pb - pa;
    vec3 oa = ro - pa;
    float baba = dot(ba, ba);
    float bard = dot(ba, rd);
    float baoa = dot(ba, oa);
    float qa = baba - bard * bard;
    float qb = baba * dot(rd, oa) - baoa * bard;
    float qc = baba * dot(oa, oa) - baoa * baoa - r * r * baba;
    float h = qb * qb - qa * qc;
    // Its side (the cylinder), else the end it comes in by: the sphere there.
    vec3 oc = oa;
    if (qa > 1e-9) {
        if (h < 0.0) return -1.0;
        float t = (-qb - sqrt(h)) / qa;
        float y = baoa + t * bard;
        if (y > 0.0 && y < baba) return t;
        if (y > 0.0) oc = ro - pb;
    } else if (bard < 0.0) {
        // (Along its spine: in by the end it meets first.)
        oc = ro - pb;
    }
    float cb = dot(rd, oc);
    float ch = cb * cb - dot(oc, oc) + r * r;
    if (ch > 0.0) return -cb - sqrt(ch);
    return -1.0;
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

// [ray] stops [at] along it, the [kind] way (STOP_* or LOOK_*), if nearer than where it stopped.
void lensStop(inout LensRay ray, float at, int kind, int which, vec3 from, vec3 dir) {
    if (at < ray.stopAt) {
        ray.stopAt = at;
        ray.stopKind = kind;
        ray.stopWhich = which;
        ray.stopFrom = from;
        ray.stopDir = dir;
    }
}

// [ray] captured [at] along it (fallen in: black).
void lensCapture(inout LensRay ray, float at) {
    lensStop(ray, at, STOP_CAPTURED, -1, vec3(0.0), ray.dir);
}

// What's seen [at] along [ray] is [colour] (a source shows something else there).
void lensView(inout LensRay ray, vec3 colour, float at) {
    lensStop(ray, at, STOP_VIEW, -1, colour, ray.dir);
}

// What's seen [at] along [ray] is what light from [from] along [dir] meets, looked for the [kind] way (LOOK_*; capture
// [capture]), once every source has had its say (lensLookUp): a source asks, not looks.
void lensLook(inout LensRay ray, float at, int kind, int capture, vec3 from, vec3 dir) {
    lensStop(ray, at, kind, capture, from, dir);
}

// [at] along [ray], source [source] (its record) sends the light on: out from [from] (from the camera) along [dir],
// where every source has its say again (only if [ray].mayGoOn).
void lensOnward(inout LensRay ray, int source, float at, vec3 from, vec3 dir) {
    lensStop(ray, at, STOP_ONWARD, source, from, dir);
}

// What's seen [at] along [ray] and past is the frame as drawn (Immersive Portals' far side, say).
void lensKeep(inout LensRay ray, float at) {
    lensStop(ray, at, STOP_KEEP, -1, vec3(0.0), ray.dir);
}

// Light [colour] covering [cover] of what's behind, [at] along [ray] (the nearest LENS_LAYERS are kept). Put in its
// place by a swap at each place in turn, the farther carried on down (nearer than what's there, or it's free: 1e30), so
// every place is a fixed one: an array indexed as it goes is kept in memory, not registers, and every pixel pays.
void lensEmit(inout LensRay ray, vec3 colour, float cover, float at) {
    if (cover <= 0.0) return;
    vec4 value = vec4(colour, cover);
    float where = at;
    for (int k = 0; k < LENS_LAYERS; k++) {
        if (where < ray.layerAt[k]) {
            vec4 v = ray.layer[k];
            float w = ray.layerAt[k];
            ray.layer[k] = value;
            ray.layerAt[k] = where;
            value = v;
            where = w;
        }
    }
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

// What [ray], from the eye, was found to come to ahead of the pass, by the sources solved there (LensModule.apart; lens_apart.fsh), put into three float4s: 0 which way it's looked for and how
// far off it stops, or its turn; 1 from where and in which capture, or where it's turned and how far in all; 2 its glow, and how it stops (100 on; 0: it doesn't).
void lensApartPut(LensRay ray, out vec4 a, out vec4 b, out vec4 c) {
    c = vec4(ray.glow, 0.0);
    if (ray.stopKind != STOP_NONE) {
        a = vec4(ray.stopDir, ray.stopAt);
        b = vec4(ray.stopFrom, float(ray.stopWhich));
        c.w = float(ray.stopKind + 100);
    } else {
        a = vec4(ray.turn, 0.0);
        b = vec4(ray.pivot / max(ray.weight, 1e-9), ray.weight);
    }
}

// Taken up by the pass at the same pixel. (Light another source has sent on isn't the pixel's own line of sight: nothing's known of it.)
void lensApart(inout LensRay ray) {
    if (ray.skip >= 0) return;
    ivec2 at = ivec2(gl_FragCoord.xy);
    vec4 c = texelFetch(LensApart2, at, 0);
    vec4 a = texelFetch(LensApart0, at, 0);
    vec4 b = texelFetch(LensApart1, at, 0);
    ray.glow += c.rgb;
    if (c.w > 0.5) {
        lensStop(ray, a.w, int(c.w + 0.5) - 100, int(floor(b.w + 0.5)), b.xyz, a.xyz);
    } else {
        ray.turn += a.xyz;
        ray.pivot += b.xyz * b.w;
        ray.weight += b.w;
    }
}
