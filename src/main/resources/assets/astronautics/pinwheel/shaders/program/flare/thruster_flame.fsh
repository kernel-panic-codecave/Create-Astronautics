// A thruster's flame: brightest at the nozzle's exit and face on (a glowing volume, not a skin), fading to its tip
// (FlameSpan: its length, blocks, unscaled), flickering, with shock diamonds (Diamonds, 0..1); as bright as its
// Throttle (0..1) times Brightness, in FlameColor. Additive: its colour is its light.
uniform vec3 FlameColor;
uniform float Throttle;
uniform float FlameSpan;
uniform float Diamonds;
uniform float Brightness;
uniform vec4 _Time;

in vec3 localPos;
in vec3 viewNormal;
in vec3 viewPos;

out vec4 fragColor;

void main() {
    float t = clamp(localPos.y / max(FlameSpan, 0.0001), 0.0, 1.0);
    float facing = abs(dot(normalize(viewNormal), normalize(-viewPos)));
    float body = pow(facing, 1.5) * pow(1.0 - t, 1.3);
    float around = atan(localPos.z, localPos.x);
    float time = mod(_Time.y, 1000.0);
    float flicker = 0.8 + 0.2 * sin(localPos.y * 14.0 - time * 55.0 + around * 3.0) * sin(time * 31.0 + around * 5.0);
    float bands = Diamonds * pow(0.5 + 0.5 * cos(t * 25.0), 6.0) * (1.0 - t);
    float light = Throttle * Brightness * (body * flicker + bands * 0.6);
    fragColor = vec4(FlameColor * light, 1.0);
}
