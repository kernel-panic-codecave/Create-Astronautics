#version 150

// The voxel LOD's colour (LodModels' atlas, Voxy's way): its texel in its block's face's picture, the tile it's in
// across a merged quad repeated, read at the mip its size on screen asks for (from the whole quad's place, so no seam
// where tiles meet); where the face doesn't reach (between a merged quad's tiles) or it's cut out (by its first mip),
// nothing; tinted (all of it, or only the texels marked); lit by the game's lightmap (block and sky light), its face's
// shade and its corners' (their occlusion, spread across it); hazed toward the sky with distance. A block not drawn yet: its map colour.
//
// Two programs of it (LodGpu): the opaque pass's, and (TRANSLUCENT defined) the translucent one's, which keeps its
// texel's alpha to be blended by. What a quad is (surface) is apart from how it's lit (lit), as Voxy's shader packs
// have it: with one (PACKED defined: PackFar), its opaque or translucent code takes lit's place.

uniform sampler2DArray Atlas;
uniform sampler2D Lightmap;
uniform sampler2D ChunkMask;
uniform int MaskSize;
uniform vec4 HazeColor;
uniform float HazeStart;
uniform float HazeEnd;
uniform vec4 Sun;
// The sky over the planet, as sky.fsh has it (SkySun.w 0: none, the haze HazeColor's).
uniform sampler2D SkyTable;
uniform vec4 SkySun;
uniform vec4 SkyTint;
uniform vec4 SkyRain;
// (The sections' grounds' lies, their normal maps: LodMesher.Mesh.lie, LIE by LIE places each.)
uniform samplerBuffer Lies;

flat in int faceWord;
flat in int flags;
flat in vec4 fallback;
flat in vec3 tint;
flat in ivec2 light;
flat in float shade;
flat in vec3 cell;
in vec2 tileUv;
in float occlusion;
in vec2 maskPlace;
in float vertexDistance;
in vec3 way;
in float sunlight;
in float beyond;
flat in int lie;
in vec2 lieAt;
in vec2 sunAlong;
flat in float steeper;

#ifdef PACKED
flat in int facing;
flat in int number;
// (1: the ground's drawn turned half round, its sides' ways with it.)
uniform int Turned;
// (What the game's drawn, and its projection's two numbers that tell how far off that is.)
uniform sampler2D GameDepth;
uniform vec2 GameFar;
#else
out vec4 fragColor;
#endif

const vec2 ATLAS = vec2(3072.0, 1024.0);
const int LIE = 33;

// What's at this fragment: its texel's colour, and what it's tinted [by] (nothing there: discarded).
vec4 surface(out vec3 by) {
	by = vec3(1.0);
	if ((flags & 1) == 0) return fallback;
	vec2 texel = fract(tileUv) * 16.0;
	ivec2 t = ivec2(texel);
	if (t.x < (faceWord & 15) || t.x > ((faceWord >> 4) & 15) || t.y < ((faceWord >> 8) & 15) || t.y > ((faceWord >> 12) & 15)) discard;
	vec3 at = vec3((cell.xy + clamp(texel, vec2(0.0), vec2(15.99))) / ATLAS, cell.z);
	vec4 colour = textureGrad(Atlas, at, dFdx(tileUv * 16.0) / ATLAS, dFdy(tileUv * 16.0) / ATLAS);
	vec4 first = textureLod(Atlas, at, 0.0);
	if (((faceWord >> 22) & 1) != 0 && first.a <= 0.1) discard;
#ifdef TRANSLUCENT
	if (colour.a <= 0.01) discard;
#endif
	int tintMode = (faceWord >> 24) & 3;
#ifdef TRANSLUCENT
	bool tinted = abs(first.r - first.g) < 0.02 && abs(first.g - first.b) < 0.02;
#else
	// (Those that are, marked by their alpha: LodModels.Picture.mark.)
	bool tinted = first.a > 0.75;
#endif
	if (tintMode == 2 || (tintMode == 1 && tinted)) by = tint;
	return colour;
}

#ifndef PACKED
// How steeply the ground rises here, east and south (blocks a block): its lie, smoothly from each place it's known to the next.
vec2 rise() {
	vec2 at = clamp(lieAt, vec2(0.0), vec2(float(LIE) - 1.001));
	ivec2 i = ivec2(at);
	vec2 f = at - vec2(i);
	int n = lie * LIE * LIE + i.y * LIE + i.x;
	return mix(mix(texelFetch(Lies, n).xy, texelFetch(Lies, n + 1).xy, f.x),
		mix(texelFetch(Lies, n + LIE).xy, texelFetch(Lies, n + LIE + 1).xy, f.x), f.y);
}

// How the star stands over the ground here (the cosine of how far off its straight up): as it lies, or level if that's not known.
float sunHeight() {
	if (lie < 0) return sunlight;
	vec2 by = rise() * steeper;
	float there = (sunlight - dot(by, sunAlong)) / sqrt(1.0 + dot(by, by));
	// (Its star under the horizon, the planet's own shadow's over it, whichever way it slopes.)
	return mix(sunlight, there, smoothstep(-0.06, 0.10, sunlight));
}

// How bright the game has a light (0 to 15), as its lightmap does.
float bright(int level) {
	float f = float(level) / 15.0;
	return f / (4.0 - 3.0 * f);
}

// What the far off fades into: the sky just over the horizon, that way (sky.fsh's sum), so there's no seam between them.
vec3 haze() {
	if (SkySun.w <= 0.0) return HazeColor.rgb;
	float turn = acos(clamp(dot(way.xz / max(length(way.xz), 1.0e-5), SkySun.xy), -1.0, 1.0)) / 3.14159265;
	vec4 air = texture(SkyTable, (vec2(turn, 0.04) * vec2(47.0, 63.0) + 0.5) / vec2(48.0, 64.0));
	vec3 colour = pow(1.0 - exp(-air.rgb * SkySun.w * SkyTint.rgb), vec3(1.0 / 2.2)) + vec3(0.010, 0.014, 0.030) * (1.0 - air.a);
	return mix(colour, SkyRain.rgb, SkyRain.a);
}

// [colour] lit by the game's lightmap and shaded, and hazed; from high up (Sun.w), by the star where it is, day and night
// each on its side of the planet, lamps showing at night, and no haze (the air's all under the camera).
vec3 lit(vec3 colour) {
	vec3 by = texelFetch(Lightmap, light, 0).rgb;
	if (Sun.w > 0.0) {
		float day = 0.04 + 0.96 * max(sunHeight(), 0.0);
		vec3 there = max(vec3((0.04 + 0.96 * bright(light.y)) * day), bright(light.x) * vec3(1.0, 0.86, 0.62));
		by = mix(by, there, Sun.w);
	}
	return mix(colour * by * shade * occlusion, haze(), smoothstep(HazeStart, HazeEnd, vertexDistance) * (1.0 - Sun.w));
}
#endif

void main() {
	// (Seen nearer the other way round the planet: left to what's drawn there.)
	if (beyond > 0.0) discard;
	// (Over a chunk the game's drawing itself: left to it; its water, where that's all it's drawing of it.)
#ifdef TRANSLUCENT
	const float its = 0.5;
#else
	const float its = 0.75;
#endif
	ivec2 chunk = ivec2(floor(maskPlace / 16.0));
	if (chunk.x >= 0 && chunk.y >= 0 && chunk.x < MaskSize && chunk.y < MaskSize && texelFetch(ChunkMask, chunk, 0).r > its) discard;
	vec3 by;
	vec4 colour = surface(by);
#ifdef PACKED
	colour.rgb *= occlusion;
#ifdef TRANSLUCENT
	// (Its depth's its own, not the game's: behind what that's drawn, left out.)
	float there = texelFetch(GameDepth, ivec2(gl_FragCoord.xy), 0).r;
	if (there < 1.0 && GameFar.y / (there * 2.0 - 1.0 + GameFar.x) < 1.0 / gl_FragCoord.w) discard;
#else
	colour.a = 1.0;
#endif
	int way6 = Turned == 1 && facing > 1 ? facing ^ 1 : facing;
	voxy_emitFragment(VoxyFragmentParameters(colour, fract(tileUv), tileUv, uint(way6), uint(max(number, 0)),
		(vec2(light) + 0.5) / 16.0, vec4(by, 1.0), uint(max(number, 0))));
#else
	colour.rgb *= by;
#ifdef TRANSLUCENT
	fragColor = vec4(lit(colour.rgb), colour.a);
#else
	fragColor = vec4(lit(colour.rgb), 1.0);
#endif
#endif
}
