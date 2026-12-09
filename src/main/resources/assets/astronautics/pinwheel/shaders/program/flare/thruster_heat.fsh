// A hydrogen bell's heat glow over its solid bell (added: its colour is its light): as hot as it's run (Heat, 0..1),
// hottest at its throat and fading along it (NozzleSpan.xy: from, to, blocks); dull red to orange to yellow-white.
uniform float Heat;
uniform vec3 NozzleSpan;

in vec3 localPos;

out vec4 fragColor;

void main() {
    float span = max(NozzleSpan.y - NozzleSpan.x, 0.0001);
    float along = clamp((localPos.y - NozzleSpan.x) / span, 0.0, 1.0);
    float glow = Heat * (1.0 - 0.7 * along);
    vec3 color = vec3(1.0, 0.18 + 0.62 * glow, 0.04 + 0.5 * glow * glow) * glow * 1.2;
    fragColor = vec4(color, 1.0);
}
