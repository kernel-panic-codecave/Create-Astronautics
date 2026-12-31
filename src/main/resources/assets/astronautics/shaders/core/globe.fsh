#version 150

// A globe painted from its map, lit pixel by pixel: which way its ground's up is in a second picture, laid as its colours are
// (Sampler1: along the globe's own axes, Light the star's way along them too).

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
uniform vec4 ColorModulator;
uniform vec3 Light;
uniform vec3 LightSeen;
uniform vec3 Middle;
uniform float Ambient;

in vec2 texCoord0;
in vec4 vertexColor;
in vec3 place;

out vec4 fragColor;

void main() {
	vec4 colour = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;
	// (And how much it glows of itself, as lava does.)
	vec4 lie = texture(Sampler1, texCoord0);
	vec3 up = normalize(lie.xyz);
	// (However a slope leans, there's no light on it once the star's well down: the globe itself is in the way.)
	float day = smoothstep(-0.12, 0.03, dot(normalize(place - Middle), LightSeen));
	float lit = Ambient + (1.0 - Ambient) * max(0.0, dot(up, Light)) * day;
	fragColor = vec4(colour.rgb * max(lit, lie.a), colour.a);
}
