// The stylized lens's frame (stylized_lens.fsh, drawn aside) back into the main one.

uniform sampler2D DiffuseSampler0;

in vec2 texCoord;
out vec4 fragColor;

void main() {
    fragColor = texture(DiffuseSampler0, texCoord);
}
