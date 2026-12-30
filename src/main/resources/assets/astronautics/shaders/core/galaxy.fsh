#version 150

// A galaxy's stars' glow, gas and dust (galaxy.glsl) from a place: a piece of the sky's picture (GalaxyGas), or the map's view.

#moj_import <astronautics:galaxy.glsl>

// Where it's seen from (its radii).
uniform vec4 GalaxyFrom;

in vec3 way;

out vec4 fragColor;

float hash(vec2 p) {
	vec3 q = fract(vec3(p.xyx) * 0.1031);
	q += dot(q, q.yzx + 33.33);
	return fract((q.x + q.y) * q.z);
}

void main() {
	vec3 through;
	float random = hash(gl_FragCoord.xy);
	vec3 light = galaxy(GalaxyFrom.xyz, normalize(way), GalaxyLook.x, GalaxyLook.y, random, through);
	// (Between the screen's steps by chance: no bands in the dark.)
	fragColor = vec4(shown(light) + (hash(gl_FragCoord.yx + 71.7) - 0.5) / 255.0, 1.0);
}
