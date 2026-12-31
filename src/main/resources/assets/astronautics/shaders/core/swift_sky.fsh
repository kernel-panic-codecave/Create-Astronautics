#version 150

// The sky from a ship near light's speed (SwiftSky), out of the sky as it is for one at rest there (six faces, three a row).

uniform sampler2D Sampler0;

// How fast the ship goes (of light, the level's axes), and its gamma.
uniform vec4 Swift;
// A face's side (texels), and how far past a face's edge its picture goes.
uniform vec2 Faces;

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

void main() {
	vec3 seen = normalize(way);
	float gamma = Swift.w;
	float along = dot(seen, Swift.xyz);
	// How many times higher its light's frequency is than for one at rest.
	float higher = 1.0 / (gamma * (1.0 - along));
	// Where that light comes from for one at rest.
	vec3 from = higher * (seen + gamma * (gamma / (gamma + 1.0) * along - 1.0) * Swift.xyz);
	// A hot thing's light so shifted is that of one so much hotter; as a screen shows it.
	vec3 brighter = pow((exp(HEAT) - 1.0) / (exp(min(HEAT / higher, vec3(60.0))) - 1.0), vec3(1.0 / 2.2));
	fragColor = vec4(min(look(from) * brighter, vec3(1.0)), 1.0);
}
