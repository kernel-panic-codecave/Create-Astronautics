#version 150

// Rocks round a wormhole's mouth (DebrisView), along their ring's own axes: lit by their star as ships' blocks are (SunnyShipsMixin).

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in vec3 Normal;

uniform sampler2D Sampler2;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 StarWay;
uniform vec3 StarLight;
uniform float Faint;
// How the ring's turned (a quaternion), and 1 where there's no star: lit by the level's own light there, by the way each face faces.
uniform vec4 Turned;
uniform float Plain;

out vec2 texCoord0;
out vec3 light;

void main() {
	gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
	texCoord0 = UV0;
	vec3 n = normalize(Normal);
	vec3 star = StarLight * max(dot(n, StarWay), 0.0) + vec3(Faint);
	vec3 facing = n + 2.0 * cross(Turned.xyz, cross(Turned.xyz, n) + Turned.w * n);
	float shade = facing.x * facing.x * 0.6 + facing.z * facing.z * 0.8 + facing.y * facing.y * mix(0.5, 1.0, step(0.0, facing.y));
	light = Color.rgb * mix(star, texelFetch(Sampler2, ivec2(0, 0), 0).rgb * shade, Plain);
}
