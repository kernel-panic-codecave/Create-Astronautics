#version 150

// The galaxy all round, from its picture (GalaxyGas: six faces, three a row), and its countless faint stars: points in it, more
// and brighter where it's bright, so dust hides them too.

uniform sampler2D Sampler0;

// How bright it's shown, a face's side (texels), and how far past a face's edge its picture goes.
uniform vec4 GalaxyShown;

in vec3 way;

out vec4 fragColor;

vec3 hash(vec3 p) {
	p = fract(p * vec3(0.1031, 0.1030, 0.0973));
	p += dot(p, p.yxz + 33.33);
	return fract((p.xxy + p.yxx) * p.zyx);
}

// How many cells of stars a face is across.
const float CELLS = 190.0;

void main() {
	vec3 a = abs(way);
	vec2 on;
	float face;
	if (a.x >= a.y && a.x >= a.z) {
		on = way.zy / a.x;
		face = 0.0;
		if (way.x < 0.0) face = 3.0;
	} else if (a.y >= a.z) {
		on = way.xz / a.y;
		face = 1.0;
		if (way.y < 0.0) face = 4.0;
	} else {
		on = way.xy / a.z;
		face = 2.0;
		if (way.z < 0.0) face = 5.0;
	}
	float side = GalaxyShown.y;
	vec2 at = clamp((on / GalaxyShown.z * 0.5 + 0.5) * side, 0.5, side - 0.5);
	vec2 origin = vec2(mod(face, 3.0), floor(face / 3.0)) * side;
	vec3 light = textureLod(Sampler0, (origin + at) / (side * vec2(3.0, 2.0)), 0.0).rgb;

	// (A point's a pixel wide at the least, and its light the same however wide.)
	vec2 cells = (on * 0.5 + 0.5) * CELLS;
	float pixel = length(fwidth(normalize(way))) * CELLS * 0.5;
	vec2 cell = floor(cells);
	float bright = dot(light, vec3(0.3, 0.6, 0.1));
	vec3 stars = vec3(0.0);
	for (int i = -1; i <= 1; i++) {
		for (int j = -1; j <= 1; j++) {
			vec2 c = cell + vec2(float(i), float(j));
			vec3 random = hash(vec3(c, face * 17.0 + 3.0));
			float apart = length(cells - c - 0.15 - 0.7 * random.xy);
			float wide = max(0.07, 0.6 * pixel);
			float much = pow(random.z, 6.0) * exp(-apart * apart / (wide * wide)) * min(1.0, 0.0049 / (wide * wide) * 3.0);
			vec3 tint = mix(vec3(1.0, 0.82, 0.62), vec3(0.75, 0.86, 1.0), fract(random.z * 91.7));
			stars += tint * much;
		}
	}
	light += stars * smoothstep(0.02, 0.45, bright) * 1.1;
	fragColor = vec4(light * GalaxyShown.x, 1.0);
}
