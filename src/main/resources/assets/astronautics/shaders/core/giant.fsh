#version 150

// A gas or ice giant (Giants): no ball, but air followed along each pixel's way till nothing's seen through it: clear gas,
// haze, three decks of cloud in bands that its winds carry past each other (Giant), and murk under them. The same from far
// off, from over its clouds and from in among them. In the giant's radii, its middle at 0, along its own axes (y north).

// How its winds have curled its clouds: how far north or south each place's have come from, and their streaks, coarse and fine.
uniform sampler2D Sampler0;
// By latitude, south to north: how open its high clouds are, how stained, its wind, how rough.
uniform sampler2D Sampler1;
// Random values, 256 square, each with that of the layer over it (37 and 239 on).
uniform sampler2D Sampler2;
// Its rings, from their inner edge to their outer, how deep they are last; and where those are.
uniform sampler2D Sampler3;
uniform vec2 GiantRing;
// The camera, and its air's scale height.
uniform vec4 GiantFrom;
// The star's way, and how bright it's taken.
uniform vec4 GiantSun;
// How deep its gas is to red, green and blue, and its haze to all.
uniform vec4 GiantGas;
// What its haze gives back; how much its murk hides.
uniform vec4 GiantHaze;
// Its high clouds', its belts' and its lowest clouds' colours, and how deep each deck is.
uniform vec4 GiantZone;
uniform vec4 GiantBelt;
uniform vec4 GiantDeep;
// What it glows with by its own heat; how wide a pixel looks (radians).
uniform vec4 GiantGlow;
// The two rounds its winds carry its clouds in: how far round each starts, how far the wind's taken it, how much of it's seen.
uniform vec4 GiantRound0;
uniform vec4 GiantRound1;
// Its storms: longitude, latitude, half widths; and their tint, and how far they wind.
uniform vec4 GiantStorm0;
uniform vec4 GiantStorm1;
uniform vec4 GiantStorm2;
uniform vec4 GiantTint0;
uniform vec4 GiantTint1;
uniform vec4 GiantTint2;

// (No choice, a ? b : c, inside a longer sum anywhere here: Veil writes shaders out again without the brackets round it.)

in vec3 way;

out vec4 fragColor;

const float PI = 3.14159265;
const float HEIGHTS = 10.0;
const float HAZE = 1.4;
const float SHARP = 6.0;
const vec3 MIDDLES = vec3(0.3, -1.2, -2.8);
const int STEPS = 110;
const float WIDE = 2048.0;

// Smooth noise, 0 to 1: a layer of it and the next in one look at its picture.
float noise(vec3 p) {
	vec3 i = floor(p);
	vec3 f = p - i;
	f = f * f * (3.0 - 2.0 * f);
	vec2 two = textureLod(Sampler2, (i.xy + vec2(37.0, 239.0) * i.z + f.xy + 0.5) / 256.0, 0.0).xy;
	return mix(two.x, two.y, f.z);
}

// What its clouds are at a place: how open the high ones are, how stained, how far up or down they stand, and a storm's tint.
struct Clouds {
	float open;
	float stain;
	float lift;
	float thick;
	float shade;
	vec4 tint;
};

void storm(vec4 at, vec4 look, inout float lon, inout float lat, inout vec4 tint) {
	if (at.z <= 0.0) return;
	float c = cos(at.y);
	vec2 e = vec2((mod(lon - at.x + PI, 2.0 * PI) - PI) * c / at.z, (lat - at.y) / at.w);
	float r = dot(e, e);
	if (r > 5.0) return;
	float a = look.w * exp(-1.1 * r) * (1.0 - smoothstep(3.0, 5.0, r));
	float s = sin(a), k = cos(a);
	e = vec2(e.x * k - e.y * s, e.x * s + e.y * k);
	lon = at.x + e.x * at.z / c;
	lat = at.y + e.y * at.w;
	// (Its clouds one colour, darker or lighter in rings, a pale collar round it.)
	float inside = 1.0 - smoothstep(0.75, 1.25, r);
	tint = mix(tint, vec4(look.rgb * (0.88 + 0.12 * cos(9.0 * sqrt(r))), 1.0), inside);
}

Clouds look(vec3 p, float h, float wide) {
	vec3 n = normalize(p);
	float lat = asin(clamp(n.y, -1.0, 1.0));
	float lon = atan(-n.z, n.x);
	vec4 tint = vec4(0.0);
	storm(GiantStorm0, GiantTint0, lon, lat, tint);
	storm(GiantStorm1, GiantTint1, lon, lat, tint);
	storm(GiantStorm2, GiantTint2, lon, lat, tint);
	float lod = max(log2(wide * WIDE / (2.0 * PI)), 0.0);
	float wind = textureLod(Sampler1, vec2(lat / PI + 0.5, 0.5), 0.0).z / max(cos(lat), 0.05);
	Clouds c = Clouds(0.0, 0.0, 0.0, 0.0, 0.0, tint);
	float much = 0.0;
	for (int k = 0; k < 2; k++) {
		vec4 of = k == 0 ? GiantRound0 : GiantRound1;
		if (of.z <= 0.01) continue;
		float at = lon - of.x - wind * of.y;
		vec3 curl = textureLod(Sampler0, vec2(at / (2.0 * PI), 0.5 - lat / PI), lod).xyz;
		vec4 band = textureLod(Sampler1, vec2((lat + curl.x) / PI + 0.5, 0.5), 0.0);
		float streaks = (curl.y * 0.65 + curl.z * 0.35) * (0.5 + 0.5 * band.w);
		// (Close to, the clouds themselves, finer than the picture has them.)
		// (And the same a little nearer its star: standing higher there, they shade what's here.)
		float fine = 0.0;
		float over = 0.0;
		float each = 0.5;
		float often = 0.45 / GiantFrom.w;
		float cw = cos(lon - at);
		float sw = sin(lon - at);
		vec3 q = vec3(cos(lat) * cos(at), sin(lat), -cos(lat) * sin(at)) * (1.0 + h * GiantFrom.w);
		vec3 sunward = vec3(GiantSun.x * cw - GiantSun.z * sw, GiantSun.y, GiantSun.z * cw + GiantSun.x * sw) * GiantFrom.w * 0.8;
		for (int o = 0; o < 5; o++) {
			float seen = 1.0 - smoothstep(0.04, 0.14, wide * often);
			if (seen <= 0.0) break;
			float here = noise(q * often);
			fine += (here - 0.5) * each * seen;
			if (o < 2) over += (noise((q + sunward) * often) - here) * each * seen;
			each *= 0.62;
			often *= 2.6;
			q += 0.37 * GiantFrom.w;
		}
		c.open += of.z * clamp(band.x + streaks * 0.30 + fine * 0.7, 0.0, 1.0);
		c.stain += of.z * clamp(band.y + streaks * 0.5, 0.0, 1.0);
		c.lift += of.z * (streaks * 0.35 + fine * 3.2);
		c.shade += of.z * over * 3.2;
		c.thick += of.z * clamp(1.0 + fine * 9.0, 0.02, 4.0);
		much += of.z;
	}
	c.open /= much; c.stain /= much; c.lift /= much; c.thick /= much; c.shade /= much;
	c.open = mix(c.open, 0.12, tint.a);
	return c;
}

// How much of each deck is over [h].
vec3 above(float h, float lift) {
	return 1.0 / (1.0 + exp(clamp(SHARP * (vec3(h) - MIDDLES - vec3(lift, lift * 0.6, 0.0)), -30.0, 30.0)));
}

// How deep all over [h] is, straight up.
vec3 over(float h, vec3 decks, float lift) {
	return GiantGas.rgb * exp(-h) + GiantGas.w * exp(-h / HAZE) * (1.35 - 0.35 * GiantHaze.rgb) + dot(decks, above(h, lift)) + 0.5 * GiantHaze.w * exp(-2.0 * h);
}

// How much of the star's light its rings let through to [p].
float shaded(vec3 p) {
	if (GiantRing.y <= 0.0 || p.y * GiantSun.y >= 0.0) return 1.0;
	vec3 at = p - GiantSun.xyz * (p.y / GiantSun.y);
	float across = (length(at.xz) - GiantRing.x) / (GiantRing.y - GiantRing.x);
	if (across <= 0.0 || across >= 1.0) return 1.0;
	return exp(-textureLod(Sampler3, vec2(across, 0.5), 2.0).a / max(abs(GiantSun.y), 0.04));
}

void main() {
	vec3 d = normalize(way);
	float eps = GiantFrom.w;
	float t = -dot(GiantFrom.xyz, d);
	vec3 low = GiantFrom.xyz + d * t;
	float near2 = dot(low, low);
	float top = 1.0 + HEIGHTS * eps;
	if (near2 >= top * top) discard;
	float half2 = sqrt(top * top - near2);
	float s = max(-half2, -t);
	if (s >= half2) discard;
	float grain = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
	float towards = dot(d, GiantSun.xyz);
	float rayleigh = 3.0 / (16.0 * PI) * (1.0 + towards * towards);
	// (Its haze and clouds: a glow round the star, and a little back.)
	const float G = 0.72;
	float onward = 0.85 * (1.0 - G * G) / (4.0 * PI * pow(1.0 + G * G - 2.0 * G * towards, 1.5)) + 0.15 / (4.0 * PI);
	float even = 1.0 / (4.0 * PI);
	float grazing = 2.0 * eps / PI;
	vec3 light = vec3(0.0);
	vec3 through = vec3(1.0);
	for (int n = 0; n < STEPS; n++) {
		vec3 p = low + d * s;
		float q = length(p);
		float h = (q - 1.0) / eps;
		float gone = s + t;
		float wide = gone * GiantGlow.w;
		// (As far as takes it up or down no more than the clouds there have to show; near the camera, no farther than it's come.)
		float cloudy = (1.0 - smoothstep(1.2, 2.6, h)) * smoothstep(-6.5, -5.0, h);
		float rise = mix(h > 2.0 ? 0.9 : 0.5, wide > 1.5 * eps ? 0.45 : 0.28, cloudy);
		float slope = abs(dot(p, d)) / q;
		float len = rise * eps / max(slope, sqrt(0.5 * eps * rise));
		len = min(len, 0.2 * gone + 0.05 * eps);
		len = min(len, half2 - s);
		if (len <= 0.0) break;
		float part = 0.1 + 0.8 * grain;
		if (n == 0) part = grain;
		float at = s + len * part;
		s += len;
		p = low + d * at;
		q = length(p);
		h = max((q - 1.0) / eps, -12.0);
		float m = dot(p, GiantSun.xyz) / q;
		float path = len / eps;
		Clouds c = h < 3.2 ? look(p, h, wide) : Clouds(0.5, 0.5, 0.0, 1.0, 0.0, vec4(0.0));
		vec3 decks = vec3(GiantZone.w * (0.03 + 0.97 * (1.0 - c.open) * (1.0 - c.open)), GiantBelt.w, GiantDeep.w);
		vec3 up = above(h, c.lift);
		vec3 cloud = decks * SHARP * up * (1.0 - up) * c.thick;
		vec3 gas = GiantGas.rgb * exp(-h);
		float haze = GiantGas.w * exp(-h / HAZE) / HAZE;
		float murk = GiantHaze.w * exp(-2.0 * h);
		vec3 lost = gas + haze * (1.35 - 0.35 * GiantHaze.rgb) + cloud.x + cloud.y + cloud.z + murk;
		// (How deep it is toward the star: straight there while it's up; past the giant's edge, down to its lowest and out again.)
		vec3 deep = over(h, decks, c.lift + max(c.shade, -0.5));
		float straight = 1.0 / sqrt(m * m + grazing);
		vec3 sunward;
		if (m >= 0.0) sunward = deep * straight;
		else {
			float under = h - (1.0 - sqrt(max(1.0 - m * m, 0.0))) * q / eps;
			sunward = under < -9.0 ? vec3(1.0e3) : max(2.0 * over(under, decks, c.lift) / sqrt(grazing) - deep * straight, 0.0);
		}
		vec3 colour1 = mix(mix(GiantZone.rgb, GiantBelt.rgb, c.open * (0.45 + 0.4 * c.stain) + 0.12 * c.stain), c.tint.rgb, c.tint.a);
		vec3 colour2 = mix(GiantBelt.rgb * (1.25 - 0.5 * c.stain), GiantZone.rgb, 0.18 * (1.0 - c.stain));
		vec3 colour3 = GiantDeep.rgb;
		vec3 bodies = cloud.x * colour1 + cloud.y * colour2 + cloud.z * colour3;
		float ringed = shaded(p);
		vec3 once = exp(-sunward) * ringed;
		// (And what's been scattered over and over, which gets farther.)
		vec3 again = (exp(-0.35 * sunward) + 1.2 * exp(-0.1 * sunward)) * even * (0.25 + 0.75 * ringed);
		vec3 give = once * (0.5 * gas * rayleigh + haze * GiantHaze.rgb * onward + bodies * onward * 1.6)
			+ again * (0.35 * gas + haze * GiantHaze.rgb + bodies + murk * mix(colour3, colour2, 0.4))
			+ GiantGlow.rgb * (cloud.y * 0.3 + cloud.z + murk);
		vec3 lets = exp(-lost * path);
		light += through * give / max(lost, 1.0e-6) * (1.0 - lets);
		through *= lets;
		if (max(through.r, max(through.g, through.b)) < 0.01) { through = vec3(0.0); break; }
	}
	// (By its brightest colour, the rest kept in their shares to it: each by its own, all that's bright would go white.)
	float bright = max(max(light.r, light.g), max(light.b, 1.0e-6));
	vec3 colour = pow(pow(light / bright, vec3(1.55)) * (1.0 - exp(-pow(bright * GiantSun.w, 1.55))), vec3(1.0 / 2.2));
	fragColor = vec4(colour + (grain - 0.5) / 255.0, dot(through, vec3(1.0 / 3.0)));
}
