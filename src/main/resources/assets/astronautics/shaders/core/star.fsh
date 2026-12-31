#version 150

// A star (StarView): its boiling face, darker toward its edge, and the glow round it. In its radii, its middle at 0, along its own axes.

// The camera, and how wide a pixel looks (radians).
uniform vec4 StarFrom;
// Its light (linear), where it's as warm as the most of it, and how strong its glow; where it's hottest, and how many cells across; where it's coolest, and how ragged its edge.
uniform vec4 StarLight;
uniform vec4 StarHot;
uniform vec4 StarCool;
// How far it's boiled; how bright its face; how far out its glow's drawn (its radii); how uneven its face.
uniform vec4 StarLook;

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
	f = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
	return mix(mix(mix(random(i), random(i + vec3(1.0, 0.0, 0.0)), f.x), mix(random(i + vec3(0.0, 1.0, 0.0)), random(i + vec3(1.0, 1.0, 0.0)), f.x), f.y),
		mix(mix(random(i + vec3(0.0, 0.0, 1.0)), random(i + vec3(1.0, 0.0, 1.0)), f.x), mix(random(i + vec3(0.0, 1.0, 1.0)), random(i + vec3(1.0, 1.0, 1.0)), f.x), f.y), f.z);
}

// Clouds of noise, [much] of the finest seen: each size drifts its own way as it boils.
float clouds(vec3 p, int sizes, float t) {
	float sum = 0.0;
	float part = 0.5;
	float all = 0.0;
	vec3 drift = vec3(0.31, 0.17, -0.23);
	for (int i = 0; i < sizes; i++) {
		sum += part * noise(p + drift * t);
		all += part;
		p = p * 2.03 + 17.1;
		drift = drift.yzx * -1.5;
		part *= 0.5;
	}
	return sum / all;
}

// Thin lanes between cells.
float lanes(vec3 p, float t) {
	float sum = 0.0;
	float part = 0.5;
	float all = 0.0;
	for (int i = 0; i < 3; i++) {
		float r = 1.0 - abs(2.0 * noise(p + vec3(0.2, -0.13, 0.17) * t) - 1.0);
		sum += part * r * r;
		all += part;
		p = p * 2.07 + 9.7;
		part *= 0.55;
	}
	return sum / all;
}

void main() {
	vec3 d = normalize(way);
	float along = -dot(StarFrom.xyz, d);
	if (along <= 0.0) discard;
	vec3 low = StarFrom.xyz + d * along;
	float r = length(low);
	float ragged = StarCool.w;
	float t = StarLook.x;
	float edge = 1.0 + ragged * (clouds(low / max(r, 1.0e-4) * 2.2, 4, t) - 0.5);
	float q = r / edge;
	float pixel = StarFrom.w * along;
	float soft = max(pixel, 0.004 + 0.12 * ragged);
	float cover = 1.0 - smoothstep(1.0 - soft, 1.0 + soft * 0.5, q);
	vec3 light = vec3(0.0);
	if (cover > 0.0) {
		float z = sqrt(max(0.0, 1.0 - min(q * q, 1.0)));
		vec3 n = low / edge - d * z;
		float cells = StarHot.w;
		// (Its cells too small to see: its face even.)
		float seen = clamp(1.4 - pixel * cells * 1.2, 0.0, 1.0);
		float k = 0.0;
		if (seen > 0.0) {
			vec3 p = n * cells;
			float cloud = clouds(p + 3.0 * clouds(p * 0.4, 3, t), 5, t);
			k = (cloud - 0.5) * StarLook.w - (lanes(p * 0.9 + 7.0, t) - 0.4) * 0.35;
			// (Never past ±0.65, and never flat: its darkest and brightest still have a shape.)
			k = k / (1.0 + abs(k) / 0.65) * seen;
		}
		vec3 warm = mix(StarLight.rgb, StarHot.rgb, clamp(k / 0.7, 0.0, 1.0));
		warm = mix(warm, StarCool.rgb, clamp(-k / 0.6, 0.0, 1.0));
		// (Toward its edge it's seen less deep, where it's cooler.)
		warm = mix(StarCool.rgb, warm, 0.6 + 0.4 * z);
		light = warm * (0.35 + 0.65 * z) * (1.0 + 1.2 * k) * StarLook.y;
	}
	float out1 = max(0.0, q - 1.0);
	float fade = 1.0 - smoothstep(0.6 * StarLook.z, StarLook.z, r);
	// (Within its glow it's all round you: gone by square to it, not cut off there.)
	fade *= smoothstep(0.0, 0.7, along / length(StarFrom.xyz));
	vec3 glow = StarLight.rgb * StarLight.w * (0.55 * exp(-5.0 * out1) + 0.09 / (1.0 + 6.0 * out1 * out1)) * fade;
	vec3 sum = light * cover + glow * (1.0 - cover);
	fragColor = vec4(pow(1.0 - exp(-1.15 * sum), vec3(1.0 / 2.2)), cover);
}
