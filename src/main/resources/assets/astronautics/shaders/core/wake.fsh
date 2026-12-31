#version 150

// What a ship at warp leaves behind it (WarpWake): what little there is in space, caught up in its bubble's shockwave and shining blue, on a cone
// from the bubble back, the narrower the faster; some of it piled up on the bubble's front, thrown out ahead as it drops out of warp.
// In the bubble's radii, its middle at 0.

// The camera; how wide its cone opens (a radius out for each back).
uniform vec4 WakeFrom;
// The way it goes; how bright it is.
uniform vec4 WakeWay;
// How far what's in it has streamed back; how bright what's thrown out ahead is, and how far on (0 to 1).
uniform vec4 WakeLook;

// (No choice, a ? b : c, inside a longer sum anywhere here: Veil writes shaders out again without the brackets round it.)

in vec3 way;

out vec4 fragColor;

const float LONG = 70.0;
const int STEPS = 40;

float hash(vec2 p) {
	vec3 q = fract(vec3(p.xyx) * 0.1031);
	q += dot(q, q.yzx + 33.33);
	return fract((q.x + q.y) * q.z);
}

// Smooth, over [round] cells about and then again.
float noise(vec2 p, float round) {
	vec2 i = floor(p);
	vec2 f = p - i;
	f = f * f * (3.0 - 2.0 * f);
	float x0 = mod(i.x, round);
	float x1 = mod(i.x + 1.0, round);
	return mix(mix(hash(vec2(x0, i.y)), hash(vec2(x1, i.y)), f.x), mix(hash(vec2(x0, i.y + 1.0)), hash(vec2(x1, i.y + 1.0)), f.x), f.y);
}

void main() {
	vec3 d = normalize(way);
	vec3 w = WakeWay.xyz;
	vec3 side = vec3(1.0, 0.0, 0.0);
	if (abs(w.x) > 0.8) side = vec3(0.0, 1.0, 0.0);
	vec3 a = normalize(cross(w, side));
	vec3 b = cross(w, a);
	float grain = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
	vec3 light = vec3(0.0);
	if (WakeWay.w > 0.0) {
		float before = 0.0;
		for (int n = 0; n < STEPS; n++) {
			// (Finer near by.)
			float u = (float(n) + 0.5 + 0.8 * (grain - 0.5)) / float(STEPS);
			float s = LONG * u * u * u;
			float ds = LONG * 3.0 * u * u / float(STEPS);
			vec3 p = WakeFrom.xyz + d * s;
			float back = -dot(p, w);
			vec2 q = vec2(dot(p, a), dot(p, b));
			float out1 = length(q);
			float about = atan(q.y, q.x) / 6.2831853 + 0.5;
			if (back > 0.0) {
				float thick = 0.10 + 0.03 * back;
				float off = (out1 - 1.0 - back * WakeFrom.w) / thick;
				float on = exp(-off * off) + 0.05 * exp(-0.5 * out1 * out1);
				// (In streaks, drawn out along it.)
				float fine = noise(vec2(about * 96.0, (back + WakeLook.x) * 0.35), 96.0);
				float broad = noise(vec2(about * 14.0, (back + WakeLook.x) * 0.12), 14.0);
				float streaks = 0.15 + 2.4 * fine * fine * fine + 0.6 * broad;
				float fades = exp(-back / 18.0) * smoothstep(0.0, 0.8, back);
				light += mix(vec3(0.42, 0.72, 1.0), vec3(0.16, 0.30, 1.0), smoothstep(0.0, 25.0, back)) * on * streaks * fades * ds;
			} else {
				// (On its front, all but against the bubble.)
				float r = length(p);
				float off = (r - 1.0) / 0.06;
				float ahead = -back / max(r, 1.0e-4);
				light += vec3(0.35, 0.55, 1.0) * 0.5 * exp(-off * off) * ahead * ahead * ds;
			}
		}
		light *= WakeWay.w;
	}
	// (Thrown out ahead: a flash the way it was going, opening as it goes.)
	if (WakeLook.y > 0.0) {
		float turn = acos(clamp(dot(d, w), -1.0, 1.0));
		float wide = 0.06 + 0.7 * WakeLook.z;
		float ring = (turn - wide) / (0.02 + 0.12 * WakeLook.z);
		vec2 q = vec2(dot(d, a), dot(d, b));
		float rays = 0.4 + 1.2 * noise(vec2((atan(q.y, q.x) / 6.2831853 + 0.5) * 40.0, 3.0), 40.0);
		light += WakeLook.y * (vec3(0.75, 0.88, 1.0) * exp(-turn * turn / (0.02 + 0.05 * WakeLook.z)) + vec3(0.3, 0.55, 1.0) * rays * exp(-ring * ring));
	}
	vec3 seen = 1.0 - exp(-light);
	fragColor = vec4(max(seen + (grain - 0.5) / 255.0, 0.0), 1.0);
}
