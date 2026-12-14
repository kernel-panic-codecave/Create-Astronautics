#version 150

// A planet's far terrain's colour: its texture's (its biomes', EdgeScaler-smoothed) by its slope's light, hazed toward the
// sky with distance; nothing over the real chunks round the camera (Hole: their reach east-west and north-south).

uniform sampler2D Sampler0;
uniform vec4 ColorModulator;
uniform float Hole;
uniform vec4 HazeColor;
uniform float HazeStart;
uniform float HazeEnd;

in vec2 texCoord0;
in vec4 vertexColor;
in vec2 mapOffset;
in float vertexDistance;

out vec4 fragColor;

void main() {
	if (max(abs(mapOffset.x), abs(mapOffset.y)) < Hole) discard;
	vec4 colour = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;
	float haze = smoothstep(HazeStart, HazeEnd, vertexDistance);
	fragColor = vec4(mix(colour.rgb, HazeColor.rgb, haze), 1.0);
}
