#veil:buffer veil:camera VeilCamera

// The stylized lens (StylizedLens): spacetime's sources drawn over the finished frame in closed form, nothing marched.
// Each pixel's light is followed back as a straight line from the camera, bent once where it passes nearest each source
// (thin-lens style), and what it meets is found again along the bent line: on the frame's own depth (frameTrace), or
// where it leaves the screen, in a capture of what's round the source (LensCaptures; atlasTrace). Light that meets the
// frame before a source's nearest is bent by only the share it's built up by then (massShare, flareShare). Holes:
// light within the shadow's edge (Bardeen's Kerr edge, HoleShadow) is captured, black; light outside it is bent toward
// the hole by Schwarzschild's bend shifted to each side's Kerr edge (holeBending), 4M/b far out and without limit at
// the edge, so the frame behind wraps round the shadow into an Einstein ring; the accretion disk is met on the line
// before the bend (the near side, seen straight) or after it (the far side, seen over the top and under the bottom;
// light skimming the edge, wound round, shows the disk again in a thin photon ring). Masses bend light weakly, either
// way. Wormhole mouths seen through: an Ellis throat (physics-core Throat), light passing bent by its flare and light
// meeting the mouth carried through to the twin's capture or turned back out. Other mouths bend light round their
// throats, and Immersive Portals' far side shows through. Warp bubbles (ellipsoids, met in closed form) and tubes
// (capsules) glow where their walls are seen edge-on, a bubble's blue ahead and red behind, a warp tube's cyan and a
// Krasnikov tube's violet, and bend what's seen through them a little.

uniform sampler2D DiffuseSampler0;
uniform sampler2D DiffuseDepthSampler;

#define MAX_HOLES 8
#define MAX_MASSES 16
#define SHADOW_BINS 32
#define DISK_SAMPLES 16

uniform int HoleCount;
uniform vec4 Holes[MAX_HOLES];      // xyz: centre from the camera (blocks); w: mass M (geometric, blocks)
uniform vec4 HoleAlpha[MAX_HOLES];  // xyz: unit, across the spin axis as seen (−: the side turning toward the camera)
uniform vec4 HoleBeta[MAX_HOLES];   // xyz: unit, along the spin axis as seen
#define BEND_TABLE 128
uniform float HoleBendTable[BEND_TABLE]; // Schwarzschild's bend at u = 3 sqrt(3) M / b, u = k / BEND_TABLE, less -ln(1 - u)
                                         // (smooth: the run-up to the edge is put back in closed form)
uniform float HoleShadow[MAX_HOLES * SHADOW_BINS]; // the shadow's edge (M) in equal angles from +alpha toward +beta
uniform vec4 Disks[MAX_HOLES];      // x: brightness (Eddington ratio; 0: no disk), y/z: inner/outer radius (blocks),
                                    // w: +1 counter-clockwise seen from above, −1 clockwise
uniform float DiskProfile[MAX_HOLES * DISK_SAMPLES]; // its temperature (of its hottest), log-spaced inner to outer
uniform int DiskScheme;             // RelativityConfig.DiskScheme: 0 realistic, 1 movie, 2 custom
uniform vec4 DiskGradient[8];       // the movie or custom scheme's colours, hottest first
uniform float DiskTime;             // seconds × c (blocks of light travel), for the gas's turning

uniform int MassCount;
uniform vec4 Masses[MAX_MASSES];    // xyz: centre from the camera; w: mass (geometric, blocks; either sign)
uniform float MassSoftening[MAX_MASSES];

#define MAX_MOUTHS 8
#define MAX_BUBBLES 8
#define MAX_SEGMENTS 64

uniform int MouthCount;
uniform vec4 Mouths[MAX_MOUTHS];    // xyz: a wormhole mouth's centre from the camera; w: its throat (blocks)

uniform int BubbleCount;
uniform vec4 Bubbles[MAX_BUBBLES];  // xyz: a warp bubble's centre from the camera; w: its speed (times c)
uniform vec4 BubbleAxes[3 * MAX_BUBBLES]; // xyz: its semi-axes, each over its length squared (a point's coordinates
                                          // along them its place in the unit sphere)
uniform vec4 BubbleDirections[MAX_BUBBLES]; // xyz: unit, the way it moves

uniform int SegmentCount;
uniform vec4 SegmentFrom[MAX_SEGMENTS]; // xyz: a tube stretch's start from the camera; w: its radius
uniform vec4 SegmentTo[MAX_SEGMENTS];   // xyz: its end; w: its strength (speed or warp factor), negative for Krasnikov's

uniform float LensTime;             // seconds, for the walls' shimmer

// Wormholes seen through (LensCaptures): each near mouth, its throat and what's round both mouths.
#define MAX_VIEWS 2
#define THROAT_TABLE 128
const float REACH = 32.0;           // how far out (throats) ThroatTable runs (LensCaptures.REACH)
uniform int ViewCount;
uniform vec4 Views[MAX_VIEWS];      // xyz: the near mouth's centre from the camera; w: its throat's radius b0
uniform vec4 ViewThroats[MAX_VIEWS]; // x: its tunnel's length; y: its mouth's radius
uniform float ThroatTable[2 * THROAT_TABLE]; // light's whole sweep (far off to far off) at x = h/b0: through
                                             // (x = 1 - (1 - t)^3), then back (x = 1 + (REACH - 1) t^3); an Ellis
                                             // throat, no tunnel (LensCaptures.table)
uniform sampler2D ViewNear0;        // what's round each near mouth, and round its twin: six faces, 3 by 2
uniform sampler2D ViewFar0;
uniform sampler2D ViewNear1;
uniform sampler2D ViewFar1;
uniform sampler2D ViewNearDepth0;   // and how far it is there (each face's depth, laid out the same)
uniform sampler2D ViewFarDepth0;
uniform sampler2D ViewNearDepth1;
uniform sampler2D ViewFarDepth1;
uniform int HoleViewCount;          // 1 if there's what's round the nearest hole (LensCaptures.holeView)
uniform vec4 HoleViewAt;            // xyz: where it's seen from (its centre, or above it out of the ground), from the camera
uniform sampler2D HoleView;
uniform sampler2D HoleViewDepth;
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
uniform vec2 CaptureRange;          // the faces' near and far planes (LensCaptures.CAPTURE_NEAR, CAPTURE_FAR)
uniform float CaptureFace;          // a face's side, texels (LensCaptures.faceSize)

in vec2 texCoord;
out vec4 fragColor;

const float PI = 3.14159265358979;
const float SKY_DEPTH = 0.99999;
const float SLIGHT = 0.004;         // light turned less than this (radians) is read from the frame as it's going now
const float ON_COURSE = 0.3;        // light turned less than this (radians) still meets what the frame shows about as far
                                    // along: bent no further past it (its nearest a source beyond it is under it)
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


// How much light passing a hole of mass [m] at [b] (critical [bc]) is bent toward it (radians): weakly 4M/b (and the
// second order), and near the edge the strong-deflection limit −ln(b/bc − 1) − 0.40; the larger.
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

float holeBending(float b, float bc, float m) {
    // Schwarzschild's bend, exactly (HoleBendTable), at the impact parameter shifted by how far this side's shadow edge
    // is from Schwarzschild's, b - (bc - 3 sqrt(3) M): so it runs up without limit at this side's own edge (Kerr's,
    // nearer on the side turning toward the light, further on the other), and far out it's 4M/b. Smooth all the way.
    float edge = 5.19615242 * m;
    float u = clamp(edge / max(b - (bc - edge), 1e-6), 0.0, 0.9999);
    float i = u * float(BEND_TABLE);
    int k = int(min(floor(i), float(BEND_TABLE - 2)));
    float rest = mix(HoleBendTable[k], HoleBendTable[k + 1], i - float(k));
    return rest - log(1.0 - u);
}

// The shadow's edge of hole [h] (M) at angle [phi] (radians from +alpha toward +beta), between its bins.
float shadowEdge(int h, float phi) {
    float x = phi / (2.0 * PI) * float(SHADOW_BINS) - 0.5;
    int k0 = int(floor(x));
    float f = x - float(k0);
    int a = (k0 % SHADOW_BINS + SHADOW_BINS) % SHADOW_BINS;
    int b = (a + 1) % SHADOW_BINS;
    return mix(HoleShadow[h * SHADOW_BINS + a], HoleShadow[h * SHADOW_BINS + b], f);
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

// The scheme's gradient at [heat] (1 hottest, 0 coolest).
vec3 gradient(float heat) {
    float x = clamp(1.0 - heat, 0.0, 1.0) * 7.0;
    int k = int(min(floor(x), 6.0));
    return mix(DiskGradient[k].rgb, DiskGradient[k + 1].rgb, x - float(k));
}

// Hole [h]'s disk's temperature (of its hottest) at [r] (blocks), between its samples (log-spaced).
float diskTemperature(int h, float r) {
    vec4 disk = Disks[h];
    float x = log(r / disk.y) / log(disk.z / disk.y) * float(DISK_SAMPLES) - 0.5;
    x = clamp(x, 0.0, float(DISK_SAMPLES - 1));
    int k = int(floor(x));
    int k1 = min(k + 1, DISK_SAMPLES - 1);
    return mix(DiskProfile[h * DISK_SAMPLES + k], DiskProfile[h * DISK_SAMPLES + k1], x - float(k));
}

// Where a line from [from] along [dir] (from the camera) meets hole [h]'s disk, within [reach] along it: its light
// (rgb) and cover (a), seen along [dir]; a = 0 if it doesn't.
vec4 diskHit(int h, vec3 from, vec3 dir, float reach) {
    vec4 disk = Disks[h];
    if (disk.x <= 0.0 || abs(dir.y) < 1e-6) return vec4(0.0);
    vec3 centre = Holes[h].xyz;
    float t = (centre.y - from.y) / dir.y;
    if (t <= 0.0 || t > reach) return vec4(0.0);
    vec3 rel = from + dir * t - centre;
    float r = length(rel.xz);
    if (r < disk.y || r > disk.z) return vec4(0.0);
    float m = Holes[h].w;
    // The gas's orbit: Keplerian speed (of c) round the hole, counter-clockwise seen from above for +1.
    float rm = r / m;
    float speed = clamp(sqrt(1.0 / max(rm - 2.0, 1e-3)), 0.0, 0.95);
    vec3 along = disk.w * normalize(cross(vec3(0.0, 1.0, 0.0), vec3(rel.x, 0.0, rel.z)));
    // (The light comes back along −dir: toward the camera.)
    float toward = dot(along, -dir);
    float shift = sqrt(max(1.0 - 3.0 / rm, 0.05)) * sqrt(1.0 - speed * speed) / (1.0 - speed * toward);
    float heat = diskTemperature(h, r);
    // The gas's turbulence, turning with it.
    float angle = atan(rel.z, rel.x) - disk.w * sqrt(m / (r * r * r)) * DiskTime;
    float swirl = 0.65 + 0.55 * valueNoise(vec2(log(r) * 9.0, angle * 6.0 / PI)) + 0.2 * valueNoise(vec2(log(r) * 23.0, angle * 15.0 / PI));
    float brightness = disk.x * swirl;
    vec3 light;
    if (DiskScheme == 1) {
        // The film look: by heat alone, a little brighter coming toward you.
        light = gradient(heat) * heat * heat * 1.6 * brightness * (1.0 + 0.35 * speed * toward);
    } else if (DiskScheme == 2) {
        light = gradient(clamp(heat * shift, 0.0, 1.0)) * pow(heat, 2.5) * pow(shift, 4.0) * 4.0 * brightness;
    } else {
        // Blackbody light at its temperature (the inner edge's ~6500 K at Eddington: white to orange to red outward),
        // shifted, and beamed (g⁴); its brightness falling off more gently than T⁴, to be seen.
        float kelvin = 6500.0 * pow(disk.x, 0.25) * heat * shift;
        light = blackbody(kelvin) * pow(heat, 2.5) * pow(shift, 4.0) * 4.0 * brightness;
    }
    // (Its outer edge fades out; its inner edge, the ISCO, is sharp.)
    float x = (r - disk.y) / (disk.z - disk.y);
    float cover = 1.0 - smoothstep(0.75, 1.0, x);
    return vec4(light, cover);
}

// How much light passing a wormhole mouth of throat [a] at [b] (> a) is bent toward it (radians): an Ellis wormhole's,
// (π/2)((1 − a²/b²)^-½ − 1): π a² / 4b² far out, without limit at the throat; held under 3π/4 (light wound round it
// again and again would draw ring after ring there).
float mouthBending(float b, float a) {
    float q = a / b;
    return min(0.5 * PI * (inversesqrt(max(1.0 - q * q, 1e-6)) - 1.0), 0.75 * PI);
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

// Light's whole sweep round a throat (radians, far off to far off) at x = h/b0, through a tunnel [tunnel] throats long:
// the table's (the flares'), and through, the tunnel's own, (T/b0) x / sqrt(1 - x^2); past the table, Ellis's weak
// field, pi + pi / (4x^2). Passing light's bent by it less pi.
float throatSweep(float x, float tunnel) {
    float t;
    int base;
    if (x < 1.0) {
        t = 1.0 - pow(max(1.0 - x, 0.0), 1.0 / 3.0);
        base = 0;
    } else {
        if (x >= REACH) return PI + PI / (4.0 * x * x);
        t = pow(clamp((x - 1.0) / (REACH - 1.0), 0.0, 1.0), 1.0 / 3.0);
        base = THROAT_TABLE;
    }
    float i = t * float(THROAT_TABLE - 1);
    int k = int(min(floor(i), float(THROAT_TABLE - 2)));
    float sweep = mix(ThroatTable[base + k], ThroatTable[base + k + 1], i - float(k));
    if (x < 1.0) sweep += tunnel * x / sqrt(max(1.0 - x * x, 1e-6));
    return sweep;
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

// How far from a capture's centre its surface is along [dir] (blocks), or -1: nothing there (sky).
float atlasDistance(sampler2D depthAtlas, vec3 dir) {
    float along;
    vec2 uv = atlasCoord(normalize(dir), along);
    float d = texture(depthAtlas, uv).r;
    if (d >= 0.99999) return -1.0;
    float n = CaptureRange.x;
    float f = CaptureRange.y;
    float z = 2.0 * n * f / (f + n - (d * 2.0 - 1.0) * (f - n));
    return z / max(along, 1e-3);
}

// What a ray from [origin] (from a capture's centre) along [dir] meets: walked onto its captured surface (the point
// along it whose distance from the centre is the surface's that way, a few times over), so what's near shifts as the
// ray's start does; what's far (or sky) is seen along [dir] as from the centre. [hit]: where it meets it (from the
// centre), or [dir] with [sky] true.
vec3 atlasTrace(sampler2D atlas, sampler2D depthAtlas, vec3 origin, vec3 dir, out vec3 hit, out bool sky) {
    float od = dot(origin, dir);
    float oo = dot(origin, origin);
    float along;
    hit = dir;
    sky = true;
    float t = atlasDistance(depthAtlas, dir);
    if (t < 0.0) return texture(atlas, atlasCoord(dir, along)).rgb;
    vec3 towards = origin + dir * t;
    sky = false;
    for (int i = 0; i < 4; i++) {
        float r = atlasDistance(depthAtlas, towards);
        if (r < 0.0) { sky = true; break; }
        t = max(-od + sqrt(max(od * od - oo + r * r, 0.0)), 0.0);
        towards = origin + dir * t;
    }
    if (sky) {
        hit = dir;
        return texture(atlas, atlasCoord(dir, along)).rgb;
    }
    hit = towards;
    return texture(atlas, atlasCoord(normalize(towards), along)).rgb;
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
    for (int i = 0; i < 24; i++) {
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
            // (Gone past by more than a step's worth: it went behind something nearer, not onto it.)
            if (-gap > 2.0 * step + 0.5) return vec3(0.0);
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
    for (int i = 0; i < 8; i++) {
        float mid = 0.5 * (lo + hi);
        if (frameGap(origin + dir * mid, eye, at) > 0.0) lo = mid; else hi = mid;
    }
    frameGap(origin + dir * hi, eye, at);
    return vec3(at, 1.0);
}

// What light turned back by the mouth at [centre] (from the camera) meets, from [origin] (from the centre) along
// [dir]: the frame itself where it lands on what the frame shows (current and sharp, and seamless at the rim, where
// light's barely turned; Immersive Portals leaves a mouth the lens draws out of the frame, so it holds what's behind
// it), else the capture's.
vec3 nearLook(int k, vec3 centre, vec3 origin, vec3 dir) {
    vec3 hit;
    bool sky;
    vec3 captured;
    if (k == 0) captured = atlasTrace(ViewNear0, ViewNearDepth0, origin, dir, hit, sky);
    else captured = atlasTrace(ViewNear1, ViewNearDepth1, origin, dir, hit, sky);
    // (Starting where the capture has it, or a little way out.)
    float start = 4.0;
    if (!sky) start = max(length(hit - origin), 0.5);
    vec3 at = frameTrace(centre + origin, dir, start);
    if (at.z < 0.5) return captured;
    float edge = min(min(at.x, 1.0 - at.x), min(at.y, 1.0 - at.y));
    return mix(captured, texture(DiffuseSampler0, at.xy).rgb, smoothstep(0.0, 0.03, edge));
}

// What bent light from [from] (from the camera) along [ray] meets: the frame where it lands on what the frame shows,
// else what's round the source that bent it most nearby (the capture nearest [from]: a hole's, or a mouth's own
// side), else [instead] (the pixel as it was: nothing better known).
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
    vec3 captured = instead;
    float start = 8.0;
    if (which >= 0) {
        vec3 hit;
        bool sky;
        vec3 origin = from - centre;
        if (which == MAX_VIEWS) captured = atlasTrace(HoleView, HoleViewDepth, origin, ray, hit, sky);
        else if (which == 0) captured = atlasTrace(ViewNear0, ViewNearDepth0, origin, ray, hit, sky);
        else captured = atlasTrace(ViewNear1, ViewNearDepth1, origin, ray, hit, sky);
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
    if (k == 0) return atlasTrace(ViewFar0, ViewFarDepth0, origin, dir, hit, sky);
    return atlasTrace(ViewFar1, ViewFarDepth1, origin, dir, hit, sky);
}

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

// The angle a pixel spans (radians).
float pixelAngle() {
    return 2.0 / VeilCamera.ProjMat[1][1] / float(textureSize(DiffuseSampler0, 0).y);
}

void main() {
    vec4 original = texture(DiffuseSampler0, texCoord);
    // (Bent by less than this, light is taken as straight: the pixel as it was.)
    float least = 0.25 * pixelAngle();
    vec3 dir = rayAt(texCoord);
    float sceneAt = sceneDistance(texCoord, dir);
    // (In a throat, there's nothing but the throat: what's not drawn in it is light from round its mouths.)
    if (InThroat == 1 && sceneAt > 1e29) {
        fragColor = vec4(throatLook(dir), 1.0);
        return;
    }
    vec3 ray = dir;
    vec3 eye = eyeOffset();
    vec3 from = eye;
    bool bent = false;
    // (How far it's been turned in all (radians): while that's slight, what the pixel shows in front is still on its
    // path and hides a source past it, however many it's passed. A cut-off at the first turn, however slight, left a
    // seam where one source's bending fades out over another's.)
    float turned = 0.0;
    bool captured = false;
    float nearest = 1e30;
    vec4 disk = vec4(0.0);

    for (int h = 0; h < HoleCount; h++) {
        vec3 centre = Holes[h].xyz;
        float m = Holes[h].w;
        vec3 toHole = centre - from;
        float t0 = dot(toHole, ray);
        // (How far it goes before what the frame shows: past it, it's bent no more.)
        float tEnd = 1e6;
        if (turned < ON_COURSE && sceneAt < 1e29) tEnd = sceneAt - length(from - eye);
        if (tEnd <= 0.0) continue;
        vec3 near = from + ray * t0;
        vec3 off = near - centre;
        float b = length(off);
        float phi = atan(dot(off, HoleBeta[h].xyz), dot(off, HoleAlpha[h].xyz));
        if (phi < 0.0) phi += 2.0 * PI;
        float bc = shadowEdge(h, phi) * m;
        // (Whether it gets as far as the hole, nothing drawn nearer: then it can fall in, and pass its disk.)
        bool reaches = t0 > 0.0 && tEnd > t0 - 2.0 * m;
        if (reaches) {
            // The disk's near side, on the line before it passes the hole.
            vec4 front = diskHit(h, from, ray, t0);
            if (front.a > 0.0) {
                disk = front;
                if (front.a >= 0.999) { captured = false; break; }
            }
            if (b <= bc) {
                captured = true;
                nearest = min(nearest, length(centre));
                break;
            }
        } else if (b <= bc) continue;
        float bend = holeBending(b, bc, m) * clamp(massShare(-t0, tEnd - t0, b), 0.0, 1.0);
        vec3 inward = -off / b;
        vec3 after = normalize(cos(bend) * ray + sin(bend) * inward);
        // The disk's far side, on the line after it's bent (seen over the top and under the bottom).
        if (reaches && disk.a < 0.999) {
            vec4 back = diskHit(h, near, after, 1e30);
            if (back.a > 0.0) disk = vec4(mix(back.rgb, disk.rgb, disk.a), back.a + disk.a * (1.0 - back.a));
        }
        from = from + ray * clamp(t0 + pivotAlong(-t0, tEnd - t0, b), 0.0, tEnd);
        ray = after;
        bent = bent || bend > least;
        turned += bend;
        nearest = min(nearest, length(centre));
    }

    if (!captured) {
        for (int k = 0; k < MassCount; k++) {
            vec3 centre = Masses[k].xyz;
            float m = Masses[k].w;
            float t0 = dot(centre - from, ray);
            float tEnd = 1e6;
            if (turned < ON_COURSE && sceneAt < 1e29) tEnd = sceneAt - length(from - eye);
            if (tEnd <= 0.0) continue;
            vec3 off = from + ray * t0 - centre;
            float b = length(off);
            float soft = MassSoftening[k];
            // Weak bending 4M/b (softened inside the body), toward a positive mass, away from a negative one; the
            // share of it picked up on the way.
            float bend = 4.0 * m * b / (b * b + soft * soft) * clamp(massShare(-t0, tEnd - t0, max(b, soft)), 0.0, 1.0);
            if (abs(bend) < least) continue;
            vec3 inward = vec3(0.0);
            if (b > 1e-6) inward = -off / b;
            from = from + ray * clamp(t0 + pivotAlong(-t0, tEnd - t0, max(b, soft)), 0.0, tEnd);
            ray = normalize(cos(bend) * ray + sin(bend) * inward);
            bent = true;
            turned += abs(bend);
            nearest = min(nearest, length(centre));
        }
    }

    // Wormholes seen through: light that meets a mouth's sphere goes down its throat (physics-core Throat): through
    // (h < b0) to what's round the twin, out of its far side the way it was going; or back out of this mouth, swept
    // round, to what's round here (its Einstein ring where h ~ b0, light winding round the throat).
    bool viewed = false;
    vec3 viewColour = vec3(0.0);
    // Light passing a mouth is bent at its nearest by the throat's flare, toward it (its sweep less pi): fading out as
    // (b0/h)^2, and at the sphere, just what light going in is turned by there, so there's no edge. Taken in the
    // order it meets them along its way (each mouth once), until it goes into one.
    int entered = -1;
    float enteredAt = 1e30;
    int passed = 0;
    if (!captured) {
        for (int step = 0; step <= MAX_VIEWS; step++) {
            int next = -1;
            float nextAt = 1e30;
            bool enters = false;
            for (int k = 0; k < ViewCount; k++) {
                if ((passed & (1 << k)) != 0) continue;
                vec3 rel = from - Views[k].xyz;
                float mouth = ViewThroats[k].y;
                // (From inside the mouth: Immersive Portals' view.)
                if (dot(rel, rel) < mouth * mouth) continue;
                float t0 = -dot(rel, ray);
                float h = length(rel + ray * t0);
                float at = t0;
                bool into = h < mouth;
                if (into) {
                    if (t0 <= 0.0) continue;
                    at = t0 - sqrt(mouth * mouth - h * h);
                } else {
                    // (Its nearest behind: still passed, by what's left of its bend.)
                    at = max(t0, 0.0);
                    if (throatSweep(h / Views[k].w, 0.0) - PI < least) continue;
                }
                if (at >= nextAt) continue;
                if (into && turned < STRAIGHT && sceneAt < length(from - eye) + at) continue;
                next = k;
                nextAt = at;
                enters = into;
            }
            if (next < 0) break;
            if (enters) {
                entered = next;
                enteredAt = nextAt;
                break;
            }
            vec3 centre = Views[next].xyz;
            passed |= 1 << next;
            float t0 = dot(centre - from, ray);
            vec3 closest = from + ray * t0 - centre;
            float h = length(closest);
            float tEnd = 1e6;
            if (turned < ON_COURSE && sceneAt < 1e29) tEnd = sceneAt - length(from - eye);
            if (tEnd <= 0.0) continue;
            // (Bent toward its centre, square to the way it's going, by the share of it picked up on the way.)
            float bend = (throatSweep(h / Views[next].w, 0.0) - PI) * clamp(flareShare(-t0, tEnd - t0, h), 0.0, 1.0);
            from = from + ray * clamp(t0 + pivotAlong(-t0, tEnd - t0, h), 0.0, tEnd);
            ray = normalize(cos(bend) * ray - sin(bend) * closest / h);
            bent = true;
            turned += bend;
            nearest = min(nearest, length(centre) - ViewThroats[next].y);
        }
    }
    if (entered >= 0) {
        for (int k = entered; k == entered; k++) {
            vec3 centre = Views[k].xyz;
            float b0 = Views[k].w;
            float mouth = ViewThroats[k].y;
            vec3 rel = from - centre;
            float tIn = enteredAt;
            vec3 onSphere = rel + ray * tIn;
            vec3 w = onSphere / mouth;
            float h = length(cross(onSphere, ray));
            float x = h / b0;
            vec3 tang = ray - w * dot(ray, w);
            float tl = length(tang);
            if (tl > 1e-6) tang /= tl;
            else {
                vec3 across = vec3(1.0, 0.0, 0.0);
                if (abs(w.y) < 0.9) across = vec3(0.0, 1.0, 0.0);
                tang = normalize(cross(w, across));
            }
            // (Its whole sweep, less the straight lines' outside the sphere, asin(h/R) each way: so straight lines in
            // and out of the sphere, swept round its centre between, are light's paths far off.)
            float sweep = throatSweep(x, ViewThroats[k].x / b0) - 2.0 * asin(clamp(h / mouth, 0.0, 1.0));
            vec3 we = cos(sweep) * w + sin(sweep) * tang;
            vec3 te = -sin(sweep) * w + cos(sweep) * tang;
            float sb = clamp(h / mouth, 0.0, 1.0);
            vec3 outward = sqrt(1.0 - sb * sb) * we + sb * te;
            // (Out from where it leaves the mouth's sphere. Through: out of the twin's opposite side, so its world is
            // this one's turned through its centre.)
            if (x < 1.0) viewColour = viewFar(k, -mouth * we, -outward);
            else viewColour = nearLook(k, centre, mouth * we, outward);
            viewed = true;
            break;
        }
    }

    // Wormhole mouths not seen through (no capture: beyond the nearest few): light bent round the throat; through it,
    // Immersive Portals' far side, left as drawn.
    bool throughThroat = false;
    if (!captured && !viewed) {
        for (int k = 0; k < MouthCount; k++) {
            vec3 centre = Mouths[k].xyz;
            // (Its pass radius: where Immersive Portals carries light through, SpherePortalShape.passRadius.)
            float a = Mouths[k].w * 1.05;
            float t0 = dot(centre - from, ray);
            if (t0 <= 0.0) continue;
            if (turned < STRAIGHT && sceneAt < length(from - eye) + t0 - a) continue;
            vec3 near = from + ray * t0;
            vec3 off = near - centre;
            float b = length(off);
            if (b <= a) {
                throughThroat = !bent;
                break;
            }
            float bend = mouthBending(b, a);
            if (bend < least) continue;
            ray = normalize(cos(bend) * ray - sin(bend) * off / b);
            from = near;
            bent = true;
            turned += bend;
            nearest = min(nearest, length(centre) - a);
        }
    }

    // Warp bubbles: the wall glowing edge-on (blue ahead, red behind), what's through it bent a little outward.
    vec3 glow = vec3(0.0);
    if (!captured) {
        for (int i = 0; i < BubbleCount; i++) {
            vec3 centre = Bubbles[i].xyz;
            vec3 a0 = BubbleAxes[3 * i].xyz;
            vec3 a1 = BubbleAxes[3 * i + 1].xyz;
            vec3 a2 = BubbleAxes[3 * i + 2].xyz;
            // In the unit sphere's frame: the line from unitFrom along unitRay.
            vec3 rel = from - centre;
            vec3 unitFrom = vec3(dot(rel, a0), dot(rel, a1), dot(rel, a2));
            vec3 unitRay = vec3(dot(ray, a0), dot(ray, a1), dot(ray, a2));
            float qa = dot(unitRay, unitRay);
            float qb = dot(unitFrom, unitRay);
            // How near the line passes its middle (0) to grazing its wall (1), or past it.
            float tMiddle = -qb / qa;
            if (tMiddle <= 0.0) continue;
            vec3 nearest3 = unitFrom + unitRay * tMiddle;
            float q = length(nearest3);
            if (q >= HALO) continue;
            float disc = qb * qb - qa * (dot(unitFrom, unitFrom) - 1.0);
            float root = sqrt(max(disc, 0.0));
            float t1 = (-qb - root) / qa;
            float t2 = (-qb + root) / qa;
            // (Where it meets the wall, along the line (blocks: the line's unit); grazing past it, the nearest point.)
            float tWall = tMiddle;
            if (disc > 0.0) {
                tWall = t2;
                if (t1 > 0.0) tWall = t1;
            }
            if (turned < STRAIGHT && sceneAt < length(from - eye) + tWall) continue;
            float speed = 1.0 - exp(-abs(Bubbles[i].w));
            vec3 wall = unitFrom + unitRay * tWall;
            vec3 way = normalize(vec3(dot(BubbleDirections[i].xyz, a0), dot(BubbleDirections[i].xyz, a1), dot(BubbleDirections[i].xyz, a2)));
            float ahead = dot(normalize(wall), way);
            vec3 tint = mix(vec3(1.0, 0.35, 0.15), vec3(0.3, 0.6, 1.0), 0.5 + 0.5 * ahead);
            float shimmer = 0.7 + 0.3 * valueNoise(vec2(atan(wall.y, wall.x) * 5.0, wall.z * 5.0 + LensTime * 1.5));
            glow += tint * wallGlow(q) * shimmer * (0.12 + 0.4 * speed);
            float bend = 0.06 * speed * q * sqrt(max(1.0 - q * q, 0.0));
            if (q < 1.0 && bend > least) {
                vec3 near = from + ray * dot(centre - from, ray);
                vec3 off = near - centre;
                float b = length(off);
                if (b > 1e-6) {
                    ray = normalize(cos(bend) * ray + sin(bend) * off / b);
                    from = near;
                    bent = true;
                    turned += bend;
                    nearest = min(nearest, max(tWall, 0.0));
                }
            }
        }
    }

    // Tubes: each stretch a capsule; the strongest edge-on glow along the walls (warp cyan, Krasnikov violet), what's
    // through bent a little outward from the spine.
    if (!captured) {
        float bestRim = 0.0;
        vec3 bestTint = vec3(0.0);
        vec3 bestOut = vec3(0.0);
        vec3 bestNear = vec3(0.0);
        float bestBend = 0.0;
        float bestT = 0.0;
        for (int k = 0; k < SegmentCount; k++) {
            vec3 p0 = SegmentFrom[k].xyz;
            vec3 v = SegmentTo[k].xyz - p0;
            float radius = SegmentFrom[k].w;
            float vv = max(dot(v, v), 1e-9);
            vec3 w0 = from - p0;
            // The line's and the spine's nearest points: on the line at sc (ahead), on the spine at tc (within it).
            float rv = dot(ray, v);
            float den = vv - rv * rv;
            float tc = 0.0;
            if (den > 1e-9) tc = (dot(v, w0) - rv * dot(ray, w0)) / den;
            tc = clamp(tc, 0.0, 1.0);
            float sc = max(dot(p0 + v * tc - from, ray), 0.0);
            tc = clamp(dot(from + ray * sc - p0, v) / vv, 0.0, 1.0);
            vec3 onLine = from + ray * sc;
            vec3 onSpine = p0 + v * tc;
            float gap = length(onLine - onSpine);
            if (gap >= HALO * radius) continue;
            if (turned < STRAIGHT && sceneAt < length(from - eye) + sc - radius) continue;
            float q = gap / radius;
            float rim = wallGlow(q);
            if (rim <= bestRim) continue;
            float strength = 1.0 - exp(-0.5 * abs(SegmentTo[k].w));
            bestRim = rim;
            bestTint = vec3(0.35, 0.85, 1.0);
            if (SegmentTo[k].w < 0.0) bestTint = vec3(0.7, 0.45, 1.0);
            bestTint *= 0.12 + 0.4 * strength;
            bestOut = vec3(0.0);
            if (gap > 1e-6) bestOut = (onLine - onSpine) / gap;
            bestNear = onLine;
            bestBend = 0.015 * strength * q * sqrt(max(1.0 - q * q, 0.0)) * step(q, 1.0);
            bestT = sc;
        }
        if (bestRim > 0.0) {
            float shimmer = 0.75 + 0.25 * valueNoise(vec2(bestT * 0.5, LensTime * 2.0));
            glow += bestTint * bestRim * shimmer;
            if (bestBend > least) {
                ray = normalize(cos(bestBend) * ray + sin(bestBend) * bestOut);
                from = bestNear;
                bent = true;
                turned += bestBend;
                nearest = min(nearest, bestT);
            }
        }
    }

    vec3 colour;
    if (captured) colour = vec3(0.0);
    else if (viewed) colour = viewColour;
    else if (throughThroat) colour = original.rgb;
    else if (bent) colour = bentLook(from, ray, original.rgb, sceneAt, turned);
    else colour = original.rgb;
    colour += glow;
    // The disk over it, glowing gas: its light tone-mapped (it can be far brighter than the frame), and as opaque as it
    // is bright (its faint, cool outskirts see-through, not a dull sheet).
    vec3 diskLight = vec3(1.0) - exp(-disk.rgb);
    float glowing = smoothstep(0.02, 0.45, max(diskLight.r, max(diskLight.g, diskLight.b)));
    colour = mix(colour, diskLight, clamp(disk.a * glowing, 0.0, 1.0));
    fragColor = vec4(colour, 1.0);
}
