#version 150

// The sky's dome, round the camera.

in vec3 Position;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out vec3 way;

void main() {
	way = Position;
	gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
}
