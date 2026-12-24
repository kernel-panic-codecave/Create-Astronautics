#version 150

// A planet's air over what's behind it (SurfaceSky): its light, from the table its Atmosphere made (steps round from
// towards the star by steps up from the horizon, closest together there), and how much comes through from behind.
// Drawn over it as its light added to that much of it. SurfaceSky.colour is the same sum, for the fog's.

uniform sampler2D Sampler0;
// The star's way across the level (x, z), the horizon's height (radians), and how bright it's all taken.
uniform vec4 SkySun;
// The biome's tint, and how much dimmer it is under the horizon (more from high up).
uniform vec4 SkyTint;
// The rain's grey, and how much of it.
uniform vec4 SkyRain;

in vec3 way;

out vec4 fragColor;

const float PI = 3.14159265;
const vec2 SIZE = vec2(48.0, 64.0);

void main() {
	vec3 d = normalize(way);
	float e = asin(clamp(d.y, -1.0, 1.0));
	float level = SkySun.z;
	float s = sqrt(clamp((e - level) / (PI / 2.0 - level), 0.0, 1.0));
	vec2 flat2 = d.xz / max(length(d.xz), 1.0e-5);
	float turn = acos(clamp(dot(flat2, SkySun.xy), -1.0, 1.0)) / PI;
	vec4 air = texture(Sampler0, (vec2(turn, s) * (SIZE - 1.0) + 0.5) / SIZE);
	vec3 colour = pow(1.0 - exp(-air.rgb * SkySun.w * SkyTint.rgb), vec3(1.0 / 2.2));
	float through = e < level ? 0.0 : air.a;
	// (Under the horizon, less air to the ground the steeper it's looked at: dim, till the ground's drawn.)
	colour *= 1.0 - 0.75 * SkyTint.w * (1.0 - exp(-max(level - e, 0.0) * 6.0));
	colour = mix(colour + vec3(0.010, 0.014, 0.030) * (1.0 - through), SkyRain.rgb, SkyRain.a);
	through *= 1.0 - SkyRain.a;
	// (A grain finer than a step of colour, so there are no bands.)
	float grain = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715)))) - 0.5;
	fragColor = vec4(colour + grain / 255.0, through);
}
