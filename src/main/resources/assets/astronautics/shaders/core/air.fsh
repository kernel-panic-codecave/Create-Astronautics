#version 150

// A planet's air seen from over it (SpaceAir): its rim, the haze over its ground, and its day's edge, softened. The same
// sum as Atmosphere.view's, along each pixel's way, in the planet's radii (its middle at 0): what its star's light
// scatters there toward the camera, and how much of what's behind comes through.

// How much of the star's light comes through to each height (down) from each angle (across): Atmosphere.passed.
uniform sampler2D Sampler0;
// The camera, and how much of it all's drawn (0 to 1).
uniform vec4 AirFrom;
// The star's way, and how bright it's taken.
uniform vec4 AirSun;
// How deep the air is to red, green and blue; how high it falls by e in.
uniform vec4 AirDepth;
// What its haze gives back of each, and how deep that is.
uniform vec4 AirHaze;
// How deep its ozone is to each; and whether only what's over the ground's drawn (from its own surface, whose sky has the rest).
uniform vec4 AirOzone;

in vec3 way;

out vec4 fragColor;

const float PI = 3.14159265;
const float HEIGHTS = 10.0;
// (How strongly its haze scatters each colour onward.)
uniform vec3 AirOnward;
const int STEPS = 14;
const vec2 SIZE = vec2(128.0, 48.0);

vec3 light = vec3(0.0);
vec3 lost = vec3(0.0);

vec3 passed(float h, float m) {
	float i = sqrt(clamp(h / HEIGHTS, 0.0, 1.0));
	float j = sign(m) * sqrt(abs(m)) * 0.5 + 0.5;
	return texture(Sampler0, (vec2(j, i) * (SIZE - 1.0) + 0.5) / SIZE).rgb;
}

// From [a] to [c] along [d] from the way's lowest place [low]; steps closest together at the end nearest it ([down]: the last).
void leg(vec3 low, vec3 d, float a, float c, bool down, float pa, vec3 pz) {
	float before = a;
	for (int n = 1; n <= STEPS; n++) {
		float f = float(n) / float(STEPS);
		float s = down ? a + (c - a) * (1.0 - (1.0 - f) * (1.0 - f)) : a + (c - a) * f * f;
		float at = 0.5 * (before + s);
		float len = (s - before) / AirDepth.w;
		before = s;
		vec3 p = low + d * at;
		float q = length(p);
		float h = max(q - 1.0, 0.0) / AirDepth.w;
		vec3 da = AirDepth.rgb * exp(-h) * len;
		float hz = exp(-h / 0.15) / 0.15 * len * AirHaze.w;
		vec3 oz = AirOzone.rgb * max(0.0, 1.0 - abs(h - 3.0) / 1.9) / 1.9 * len;
		float m = dot(p, AirSun.xyz) / q;
		vec3 gone = passed(h, m);
		vec3 extinct = da + hz * 1.11 + oz;
		float far = min(0.42 / max(m + 0.12, 0.03), 3.5);
		vec3 again = (da + hz * AirHaze.rgb) * 0.05 / (1.0 + exp(-35.0 * m)) * exp(-(AirDepth.rgb * exp(-0.9 * h) + AirOzone.rgb * 2.0) * far);
		light += exp(-lost - 0.5 * extinct) * (gone * (da * pa + hz * AirHaze.rgb * pz) + again);
		lost += extinct;
	}
}

void main() {
	vec3 d = normalize(way);
	float t = -dot(AirFrom.xyz, d);
	vec3 low = AirFrom.xyz + d * t;
	float near2 = dot(low, low);
	float top = 1.0 + HEIGHTS * AirDepth.w;
	if (near2 >= top * top) discard;
	float half2 = sqrt(top * top - near2);
	// (Along the way from its lowest place: the camera at -t.)
	float a = max(-half2, -t);
	if (half2 <= a) discard;
	bool ground = near2 < 1.0 && t > 0.0;
	if (!ground && AirOzone.w > 0.5) discard;
	float towards = dot(d, AirSun.xyz);
	float pa = 3.0 / (16.0 * PI) * (1.0 + towards * towards);
	vec3 g = AirOnward;
	vec3 pz = 3.0 / (8.0 * PI) * (1.0 - g * g) * (1.0 + towards * towards) / ((2.0 + g * g) * pow(1.0 + g * g - 2.0 * g * towards, vec3(1.5)));
	if (ground) leg(low, d, a, -sqrt(1.0 - near2), true, pa, pz);
	else {
		if (a < 0.0) leg(low, d, a, 0.0, true, pa, pz);
		leg(low, d, max(a, 0.0), half2, false, pa, pz);
	}
	float through = exp(-(lost.r + lost.g + lost.b) / 3.0);
	// (Laid over what's drawn in the screen's own steps, not in light: as much as it'd add to ground of a middling brightness.)
	vec3 under = vec3(ground ? 0.13 * through : 0.0);
	vec3 colour = pow(1.0 - exp(-light * AirSun.w) + under, vec3(1.0 / 2.2)) - pow(under, vec3(1.0 / 2.2));
	float grain = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715)))) - 0.5;
	fragColor = vec4(colour * AirFrom.w + grain / 255.0, mix(1.0, through, AirFrom.w));
}
