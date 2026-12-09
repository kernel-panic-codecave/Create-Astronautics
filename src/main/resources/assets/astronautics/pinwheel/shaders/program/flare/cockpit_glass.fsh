// A pod's canopy glass: faintly tinted (GlassColor), clearer face on, more seen at a slant (its edges), as dim as the
// light on it (Light, 0..1).
uniform vec3 GlassColor;
uniform float Light;

in vec3 viewNormal;
in vec3 viewPos;

out vec4 fragColor;

void main() {
    float slant = 1.0 - abs(dot(normalize(viewNormal), normalize(-viewPos)));
    float alpha = 0.1 + 0.45 * pow(slant, 3.0);
    fragColor = vec4(GlassColor * mix(0.25, 1.0, Light), alpha);
}
