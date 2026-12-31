#version 150

// The disk a newborn star's still growing out of (StarView), and what it throws out both ways along its axis. The disk's own size 1, its middle at 0, y its axis.

// The camera, and how far in the disk begins.
uniform vec4 StarFrom;
// The star's light (linear), and how far round it's turned.
uniform vec4 StarLight;

// (No choice, a ? b : c, inside a longer sum anywhere here: Veil writes shaders out again without the brackets round it.)

in vec3 way;

out vec4 fragColor;

float random(vec3 p) {
	p = fract(p * 0.1031);
	p += dot(p, p.zyx + 31.32);
	return fract((p.x + p.y) * p.z);
}

float noise(vec3 p) {
	vec3 i = floor(p);
	vec3 f = fract(p);
	f = f * f * (3.0 - 2.0 * f);
	return mix(mix(mix(random(i), random(i + vec3(1.0, 0.0, 0.0)), f.x), mix(random(i + vec3(0.0, 1.0, 0.0)), random(i + vec3(1.0, 1.0, 0.0)), f.x), f.y),
		mix(mix(random(i + vec3(0.0, 0.0, 1.0)), random(i + vec3(1.0, 0.0, 1.0)), f.x), mix(random(i + vec3(0.0, 1.0, 1.0)), random(i + vec3(1.0, 1.0, 1.0)), f.x), f.y), f.z);
}

float clouds(vec3 p) {
	return 0.5 * noise(p) + 0.25 * noise(p * 2.1 + 3.7) + 0.15 * noise(p * 4.3 + 8.1) + 0.1 * noise(p * 8.9 + 1.3);
}

void main() {
	vec3 d = normalize(way);
	vec3 from = StarFrom.xyz;
	vec3 light = vec3(0.0);
	float cover = 0.0;
	// Its jets: how near the axis the way comes, and where.
	float flat1 = dot(d.xz, d.xz);
	if (flat1 > 1.0e-6) {
		float s = -dot(from.xz, d.xz) / flat1;
		vec3 p = from + d * max(s, 0.0);
		float up = abs(p.y);
		float wide = 0.012 + 0.05 * up;
		float near1 = length(p.xz) / wide;
		float jet = exp(-near1 * near1) * exp(-2.2 * up) * smoothstep(0.02, 0.15, up) * (0.4 + 1.2 * clouds(vec3(p.xz * 30.0, p.y * 9.0)));
		light += vec3(0.30, 0.45, 1.0) * jet * step(0.0, s);
	}
	// (From within its height it's seen as a soft band, not a line.)
	float among = exp(-abs(from.y) / 0.05) * smoothstep(1.1, 0.8, length(from.xz));
	light += mix(vec3(1.0, 0.45, 0.16), StarLight.rgb, 0.4) * among * 0.30 * exp(-abs(d.y) / 0.07) * (0.5 + clouds(vec3(d.x * 6.0, d.y * 40.0, d.z * 6.0)));
	if (from.y * d.y < 0.0) {
		float s = -from.y / d.y;
		vec2 p = from.xz + d.xz * s;
		float r = length(p);
		if (r < 1.05 && r > StarFrom.w) {
			float turned = StarLight.w / (0.05 + r * sqrt(r));
			float c = cos(turned);
			float n = sin(turned);
			vec2 q = vec2(p.x * c - p.y * n, p.x * n + p.y * c);
			float a = (r - 0.52) / 0.035;
			float b = (r - 0.76) / 0.025;
			// (The gaps its half-made planets have swept.)
			float dust = smoothstep(1.03, 0.7, r) * smoothstep(StarFrom.w, 2.2 * StarFrom.w, r) * (1.0 - 0.75 * exp(-a * a)) * (1.0 - 0.6 * exp(-b * b));
			float grain = clouds(vec3(q * 7.0, r * 14.0));
			float deep = dust * (0.5 + grain) / (0.35 + abs(d.y));
			cover = 1.0 - exp(-2.2 * deep);
			vec3 warm = mix(vec3(1.0, 0.30, 0.07), vec3(1.0, 0.72, 0.38), smoothstep(0.6, 0.1, r)) * mix(vec3(1.0), StarLight.rgb, 0.4);
			light = light * (1.0 - cover * 0.6) + warm * cover * (0.35 + grain) * (0.16 + 0.10 / (r * r + 0.06));
		}
	}
	// The star's glare, over the hole in its middle: from afar it's too small to be seen itself.
	float beside = length(cross(from, d)) / StarFrom.w;
	float afar = smoothstep(8.0, 25.0, length(from) / StarFrom.w);
	light += (StarLight.rgb + 0.25) * afar * step(dot(from, d), 0.0) * (3.0 * exp(-beside * beside * 2.0) + 0.5 * exp(-beside));
	fragColor = vec4(pow(1.0 - exp(-1.15 * light), vec3(1.0 / 2.2)), cover * 0.95);
}
