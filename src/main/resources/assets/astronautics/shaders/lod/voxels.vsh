#version 150

// The voxel LOD's quads (LodGpu, LodMesher): a quad its number's (gl_VertexID / 4, the draw's base vertex its run's
// first), pulled from the quad buffer; its section from its block's owner (each 128 quads one section's): its place in
// sections of its level, so the corner's place from the camera is whole numbers but for the camera's own fraction, and
// laid on the planet's sphere as the far terrain is (far_terrain.vsh).

uniform usamplerBuffer Quads;
uniform isamplerBuffer Owners;
uniform isamplerBuffer Sections;
uniform samplerBuffer Colours;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform ivec3 CamBlock;
uniform vec3 CamFrac;
uniform float CameraHeight;
uniform float Radius;

flat out vec4 colour;
out float vertexDistance;

// A face's light, by its way: up full, down half, north-south 0.8, east-west 0.6 (as blocks are).
const float SHADE[6] = float[6](0.5, 1.0, 0.8, 0.8, 0.6, 0.6);

void main() {
	int q = gl_VertexID >> 2;
	int corner = gl_VertexID & 3;
	uvec2 d = texelFetch(Quads, q).xy;
	int slot = texelFetch(Owners, q >> 7).x;
	ivec4 s = texelFetch(Sections, slot);
	int level = s.w;
	int face = int(d.x & 7u);
	int w = int((d.x >> 3) & 15u) + 1;
	int h = int((d.x >> 7) & 15u) + 1;
	ivec3 v = ivec3(int((d.x >> 21) & 31u), int((d.x >> 16) & 31u), int((d.x >> 11) & 31u));
	int block = int(d.x >> 26) | (int(d.y & 1023u) << 6);
	int light = int((d.y >> 23) & 255u);
	int side = face & 1;
	// (Corners round the face: 0 (0, 0), 1 (w, 0), 2 (w, h), 3 (0, h) across it.)
	int ca = (corner == 1 || corner == 2) ? w : 0;
	int cb = corner >= 2 ? h : 0;
	ivec3 p = v;
	if (face < 2) { p.y += side; p.x += ca; p.z += cb; }
	else if (face < 4) { p.z += side; p.x += ca; p.y += cb; }
	else { p.x += side; p.z += ca; p.y += cb; }
	// (From the camera, in blocks: the section's corner's whole, its voxels', less the camera's fraction.)
	ivec3 origin = (s.xyz << (5 + level)) - CamBlock;
	vec3 rel = vec3(origin) + vec3(p << level) - CamFrac;
	// (On the sphere: the camera's place its equator and meridian; as far_terrain.vsh.)
	float lambda = rel.x / Radius;
	float phi = -rel.z / Radius;
	float r = Radius + CameraHeight + rel.y;
	float s1 = sin(0.5 * phi);
	float s2 = sin(0.5 * lambda);
	float drop = r * (2.0 * s1 * s1 + cos(phi) * 2.0 * s2 * s2);
	vec3 at = vec3(r * cos(phi) * sin(lambda), rel.y - drop, -r * sin(phi));
	gl_Position = ProjMat * ModelViewMat * vec4(at, 1.0);
	vertexDistance = length(at);
	// (Lit as a block is: its face's shade, and the more of sky or block light it has, the brighter.)
	float lit = 0.35 + 0.65 * float(max(light >> 4, light & 15)) / 15.0;
	colour = vec4(texelFetch(Colours, block).rgb * SHADE[face] * lit, 1.0);
}
