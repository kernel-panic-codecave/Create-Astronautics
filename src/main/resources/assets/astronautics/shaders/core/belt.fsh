#version 150

// A belt of asteroids from far off or in it (BeltView): all its fields together, dust in its star's light, a very faint band. In the belt's
// outer edges, its star's middle at 0, its plane x-z.

// The camera, and the belt's inner edge.
uniform vec4 BeltFrom;
// Its colour, as bright as it ever gets.
uniform vec4 BeltColour;
// How thick it is, by how far out (BeltFields.density).
uniform vec4 BeltThick;

in vec3 way;

out vec4 fragColor;

const int STEPS = 40;

void main() {
	vec3 d = normalize(way);
	vec3 from = BeltFrom.xyz;
	float b = dot(d, from);
	float inside = b * b - dot(from, from) + 1.1;
	if (inside <= 0.0) discard;
	float enter = max(-b - sqrt(inside), 0.0);
	float leave = -b + sqrt(inside);
	// (The slab it's all in.)
	float slab = 3.0 * BeltThick.x;
	float steep = d.y < 0.0 ? min(d.y, -1.0e-5) : max(d.y, 1.0e-5);
	float p = (-slab - from.y) / steep;
	float q = (slab - from.y) / steep;
	enter = max(enter, min(p, q));
	leave = min(leave, max(p, q));
	if (leave <= enter) discard;
	float grain = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
	float width = (leave - enter) / float(STEPS);
	float inner = BeltFrom.w;
	float sum = 0.0;
	for (int i = 0; i < STEPS; i++) {
		vec3 at = from + d * (enter + (float(i) + grain) * width);
		float far = length(at.xz);
		float across = (far - inner) / (1.0 - inner);
		if (across > 0.0 && across < 1.0) {
			// (Thinning out to its edges: from the side it has no ends.)
			float edge = 4.0 * across * (1.0 - across);
			edge *= edge * 1.5;
			float high = at.y / (far * BeltThick.x);
			high *= high;
			sum += edge / (1.0 + high * high) * inner * inner / (far * far);
		}
	}
	sum *= width / (1.0 - inner);
	vec3 colour = BeltColour.rgb * (1.0 - exp(-1.3 * sum));
	fragColor = vec4(max(colour + (grain - 0.5) / 255.0, 0.0), 1.0);
}
