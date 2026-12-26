// Where the ground's laid as a sphere is seen (put into voxels.vsh and traverse.comp by LodGpu; LodGpu.OnGlobe has the same
// sums): round the camera at the ground's own scale, as its surface has it, or where it really is on the globe, the ground
// a map of it (GuyouMap), or between the two.

// (Half the ground's width in blocks, 0 if it's no map of its globe; the camera's place on it, in those, east and south;
// and how much of the globe's own places are seen.)
uniform vec4 Globe;
// (The ground's east, up and south at the camera, on the globe: x out through the ground's middle, y east of it, z north.)
uniform mat3 GlobeAxes;

const float SQUASHED = 0.36;
const float EVEN = 0.85;
const float EASES = 0.7391304;
const float EASE = 2.2041667;
const float EIGHTH = 0.70710678;
const float SIDE = 1.8540747;

// The lemniscate sine and its slope.
vec2 sl(float y) {
	float turn = 1.1981402 * y;
	float s = sin(turn);
	float c = cos(turn);
	float s2 = 2.0 * s * c;
	float c2 = 1.0 - 2.0 * s * s;
	vec2 sum = vec2(0.0);
	float terms[5] = float[5](0.955005987, -0.0430494956, 0.00186048723, -8.039895523e-05, 3.474353881e-06);
	for (int n = 0; n < 5; n++) {
		sum += terms[n] * vec2(s, float(2 * n + 1) * c);
		float next = s * c2 + c * s2;
		c = c * c2 - s * s2;
		s = next;
	}
	return vec2(sum.x, sum.y * 1.1981402);
}

// The place on the globe (its way out) the ground at [at] (in half its widths, east and south) is, wherever past its edges.
vec3 onGlobe(vec2 at) {
	float u = at.x;
	float v = at.y;
	v -= 2.0 * floor((v + 0.5) / 2.0);
	if (v >= 0.5) { v = 1.0 - v; u = 1.0 - u; }
	u -= 2.0 * floor((u + 1.0) / 2.0);
	v = -v;
	float back = 1.0;
	if (abs(u) > 0.5) { u -= u > 0.0 ? 1.0 : -1.0; back = -1.0; }
	vec2 corner = vec2(u < 0.0 ? -0.5 : 0.5, v < 0.0 ? -0.5 : 0.5);
	vec2 off = vec2(u, v) - corner;
	float t = length(off) / SQUASHED;
	if (t < 1.0 && t > 0.0) off *= sqrt(EVEN * t + (t > EASES ? EASE * (t - EASES) * (t - EASES) : 0.0)) / t;
	vec2 square = corner + off;
	vec2 a = sl((square.x - square.y) * EIGHTH * SIDE);
	vec2 b = sl((square.x + square.y) * EIGHTH * SIDE);
	float under = 1.0 - a.x * a.x * b.x * b.x;
	float re = a.x * b.y / under;
	float im = b.x * a.y / under;
	vec2 disc = vec2(re + im, im - re) * EIGHTH;
	float r = dot(disc, disc);
	return vec3(back * (1.0 - r), back * 2.0 * disc.x, 2.0 * disc.y) / (1.0 + r);
}

// How far the way out to the ground [rel] (blocks east and south of the camera) is from the camera's own (east, up, south;
// both unit vectors); in [beyond], over 0 where that ground's nearer the camera seen the other way round the planet.
vec3 laid(vec2 rel, float radius, out float beyond) {
	float lambda = rel.x / radius;
	float phi = -rel.y / radius;
	float s1 = sin(0.5 * phi);
	float s2 = sin(0.5 * lambda);
	vec3 off = vec3(cos(phi) * sin(lambda), -(2.0 * s1 * s1 + cos(phi) * 2.0 * s2 * s2), -sin(phi));
	beyond = -1.0;
	if (Globe.x <= 0.0) return off;
	vec2 d = rel / Globe.x;
	vec2 at = Globe.yz + d;
	// (From the nearest of the camera's own places turned half round about the corners: by it, the same ground's seen twice
	// over at its own scale, so there it's only where it really is.)
	vec2 other = at + Globe.yz - 1.0;
	other -= 2.0 * floor(0.5 * other + 0.5);
	beyond = max(dot(d, d) - dot(other, other), max(abs(d.x), abs(d.y)) - 1.0);
	float much = max(Globe.w, smoothstep(0.6, 1.0, length(d) / max(length(other), 1.0e-6)));
	if (much <= 0.0) return off;
	vec3 there = (onGlobe(at) - onGlobe(Globe.yz)) * GlobeAxes;
	there.y = -0.5 * dot(there, there);
	vec3 to = mix(off, there, much);
	float e = 2.0 * to.y + dot(to, to);
	float root = sqrt(max(1.0 + e, 1.0e-6));
	return vec3(to.x, to.y, to.z) / root + vec3(0.0, -e / (root * (1.0 + root)), 0.0);
}
