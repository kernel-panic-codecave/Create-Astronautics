#version 150

// The sky from a ship near light's speed, or in a warp bubble (SwiftSky), out of the sky as it is for one at rest there (six faces, three a row).

uniform sampler2D Sampler0;

// How fast the ship goes (of light, the level's axes), and its gamma.
uniform vec4 Swift;
// A face's side (texels), and how far past a face's edge its picture goes.
uniform vec2 Faces;
// In a warp bubble: the camera from its middle, and how fast it's drawn as going (0: in none); the way it goes, and its flat inside's radius (of
// its unit sphere); its axes, each over its length squared, and its shortest (blocks).
uniform vec4 Bubble;
uniform vec4 BubbleWay;
uniform vec4 BubbleX;
uniform vec3 BubbleY;
uniform vec3 BubbleZ;

in vec3 way;

out vec4 fragColor;

// Light's constant over the wavelengths of red, green and blue and the Sun's heat: how far each is up its spectrum. All that's seen
// is starlight, or that sent back.
const vec3 HEAT = vec3(4.07, 4.51, 5.33);

vec3 look(vec3 dir) {
	vec3 a = abs(dir);
	vec2 on;
	float face;
	if (a.x >= a.y && a.x >= a.z) {
		on = vec2(dir.z * sign(dir.x), dir.y) / a.x;
		face = 0.0;
		if (dir.x < 0.0) face = 3.0;
	} else if (a.y >= a.z) {
		on = vec2(dir.x * sign(dir.y), dir.z) / a.y;
		face = 1.0;
		if (dir.y < 0.0) face = 4.0;
	} else {
		on = vec2(-dir.x * sign(dir.z), dir.y) / a.z;
		face = 2.0;
		if (dir.z < 0.0) face = 5.0;
	}
	float side = Faces.x;
	vec2 at = clamp((on / Faces.y * 0.5 + 0.5) * side, 0.5, side - 0.5);
	vec2 origin = vec2(mod(face, 3.0), floor(face / 3.0)) * side;
	return textureLod(Sampler0, (origin + at) / (side * vec2(3.0, 2.0)), 0.0).rgb;
}

// How far a hot thing's light so many times [higher] in frequency is brighter: that of one so much hotter, as a screen shows it.
vec3 brighter(float higher) {
	return pow((exp(HEAT) - 1.0) / (exp(min(HEAT / higher, vec3(60.0))) - 1.0), vec3(1.0 / 2.2));
}

// In its unit sphere.
vec3 unit(vec3 x) {
	return vec3(dot(x, BubbleX.xyz), dot(x, BubbleY), dot(x, BubbleZ));
}

// Light at [x] with momentum [p], followed back: the way it goes there, and how its momentum changes ([dp]). In the ship's frame a bubble's a still
// thing: flat inside, and past its wall space streaming back at V, so light's energy |p| - V (a . p) stays as it is.
vec3 flow(vec3 x, vec3 p, out vec3 dp) {
	vec3 u = unit(x);
	float s = max(length(u), 1.0e-6);
	vec3 grad = (BubbleX.xyz * u.x + BubbleY * u.y + BubbleZ * u.z) / s;
	float wall = 1.0 - BubbleWay.w;
	float t = clamp((s - BubbleWay.w) / wall, 0.0, 1.0);
	float v = Bubble.w * t * t * t * (t * (6.0 * t - 15.0) + 10.0);
	float rate = Bubble.w * 30.0 * t * t * (1.0 - t) * (1.0 - t) / wall;
	dp = -rate * dot(p, BubbleWay.xyz) * grad;
	return v * BubbleWay.xyz - normalize(p);
}

// What's seen along [seen] from in the bubble: out through its wall a step at a time, then on straight. Black where nothing outside gets in from.
vec3 throughWall(vec3 seen) {
	vec3 x = Bubble.xyz;
	vec3 u = unit(x);
	// (From a camera behind the ship, out of the flat inside: as from its edge.)
	float s = length(u);
	if (s > BubbleWay.w * 0.98) {
		x *= BubbleWay.w * 0.98 / s;
		u = unit(x);
	}
	vec3 e = unit(seen);
	float qa = dot(e, e);
	float qb = dot(u, e);
	float qc = dot(u, u) - BubbleWay.w * BubbleWay.w;
	x += seen * ((-qb + sqrt(max(qb * qb - qa * qc, 0.0))) / qa);
	vec3 p = -seen;
	float step1 = BubbleX.w * (1.0 - BubbleWay.w) / 14.0;
	for (int n = 0; n < 56; n++) {
		if (length(unit(x)) > 1.0001) break;
		vec3 dp1;
		vec3 dx1 = flow(x, p, dp1);
		float h = step1 * (1.0 + 3.0 * float(n) / 56.0) / max(length(dx1), 1.0e-4);
		vec3 dp2;
		vec3 dx2 = flow(x + 0.5 * h * dx1, p + 0.5 * h * dp1, dp2);
		x += h * dx2;
		p += h * dp2;
		if (dot(p, p) > 900.0) break;
	}
	float size = length(p);
	// (Bluer and brighter ahead, darker and redder behind, though not by all it would be: it'd blind.)
	float higher = clamp(pow(size, -0.45), 0.2, 1.7);
	return look(-p / size) * brighter(higher) * (1.0 - smoothstep(4.0, 20.0, size));
}

void main() {
	vec3 seen = normalize(way);
	if (Bubble.w > 0.0) {
		fragColor = vec4(min(throughWall(seen), vec3(1.0)), 1.0);
		return;
	}
	float gamma = Swift.w;
	float along = dot(seen, Swift.xyz);
	// How many times higher its light's frequency is than for one at rest.
	float higher = 1.0 / (gamma * (1.0 - along));
	// Where that light comes from for one at rest.
	vec3 from = higher * (seen + gamma * (gamma / (gamma + 1.0) * along - 1.0) * Swift.xyz);
	fragColor = vec4(min(look(from) * brighter(higher), vec3(1.0)), 1.0);
}
