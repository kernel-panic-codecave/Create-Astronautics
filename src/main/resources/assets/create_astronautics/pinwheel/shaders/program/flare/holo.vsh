// A cockpit's hologram panels (and lights): Flare's shells, uv 0..1 across a panel; a slow ripple sideways, as
// Boilerplate's holo displays have.
layout(location = 0) in vec3 Position;
layout(location = 2) in vec2 UV0;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec4 _Time;

out vec2 uv;

void main() {
    vec3 p = Position;
    float t = mod(_Time.y, 1000.0);
    p.x += 0.004 * sin(UV0.y * 24.0 + t * 6.0);
    gl_Position = ProjMat * ModelViewMat * vec4(p, 1.0);
    uv = UV0;
}
