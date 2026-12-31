#version 150

// What a dead star's thrown off (Novas, physics-core Deaths): looked through, in its own reach (1 its edge), its middle at 0. Laid over what's behind it.

uniform sampler2D Sampler0; // GalaxyVolume.grain: billows, sheets, fine sheets, bend

// The camera, and how many looks are taken through it.
uniform vec4 NovaFrom;
// 0 a blast's, 1 shed; how young it still looks (1 new, 0 old); how bright; its own number, 0 to 1.
uniform vec4 NovaHow;
// How much of each colour comes through the galaxy's dust; how much of a fireball it still is (1 just out, 0 long after).
uniform vec4 NovaSeen;

// (No choice, a ? b : c, inside a longer sum anywhere here: Veil writes shaders out again without the brackets round it.)

in vec3 way;

out vec4 fragColor;

const float GRAIN = 64.0;
const float ACROSS = 8.0;

vec4 grainSlice(vec2 at, float k) {
	vec2 tile = vec2(mod(k, ACROSS), floor(k / ACROSS));
	return textureLod(Sampler0, (tile * (GRAIN + 2.0) + 1.0 + at) / ((GRAIN + 2.0) * ACROSS), 0.0);
}

vec4 grain(vec3 q) {
	q = fract(q) * GRAIN;
	float k = q.z - 0.5;
	float under = floor(k);
	return mix(grainSlice(q.xy, mod(under, GRAIN)), grainSlice(q.xy, mod(under + 1.0, GRAIN)), k - under);
}

float hash(vec2 p) {
	vec3 q = fract(vec3(p.xyx) * 0.1031);
	q += dot(q, q.yzx + 33.33);
	return fract((q.x + q.y) * q.z);
}

// A soft wall about 0, this thick.
float wall(float off, float thick) {
	float a = off / thick;
	return exp(-a * a);
}

// A blast's at p: its light, and how thick it is.
vec3 blast(vec3 p, float r, vec3 own, out float thick) {
	thick = 0.0;
	float young = NovaHow.y;
	vec3 n = p / max(r, 1.0e-3);
	vec4 lie = grain(n * 0.16 + own);
	// (Its front bulges where there was less in its way.)
	float edge = 0.92 + 0.16 * (lie.r - 0.5) + 0.10 * (lie.a - 0.5);
	if (r > edge + 0.12) return vec3(0.0);
	vec4 bent = grain(p * 0.23 + own.zxy);
	vec4 a = grain(p * 0.42 + own + (bent.arg - 0.5) * 0.30);
	vec4 b = grain(p * 1.31 + own.yzx + (a.agr - 0.5) * 0.22);
	float threads = 0.62 * a.g + 0.50 * b.g;
	vec3 light = vec3(0.0);
	float hot = NovaSeen.w;
	if (hot > 0.01) {
		// (A fireball: lumps of glowing gas too thick to see far into, whiter the deeper.)
		float fill = smoothstep(edge, edge - 0.10, r);
		float lumps = 0.25 + 2.2 * a.r * a.r + 1.3 * threads * threads;
		vec3 hue = mix(vec3(1.0, 0.24, 0.05), vec3(1.0, 0.80, 0.58), smoothstep(0.95, 0.25, r));
		light += hot * fill * lumps * hue * 6.0;
		thick += hot * fill * (1.5 + 7.0 * threads);
	}
	if (young > 0.01) {
		// (Fingers of what it was made of, red with hydrogen and green with oxygen, and in them the blue of what its core still blows out.)
		float shell = smoothstep(0.22, 0.66, r) * smoothstep(edge, edge - 0.14, r);
		float fingers = pow(smoothstep(0.36, 0.86, threads), 1.6) * shell;
		float inside = smoothstep(0.85, 0.0, r);
		light += young * (vec3(1.0, 0.13, 0.05) * fingers * 3.4
			+ vec3(0.08, 0.80, 0.60) * fingers * smoothstep(0.66, 0.42, r) * 4.0
			+ vec3(0.95, 0.50, 0.15) * fingers * smoothstep(0.9, 0.3, abs(r - 0.68) * 3.0) * 0.8
			+ vec3(0.12, 0.30, 1.0) * inside * inside * (0.10 + 0.55 * a.r)
			+ vec3(0.35, 0.50, 1.0) * wall(r - edge + 0.03, 0.03) * 0.22);
		thick += young * fingers * 1.3;
	}
	if (young < 0.99) {
		// (Later only its front's left: thin torn sheets, seen where they're edge on, red and green side by side.)
		float at = r - edge + 0.03;
		float torn = 0.04 + smoothstep(0.47, 0.64, 0.65 * lie.r + 0.35 * bent.r);
		float sheets = wall(at, 0.030) * pow(smoothstep(0.34, 0.80, 0.55 * a.g + 0.6 * b.g), 1.7);
		float other = wall(at + 0.035, 0.028) * pow(smoothstep(0.38, 0.85, 0.5 * a.b + 0.65 * b.b), 1.7);
		light += (1.0 - young) * torn * (vec3(1.0, 0.11, 0.07) * sheets * 7.5 + vec3(0.05, 0.72, 0.74) * other * 7.0 + vec3(0.5, 0.45, 1.0) * wall(at - 0.02, 0.012) * 0.25);
		light += (1.0 - young) * vec3(0.09, 0.07, 0.20) * wall(r - 0.62, 0.22) * 0.06;
		thick += (1.0 - young) * wall(at, 0.03) * 0.15;
	}
	return light;
}

// What a lighter star's shed at p.
vec3 shed(vec3 p, float r, vec3 own, out float thick) {
	vec3 n = p / max(r, 1.0e-3);
	vec4 lie = grain(n * 0.20 + own);
	vec4 a = grain(p * 0.50 + own.yzx + (lie.agr - 0.5) * 0.2);
	vec4 b = grain(p * 1.6 + own.zxy);
	float at = 0.60 + 0.16 * (lie.r - 0.5);
	float ring = wall(r - at, 0.075);
	float rays = 0.45 + 1.2 * smoothstep(0.25, 0.65, grain(n * 0.35 + own.zyx).g);
	float mottled = 0.05 + 1.9 * a.r * a.r * a.r + 1.1 * b.g * b.g + 0.5 * a.g;
	thick = ring * 0.35;
	return vec3(0.03, 0.62, 0.55) * (ring * 1.0 + smoothstep(at, 0.0, r) * 0.10) * mottled
		+ vec3(1.0, 0.22, 0.07) * wall(r - at - 0.12, 0.07) * 0.8 * rays * (0.5 + 0.8 * a.g)
		+ vec3(0.75, 0.10, 0.07) * wall(r - 0.90, 0.10) * 0.17 * rays * (0.3 + a.r);
}

void main() {
	vec3 d = normalize(way);
	vec3 from = NovaFrom.xyz;
	float along = dot(from, d);
	float in2 = along * along - dot(from, from) + 1.2768 * 1.2768;
	if (in2 <= 0.0) discard;
	in2 = sqrt(in2);
	float end = in2 - along;
	if (end <= 0.0) discard;
	float t = max(0.0, -along - in2);
	float number = NovaHow.w * 97.0;
	vec3 own = fract(vec3(number * 0.731, number * 1.377, number * 2.113));
	// (Longer than it's wide, each its own way.)
	vec3 squash = vec3(0.86) + 0.28 * own;
	float stride = (end - t) / NovaFrom.w;
	t += stride * hash(gl_FragCoord.xy + number);
	vec3 light = vec3(0.0);
	float through = 1.0;
	for (float k = 0.0; k < NovaFrom.w; k += 1.0) {
		vec3 p = (from + d * t) / squash;
		float r = length(p);
		if (r < 1.12) {
			float thick;
			vec3 lit;
			if (NovaHow.x > 0.5) lit = shed(p, r, own, thick);
			else lit = blast(p, r, own, thick);
			light += through * lit * stride;
			through *= exp(-thick * stride * 1.3);
		}
		t += stride;
	}
	light *= NovaHow.z * NovaSeen.rgb;
	fragColor = vec4(pow(1.0 - exp(-1.15 * light), vec3(1.0 / 2.2)), (1.0 - through) * NovaSeen.g);
}
