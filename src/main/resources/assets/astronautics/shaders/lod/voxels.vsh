#version 150

// The voxel LOD's quads (LodGpu, LodMesher, LodModels): a quad its number's (gl_VertexID / 4, the draw's base vertex
// its run's first), pulled from the quad buffer; its section from its block's owner (each 128 quads one section's): its
// place in sections of its level, so the corner's place from the camera is whole numbers but for the camera's own
// fraction, and laid on the planet's sphere as the far terrain is (far_terrain.vsh). Its block's face (LodModels' table)
// shapes it: the face's bounds across it, how far it's set in; a face that isn't there not drawn. A voxel filled only so
// high (a column's top at its true height: its quad's height, 32nds) has its top face there, its side faces up to there
// (their pictures' tops at their tops, as a grass block's edge is); a fluid's surface as far under its voxel's top in
// blocks at every level, its sides up to there. Its texture place,
// tint (its biome's, if its block's tinted by biome), light and shade handed on to the fragment.

uniform usamplerBuffer Quads;
uniform isamplerBuffer Owners;
uniform isamplerBuffer Sections;
uniform samplerBuffer Colours;
uniform isamplerBuffer Models;
uniform samplerBuffer Lut;
uniform usamplerBuffer Shades;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform ivec3 CamBlock;
uniform vec3 CamFrac;
uniform float CameraHeight;
uniform float Radius;
uniform float Shade[6];
uniform ivec2 MaskOrigin;
// (1: leaves have gaps, as the game's setting has them.)
uniform int LeavesCut;
// (The star's way from the planet, along the map's east, up and south at the camera's place; and how much of the light's
// its own, falling on each place as the globe has it there, not the camera's level's lightmap: 1 from space.)
uniform vec4 Sun;

// (From this level up, a top's lit by its ground's lie, not its own corners' shading: LodMesher.SLOPED.)
const int SLOPED = 4;

// (The translucent pass draws the same quads twice, its depth first: at exactly the same places.)
invariant gl_Position;

flat out int faceWord;
flat out int flags;
flat out vec4 fallback;
flat out vec3 tint;
flat out ivec2 light;
flat out float shade;
flat out vec3 cell;
out vec2 tileUv;
out float occlusion;
out vec2 maskPlace;
out float vertexDistance;
out vec3 way;
out float sunlight;
out float beyond;
// (Which of the lies its ground's is, or none, -1; where in it this is, in voxels; how the Sun stands to its east and south;
// and how many times as steep as it is it's lit as.)
flat out int lie;
out vec2 lieAt;
out vec2 sunAlong;
flat out float steeper;

#ifdef PACKED
// (A shader pack's, PackFar: which way its face looks and the number the pack knows its block by; and packOffset, how far it
// has every frame shifted.)
uniform isamplerBuffer Numbers;
flat out int facing;
flat out int number;
// (How it's turned: a ship. Read by PackFar's way round what the pack has of it.)
flat out vec4 astronauticsTurned;
#endif

// (Ships: how each is turned, and where its blocks' axes' origin is from the camera; its star's way and the least light there is,
// under 0 where there's no star; and the lightmap's row they're lit by.)
uniform samplerBuffer Ships;
uniform vec4 ShipSun;
uniform int ShipSky;

vec3 turnedBy(vec4 by, vec3 v) {
	return v + 2.0 * cross(by.xyz, cross(by.xyz, v) + by.w * v);
}

void main() {
	int q = gl_VertexID >> 2;
	int corner = gl_VertexID & 3;
	uvec2 d = texelFetch(Quads, q).xy;
	int slot = texelFetch(Owners, q >> 7).x;
	ivec4 s = texelFetch(Sections, slot);
	int level = s.w & 255;
	// (A ship's, not the ground's: along its own axes.)
	bool ship = s.w < 0;
	int row = (s.w >> 8) & 0x7FFFFF;
	vec4 turned = ship ? texelFetch(Ships, row * 2) : vec4(0.0, 0.0, 0.0, 1.0);
	int face = int(d.x & 7u);
	int w = int((d.x >> 3) & 15u) + 1;
	int h = int((d.x >> 7) & 15u) + 1;
	ivec3 v = ivec3(int((d.x >> 21) & 31u), int((d.x >> 16) & 31u), int((d.x >> 11) & 31u));
	int block = int(d.x >> 26) | (int(d.y & 1023u) << 6);
	int biome = int((d.y >> 14) & 511u);
	int lightByte = int((d.y >> 23) & 255u);
	int side = face & 1;
	int axis = face >> 1;

	ivec4 m0 = texelFetch(Models, block * 4);
	ivec4 m1 = texelFetch(Models, block * 4 + 1);
	flags = m1.z;
	int word = face < 4 ? m0[face] : m1[face - 4];
	bool baked = (flags & 1) != 0;
	if (!baked) word = 0xF0F0;
	// (Leaves' gaps cut out near, where they've faces behind them.)
	faceWord = (flags & 32) != 0 && level == 0 && LeavesCut == 1 ? word | (1 << 22) : word;
	// (A face that isn't there: all its corners one point, nothing drawn.)
	if (baked && word == -1) { gl_Position = vec4(2.0, 2.0, 2.0, 1.0); return; }
	float minU = float(word & 15) / 16.0;
	float maxU = float(((word >> 4) & 15) + 1) / 16.0;
	float minV = float((word >> 8) & 15) / 16.0;
	float maxV = float(((word >> 12) & 15) + 1) / 16.0;
	int inset64 = (word >> 16) & 63;
	float inset = (inset64 == 63 ? 64.0 : float(inset64)) / 64.0;
	bool fluid = (flags & 16) != 0;
	// (How far under its voxel's top a fluid's surface is, in voxels.)
	float lowered = fluid ? float((m0[1] >> 16) & 63) / 64.0 / float(1 << level) : 0.0;

	uint extra = texelFetch(Shades, q).r;
	int fill = int((extra >> 26) & 31u);
	float filled = fill == 0 ? 1.0 : float(fill) / 32.0;
	// (Across a side face, its height: so high; across a top or bottom face, nothing cut.)
	float upTo = axis != 0 ? filled : 1.0;
	if (fluid && axis != 0 && (extra & 1u) != 0u) upTo = max(upTo - lowered, 0.0);
	// (Its corner across the face, from its first voxel's: 0 (0, 0), 1 (w, 0), 2 (w, h), 3 (0, h), shaped by its bounds.)
	float ua = (corner == 1 || corner == 2) ? float(w - 1) + maxU : minU;
	float vb = corner >= 2 ? float(h - 1) + min(maxV, upTo) : min(minV, upTo);
	float along = side == 1 ? 1.0 - inset : inset;
	if (axis == 0 && side == 1) along = fluid ? max(filled - lowered, 0.0) : min(along, filled);
	ivec3 origin = (s.xyz << (5 + level)) - CamBlock;
	// (A top half a pixel or so wider all round than it is: a merged quad's edge against several shorter ones' would let
	// specks of what's behind through. Not a side: one in deep water, dark, would show over the shore on it. Nor a
	// fluid's from near: blended, it'd show twice there. From high up the specks, the sea's dark floor, are the
	// worse: a tenth of a pixel, that hides most of them and shows twice at few.)
	vec3 p = vec3(v);
	float wider = face != 1 || (fluid && CameraHeight < 4096.0) ? 0.0 : (fluid ? 0.0001 : 0.0005) * (ship ? length(texelFetch(Ships, row * 2 + 1).xyz) / float(1 << level) : length(vec3(origin) / float(1 << level) + p));
	float pa = ua + ((corner == 1 || corner == 2) ? wider : -wider);
	float pb = vb + (corner >= 2 ? wider : -wider);
	if (axis == 0) { p.y += along; p.x += pa; p.z += pb; }
	else if (axis == 1) { p.z += along; p.x += pa; p.y += pb; }
	else { p.x += along; p.z += pa; p.y += pb; }
	// (A side face short of its voxel's top: its picture's top part, so its top edge is the picture's.)
	tileUv = vec2(ua, vb + (1.0 - upTo));
	// (Its corner's shading: 0 to 3 voxels hiding its light, each a fifth darker.)
	bool sloped = !ship && level >= SLOPED && face == 1 && !fluid;
	int occluders = fluid || sloped ? 0 : int((extra >> uint(corner * 2)) & 3u);
	occlusion = 1.0 - 0.2 * float(occluders);

	// (From the camera, in blocks: the section's corner's whole, its voxels', less the camera's fraction.)
	vec3 rel = vec3(origin) + p * float(1 << level) - CamFrac;
	// (Its place on the map from the chunk mask's corner, in blocks: which chunk it's over, for the fragment.)
	maskPlace = vec2(origin.xz - MaskOrigin) + p.xz * float(1 << level);
	// (A side right on a chunk's edge is over its own voxel's chunk, not the one it faces.)
	if (axis == 1) maskPlace.y += side == 1 ? -0.01 : 0.01;
	if (axis == 2) maskPlace.x += side == 1 ? -0.01 : 0.01;
	// (On the sphere: globe.glsl. A ship's on none; and not on one so big it's flat, the GPU's sines being too coarse for it.)
	vec3 off = vec3(0.0);
	vec3 at = vec3(0.0);
	beyond = -1.0;
	if (ship) at = turnedBy(turned, vec3(s.xyz << (5 + level)) + p * float(1 << level)) + texelFetch(Ships, row * 2 + 1).xyz;
	else {
		off = laid(rel.xz, Radius, beyond);
		at = (Radius + CameraHeight + rel.y) * off + vec3(0.0, rel.y, 0.0);
	}
	gl_Position = ProjMat * ModelViewMat * vec4(at, 1.0);
#ifdef PACKED
	gl_Position.xy += packOffset() * gl_Position.w;
	facing = face;
	astronauticsTurned = turned;
	number = texelFetch(Numbers, block).x;
#endif
	vertexDistance = length(at);
	way = at;
	vec3 up = off + vec3(0.0, 1.0, 0.0);
	sunlight = dot(up, Sun.xyz);
	// (Only where it's lit by its star, from high up: low down it's lit as the game's blocks are, whichever way it slopes.)
	lie = Sun.w > 0.0 && sloped && (extra & 1u) != 0u ? (s.w >> 8) - 1 : -1;
	lieAt = p.xz;
	sunAlong = vec2(0.0);
	steeper = 1.0;
	if (lie >= 0) {
		// (As many times steeper as it's lit as from this high up, whatever its level: from afar it would look flat. At its
		// most the painted globe's: Globes.STEEPER.)
		steeper = clamp(sqrt(CameraHeight / 5000.0), 1.0, 12.0);
		// (Which ways east and south are there, from places a little that way.)
		float apart = max(float(1 << level), 0.002 * Radius);
		float unused;
		vec3 east = normalize(laid(rel.xz + vec2(apart, 0.0), Radius, unused) - off);
		vec3 south = normalize(laid(rel.xz + vec2(0.0, apart), Radius, unused) - off);
		sunAlong = vec2(dot(east, Sun.xyz), dot(south, Sun.xyz));
	}

	int cellIndex = block % 2048;
	cell = vec3(float((cellIndex % 64) * 48 + axis * 16), float((cellIndex / 64) * 32 + side * 16), float(block / 2048));
	fallback = texelFetch(Colours, block);
	// (Tinted by biome: its blended tint, where the mesher blended it (as the game blends biomes' colours), else its own biome's.)
	if ((flags & 2) != 0) tint = ((extra >> 8) & 0x3FFFFu) != 0u ? vec3(float((extra >> 8) & 63u), float((extra >> 14) & 63u), float((extra >> 20) & 63u)) / 63.0
		: texelFetch(Lut, m1.w + biome).rgb;
	else if ((flags & 4) != 0) tint = vec3(float(m1.w & 255), float((m1.w >> 8) & 255), float((m1.w >> 16) & 255)) / 255.0;
	else tint = vec3(1.0);
	// (What gives off light as bright as it is, at the least.)
	light = ivec2(max(lightByte >> 4, (flags >> 8) & 15), lightByte & 15);
	// (A plant's as bright whichever way it looks: a top's.)
	shade = Shade[(flags & 64) != 0 ? 1 : face];
	if (ship) {
		light.y = ShipSky;
		vec3 n = vec3(0.0);
		n[axis == 0 ? 1 : (axis == 1 ? 2 : 0)] = side == 1 ? 1.0 : -1.0;
		n = turnedBy(turned, n);
		// (With no star, as the level's blocks are shaded, by the way each faces.)
		if (ShipSun.w >= 0.0) shade = max(dot(n, ShipSun.xyz), ShipSun.w);
		else shade = n.x * n.x * 0.6 + n.z * n.z * 0.8 + n.y * n.y * (n.y < 0.0 ? 0.5 : 1.0);
	}
}
