// A hydrogen bell's heat glow: its shell, Flare's model view in ModelViewMat.
layout(location = 0) in vec3 Position;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out vec3 localPos;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    localPos = Position;
}
