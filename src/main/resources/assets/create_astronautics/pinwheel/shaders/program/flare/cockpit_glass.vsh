// A pod's canopy glass: Flare's shells, Flare's model view in ModelViewMat.
layout(location = 0) in vec3 Position;
layout(location = 4) in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out vec3 viewNormal;
out vec3 viewPos;

void main() {
    vec4 view = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * view;
    viewNormal = mat3(ModelViewMat) * Normal;
    viewPos = view.xyz;
}
