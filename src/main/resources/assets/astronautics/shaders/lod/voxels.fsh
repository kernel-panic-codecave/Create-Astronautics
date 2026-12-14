#version 150

// The voxel LOD's colour: its quad's, hazed toward the sky with distance (as the far terrain's).

uniform vec4 HazeColor;
uniform float HazeStart;
uniform float HazeEnd;

flat in vec4 colour;
in float vertexDistance;

out vec4 fragColor;

void main() {
	float haze = smoothstep(HazeStart, HazeEnd, vertexDistance);
	fragColor = vec4(mix(colour.rgb, HazeColor.rgb, haze), 1.0);
}
