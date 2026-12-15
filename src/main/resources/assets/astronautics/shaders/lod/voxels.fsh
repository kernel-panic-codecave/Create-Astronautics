#version 150

// The voxel LOD's colour (LodModels' atlas, Voxy's way): its texel in its block's face's picture, the tile it's in
// across a merged quad repeated, read at the mip its size on screen asks for (from the whole quad's place, so no seam
// where tiles meet); where the face doesn't reach (between a merged quad's tiles) or it's cut out (by its first mip),
// nothing; tinted (all of it, or only its grey texels); lit by the game's lightmap (block and sky light), its face's
// shade and its corners' (their occlusion, spread across it); hazed toward the sky with distance. A block not drawn yet: its map colour.

uniform sampler2DArray Atlas;
uniform sampler2D Lightmap;
uniform sampler2D ChunkMask;
uniform int MaskSize;
uniform vec4 HazeColor;
uniform float HazeStart;
uniform float HazeEnd;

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

out vec4 fragColor;

const vec2 ATLAS = vec2(3072.0, 1024.0);

void main() {
	// (Over a chunk the game's drawing itself: left to it.)
	ivec2 chunk = ivec2(floor(maskPlace / 16.0));
	if (chunk.x >= 0 && chunk.y >= 0 && chunk.x < MaskSize && chunk.y < MaskSize && texelFetch(ChunkMask, chunk, 0).r > 0.5) discard;
	vec4 colour;
	if ((flags & 1) == 0) colour = fallback;
	else {
		vec2 texel = fract(tileUv) * 16.0;
		ivec2 t = ivec2(texel);
		if (t.x < (faceWord & 15) || t.x > ((faceWord >> 4) & 15) || t.y < ((faceWord >> 8) & 15) || t.y > ((faceWord >> 12) & 15)) discard;
		vec3 at = vec3((cell.xy + clamp(texel, vec2(0.0), vec2(15.99))) / ATLAS, cell.z);
		colour = textureGrad(Atlas, at, dFdx(tileUv * 16.0) / ATLAS, dFdy(tileUv * 16.0) / ATLAS);
		vec4 first = textureLod(Atlas, at, 0.0);
		if (((faceWord >> 22) & 1) != 0 && first.a <= 0.1) discard;
		int tintMode = (faceWord >> 24) & 3;
		bool grey = abs(first.r - first.g) < 0.02 && abs(first.g - first.b) < 0.02;
		if (tintMode == 2 || (tintMode == 1 && grey)) colour.rgb *= tint;
	}
	vec3 lit = texelFetch(Lightmap, light, 0).rgb * shade * occlusion;
	float haze = smoothstep(HazeStart, HazeEnd, vertexDistance);
	fragColor = vec4(mix(colour.rgb * lit, HazeColor.rgb, haze), 1.0);
}
