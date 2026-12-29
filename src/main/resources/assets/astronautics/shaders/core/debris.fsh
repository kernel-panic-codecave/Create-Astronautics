#version 150

uniform sampler2D Sampler0;

in vec2 texCoord0;
in vec3 light;

out vec4 fragColor;

void main() {
	fragColor = vec4(texture(Sampler0, texCoord0).rgb * light, 1.0);
}
