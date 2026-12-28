#version 150

// A giant's air drawn at half the size (Giants), laid over the view.

uniform sampler2D Sampler0;
// The view: its corner and size (pixels).
uniform vec4 OverSize;

out vec4 fragColor;

void main() {
	fragColor = texture(Sampler0, (gl_FragCoord.xy - OverSize.xy) / OverSize.zw);
}
