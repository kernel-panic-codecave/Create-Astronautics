// A galaxy looked through (GalaxyVolume): its stars' glow, dimmed and reddened by its dust, and its gas lit where stars
// are born. Lengths in its radii, its disk in the x-z plane. (No `?:` in longer expressions: Veil drops their brackets.)

uniform sampler2D Sampler0; // GalaxyVolume.of: old light, young light, gas, births
uniform sampler2D Sampler1; // GalaxyVolume.grain: billows, sheets, fine sheets, bend

const float WIDE = 256.0;
const float DEEP = 64.0;
const float ACROSS = 8.0;
const float REACH = 1.3;
const float UP = 0.6;
const float CROWDED = 1.25;
const float GRAIN = 64.0;

// How it's looked at: its dust how many times as thick, clear of it how far from the eye, how bright, how much darker the dark.
uniform vec4 GalaxyLook;

// How thick its dust is, and how much more of blue is lost in it than of red.
const float DUST = 2.6;
const vec3 REDDENS = vec3(0.75, 1.0, 1.32);

// The most looks taken along a line.
const int STEPS = 340;

const vec3 OLD = vec3(1.0, 0.80, 0.56);
const vec3 YOUNG = vec3(0.52, 0.72, 1.0);

vec4 volumeSlice(vec2 at, float k) {
	vec2 tile = vec2(mod(k, ACROSS), floor(k / ACROSS));
	return textureLod(Sampler0, (tile * WIDE + at) / (WIDE * ACROSS), 0.0);
}

vec4 volume(vec3 p) {
	vec2 u = sign(p.xz) * pow(abs(p.xz) / REACH, vec2(1.0 / CROWDED));
	float v = sign(p.y) * sqrt(abs(p.y) / UP);
	vec2 at = clamp((u * 0.5 + 0.5) * WIDE, 0.5, WIDE - 0.5);
	float k = clamp((v * 0.5 + 0.5) * DEEP - 0.5, 0.0, DEEP - 1.0);
	float under = min(floor(k), DEEP - 2.0);
	return mix(volumeSlice(at, under), volumeSlice(at, under + 1.0), k - under);
}

vec4 grainSlice(vec2 at, float k) {
	vec2 tile = vec2(mod(k, ACROSS), floor(k / ACROSS));
	return textureLod(Sampler1, (tile * (GRAIN + 2.0) + 1.0 + at) / ((GRAIN + 2.0) * ACROSS), 0.0);
}

vec4 grain(vec3 q) {
	q = fract(q) * GRAIN;
	float k = q.z - 0.5;
	float under = floor(k);
	return mix(grainSlice(q.xy, mod(under, GRAIN)), grainSlice(q.xy, mod(under + 1.0, GRAIN)), k - under);
}

// What's at p, seen to `fine` (radii): its light a radius, and in `thick` how much of each colour's lost a radius;
// its lit gas `glowing` as bright as it is.
vec3 medium(vec3 p, float fine, float glowing, out vec3 thick) {
	vec4 broad = grain(p.xzy * vec3(5.0, 5.0, 9.0));
	// (Its sheet is ragged: clouds stand out of it, more of them over the middle of a lane.)
	vec3 bent = p + vec3(broad.a - 0.5, (broad.r - 0.5) * 0.9, broad.b - 0.5) * vec3(0.02, 0.011, 0.02);
	vec4 here = volume(p);
	vec4 there = volume(bent);
	float gas = there.b;
	thick = vec3(0.0);
	vec3 light = (OLD * here.r + YOUNG * here.g * 0.5) * 0.42;
	if (gas < 0.002) return light;
	vec4 mid = grain(p.xzy * vec3(17.0, 17.0, 23.0) + broad.agr * 0.35);
	float seen = 1.0 - smoothstep(0.002, 0.012, fine);
	vec4 near = vec4(0.5, 0.35, 0.35, 0.5);
	if (seen > 0.0) near = mix(near, grain(p.xzy * vec3(71.0, 71.0, 83.0) + mid.agr * 0.3), seen);
	// (Clouds as they are: most of it in a little of the room, in ragged clumps and threads with clear lanes between.)
	float cloud = 3.0 * (broad.r - 0.5) + (3.4 * (mid.r - 0.5) + 2.4 * (mid.g - 0.35)) * (0.5 + 0.5 * seen) + 2.2 * (near.g - 0.35) + 1.6 * (near.r - 0.5);
	// (Seen whole from afar, evened out along the way.)
	float much = gas * exp(mix(1.1, 2.3, seen) * cloud - mix(0.4, 1.1, seen));
	thick = REDDENS * DUST * much;
	// (Lit only here and there in what's being born: knots of it, the size nebulae are.)
	float births = glowing * there.a * smoothstep(0.50, 0.68, 0.6 * mid.r + 0.4 * near.r + 0.12 * there.a);
	if (births > 0.004) {
		// (Hydrogen's red all through, green-blue where it's hottest, the dust by it lit blue: one more than the others from place to place.)
		float hot = smoothstep(0.35, 0.9, births) * smoothstep(0.75, 0.3, mid.g);
		vec3 glow = mix(vec3(1.0, 0.13, 0.20), vec3(0.25, 0.75, 0.80), 0.6 * hot);
		glow = mix(glow, vec3(0.24, 0.40, 1.0), 0.75 * smoothstep(0.56, 0.72, broad.a));
		float threads = 0.35 + 1.5 * mid.g * mid.g + 1.6 * near.g * near.g + 0.8 * near.b * near.b;
		light += glow * sqrt(births) * threads * min(gas * exp(0.8 * cloud), 6.0) * 16.0;
	}
	return light;
}

// The light from `from` along `way` (one long), `jitter` 0 to 1 of a step in; its dust `dusty` times as thick, but none by the
// eye out to `clear` (as the Sun lies in a bubble of its own).
vec3 galaxy(vec3 from, vec3 way, float dusty, float clear, float jitter, out vec3 through) {
	through = vec3(1.0);
	vec3 inverse = 1.0 / mix(way, vec3(1e-6), lessThan(abs(way), vec3(1e-6)));
	vec3 box = vec3(REACH, UP, REACH) * 0.99;
	vec3 a = (-box - from) * inverse;
	vec3 b = (box - from) * inverse;
	vec3 low = min(a, b);
	vec3 high = max(a, b);
	float t = max(max(low.x, low.y), max(low.z, 0.0));
	float end = min(min(high.x, high.y), high.z);
	vec3 light = vec3(0.0);
	for (int i = 0; i < STEPS; i++) {
		if (t >= end) break;
		// (Closer together near by, and in its thin plane.)
		float height = abs(from.y + way.y * t);
		float stride = min(0.018 * (t + 0.02), 0.3 * (height + 0.006) / max(abs(way.y), 1e-4));
		stride = min(stride, end - t + 1e-5);
		vec3 at = from + way * (t + stride * jitter);
		vec3 thick;
		// (Its lit gas too is clear of the eye: round about it'd be a haze over all the sky, too thin to see in truth.)
		vec3 lit = medium(at, max(stride, 0.006 * t), smoothstep(0.5 * clear, 2.5 * clear + 1e-4, t), thick);
		// (No edge to be seen: it thins out before it.)
		float rim = 1.0 - smoothstep(0.85, 1.25, length(at.xz));
		lit *= rim;
		thick *= rim * dusty * smoothstep(0.2 * clear, clear + 1e-4, t + stride * jitter);
		vec3 passed = exp(-thick * stride);
		// (Its light and its dust mixed evenly through the step.)
		light += through * lit * stride * (0.5 + 0.5 * passed);
		through *= passed;
		if (through.r < 0.004) break;
		t += stride;
	}
	return light;
}

// Light as it's put on the screen: the dark darker (the band stands out from the faint stars all round), and what's brightest
// keeping its colour.
vec3 shown(vec3 light) {
	light *= GalaxyLook.z;
	light *= pow(dot(light, vec3(0.3, 0.6, 0.1)) + 1e-5, GalaxyLook.w);
	float most = max(light.r, max(light.g, light.b));
	vec3 kept = light * (1.0 - exp(-most)) / max(most, 1e-5);
	return pow(mix(kept, 1.0 - exp(-light), 0.25), vec3(1.0 / 2.2));
}
