#version 150

// A giant's rings (RingView): flat round its middle, how deep and what colour by how far out; lit by its star from over or under,
// its shadow on them, itself before them where it is. In the giant's radii, its middle at 0, along the rings' own axes (y straight up from them).

// From the inner edge to the outer: their colour, and how deep they are straight through.
uniform sampler2D Sampler0;
// The camera, and where they begin.
uniform vec4 RingFrom;
// The star's way, and where they end.
uniform vec4 RingSun;
// How wide a pixel looks (radians); from how far off they're there at all, and wholly (nearer, their rocks are); how bright they're taken.
uniform vec4 RingLook;

// (No choice, a ? b : c, inside a longer sum anywhere here: Veil writes shaders out again without the brackets round it.)

in vec3 way;

out vec4 fragColor;

void main() {
	vec3 d = normalize(way);
	if (RingFrom.y * d.y >= 0.0) discard;
	float s = -RingFrom.y / d.y;
	vec2 p = RingFrom.xz + d.xz * s;
	float out1 = length(p);
	if (out1 <= RingFrom.w || out1 >= RingSun.w) discard;
	// (The giant before them.)
	float along = -dot(RingFrom.xyz, d);
	vec3 low = RingFrom.xyz + d * along;
	float under = 1.0 - dot(low, low);
	if (along > 0.0 && along < s && under > 0.0) discard;
	float up = max(abs(d.y), 1.0e-4);
	float sunUp = max(abs(RingSun.y), 0.04);
	// (As coarsely as a pixel's wide on them, across them.)
	float outward = abs(dot(p, d.xz)) / (out1 * max(length(d.xz), 1.0e-4));
	float wide = s * RingLook.x * mix(1.0, 1.0 / up, outward);
	vec4 of = textureLod(Sampler0, vec2((out1 - RingFrom.w) / (RingSun.w - RingFrom.w), 0.5), max(log2(wide * 2048.0 / (RingSun.w - RingFrom.w)), 0.0));
	float deep = of.a * smoothstep(RingLook.y, RingLook.z, s);
	float light;
	if (RingFrom.y * RingSun.y > 0.0) light = sunUp / (sunUp + up) * (1.0 - exp(-deep * (1.0 / sunUp + 1.0 / up)));
	else {
		float between = up - sunUp;
		if (abs(between) < 1.0e-3) light = deep / up * exp(-deep / up);
		else light = sunUp / between * (exp(-deep / up) - exp(-deep / sunUp));
	}
	// (The giant's shadow, a little soft at its edge.)
	vec3 at = vec3(p.x, 0.0, p.y);
	float sunward = dot(at, RingSun.xyz);
	if (sunward < 0.0) light *= mix(0.012, 1.0, smoothstep(0.985, 1.015, length(at - RingSun.xyz * sunward)));
	// (What's seen through them's already as a screen has it, not as light: about how bright the giant is there, so that they add to it as light would.)
	float through = exp(-deep / up);
	float behind = 0.0;
	if (along >= s && under > 0.0) behind = 0.45 * max(dot(low - d * sqrt(under), RingSun.xyz), 0.0) * through;
	vec3 seen = 1.0 - (1.0 - behind) * exp(-of.rgb * max(light, 0.0) * RingLook.w);
	vec3 colour = pow(seen, vec3(1.0 / 2.2)) - pow(behind, 1.0 / 2.2);
	float grain = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
	fragColor = vec4(max(colour + (grain - 0.5) / 255.0, 0.0), pow(through, 1.0 / 2.2));
}
